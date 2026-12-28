package WayFarMap.client.waypoint;

import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.shader.Framebuffer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import WayFarMap.Log;
import WayFarMap.client.OwnFramebuffer;
import cpw.mods.fml.common.registry.GameData;

/**
 * Pictures of items exactly as the game draws them in the inventory (blocks in 3D, items with their own renderer,
 * several layers), taken once in an off-screen buffer with the game's GUI setup and kept as textures. Waypoint icons
 * are drawn from them anywhere: in the world a block's icon alone was one face of it (a chest showed its planks),
 * items drawn by their own renderer have no icon at all and were invisible, and on the maps the state around could
 * cut blocks off. Render thread only.
 */
public final class ItemSprites {

    /**
     * Pixels per side of a picture (an inventory slot is 16 GUI pixels): four for each pixel of an item's texture,
     * so in the world up close it stays sharp.
     */
    private static final int SIZE = 64;
    /** Smaller copies of a picture, down to 4 pixels. */
    private static final int MIPMAP_LEVELS = 4;
    /** Pictures kept (16 KB each, with their smaller copies about 21): more than the waypoints of a world use. */
    private static final int MAX_PICTURES = 1024;
    /**
     * New pictures taken per frame at most: each waits for the graphics card. Until an item's turn it is drawn the
     * old way.
     */
    private static final int NEW_PER_FRAME = 4;
    private static final long FRAME_NANOS = 10_000_000L;
    /** GL_FRAMEBUFFER_BINDING (same value for the EXT and core versions). */
    private static final int FRAMEBUFFER_BINDING = 0x8CA6;

    private static final RenderItem RENDER_ITEM = new RenderItem();
    private static final Map<String, DynamicTexture> PICTURES = new LinkedHashMap<String, DynamicTexture>(
        64,
        0.75f,
        true) {

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, DynamicTexture> eldest) {
            if (size() > MAX_PICTURES) {
                eldest.getValue()
                    .deleteGlTexture();
                return true;
            }
            return false;
        }
    };
    /** Items whose picture came out empty, and when: drawn the old way until tried again. */
    private static final Map<String, Long> EMPTY = new HashMap<>();
    /** Pictures asked for where they can't be taken (while the world is drawn), taken while the HUD is drawn. */
    private static final Map<String, ItemStack> QUEUE = new LinkedHashMap<>();
    /** After joining a world, how long before pictures are taken. */
    private static final long SETTLE_MS = 3000;
    /** How long before an empty picture is tried again. */
    private static final long RETRY_MS = 10_000;
    private static long worldSince;

    private static Framebuffer framebuffer;
    private static IntBuffer readBuffer;
    private static int failures;
    private static long frameStart;
    private static int takenThisFrame;
    /** The world the pictures were taken in. */
    private static Object pictureWorld;

    private ItemSprites() {}

    /**
     * Items never drawn: their renderer fails and leaves the game's drawing broken (GregTech's volumetric flasks). Left
     * out of the icon picker too.
     */
    private static final Set<String> UNDRAWABLE_ITEMS = new HashSet<>(
        Arrays.asList(
            "gregtech:gt.Volumetric_Flask",
            "miscutils:gt.Volumetric_Flask_8k",
            "miscutils:gt.Volumetric_Flask_32k",
            "miscutils:gt.Volumetric_Flask_Infinite"));

    /** Whether the item's icon is never drawn (see {@link #UNDRAWABLE_ITEMS}). */
    public static boolean isUndrawable(ItemStack stack) {
        Object name = GameData.getItemRegistry()
            .getNameForObject(stack.getItem());
        return name != null && UNDRAWABLE_ITEMS.contains(name.toString());
    }

    /** Items whose renderer failed once ({@link #itemKey}): not drawn again, so they can't break the drawing. */
    private static final Set<String> BROKEN_ITEMS = new HashSet<>();

    private static String itemKey(ItemStack stack) {
        return GameData.getItemRegistry()
            .getNameForObject(stack.getItem()) + ":"
            + stack.getItemDamage();
    }

    /**
     * Draws the item as in an inventory slot at 0,0, surviving modded renderers that fail or leave things behind: a
     * renderer that throws halfway left the game's tessellator in the middle of a drawing, and every item after it
     * then failed too (the icon picker went empty for good). Whatever happens, the tessellator is finished and the
     * matrices the renderer left pushed are taken off. False if the item can't be drawn.
     *
     * After a failure, the settings such renderers change on the way (GregTech's flask: the depth test, left so that
     * the world and the screens drew nothing anymore) are set back to the game's usual ones with plain GL calls,
     * which mods caching the GL state (Angelica in GTNH) see too.
     */
    public static boolean renderItemSafely(RenderItem renderItem, Minecraft mc, ItemStack stack) {
        String key = itemKey(stack);
        if (BROKEN_ITEMS.contains(key) || isUndrawable(stack)) {
            return false;
        }
        int modelview = GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH);
        float zLevel = renderItem.zLevel;
        boolean ok = true;
        try {
            renderItem.renderItemAndEffectIntoGUI(mc.fontRenderer, mc.getTextureManager(), stack, 0, 0);
        } catch (Throwable t) {
            ok = false;
            BROKEN_ITEMS.add(key);
            Log.LOGGER.warn("Could not draw the icon of item " + key + "; it is left out", t);
            finishTessellator();
            // Matrices it pushed and never took off (the game's item code pushes one around it); items are drawn in
            // the model-view mode.
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            for (int extra = GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH) - modelview; extra > 0; extra--) {
                GL11.glPopMatrix();
            }
            resetGuiState();
            // The game raises it before drawing and lowers it after, which a failure skips.
            renderItem.zLevel = zLevel;
        }
        return ok;
    }

    /** The game's usual settings for drawing screens, after a renderer that failed halfway changed some. */
    private static void resetGuiState() {
        OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(true);
        GL11.glColorMask(true, true, true, true);
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.1f);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glColor4f(1f, 1f, 1f, 1f);
    }

    /**
     * Ends a drawing a failed renderer left open, without showing what it had: drawn shrunk to nothing (only the
     * matrix changes, put back right after).
     */
    private static void finishTessellator() {
        GL11.glPushMatrix();
        GL11.glScalef(0f, 0f, 0f);
        try {
            Tessellator.instance.draw();
        } catch (Throwable ignored) {
            // Wasn't drawing: nothing to finish.
        } finally {
            GL11.glPopMatrix();
        }
    }

    /**
     * Draws an item icon on a map (the item radar): its picture, taken later while the HUD is drawn (not here, inside
     * the minimap's own buffer), or its flat icon until then.
     *
     * @return false if the item has no icon at all
     */
    public static boolean drawMapItem(ItemStack stack, double centerX, double centerY, float size, float alpha) {
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        boolean drawn;
        try {
            drawn = drawFlatItem(stack, (float) centerX, (float) centerY, size, alpha);
        } finally {
            GL11.glPopAttrib();
        }
        GL11.glColor4f(1f, 1f, 1f, 1f);
        return drawn;
    }

    /**
     * Draws the item's icon as a flat textured square centered on (0-based) {@code centerX}/{@code centerY} in the
     * current coordinate space. Unlike the GUI item renderer this works in any 3D transform.
     *
     * @return false if the item has no usable icon (e.g. it only has a custom 3D renderer)
     */
    static boolean drawFlatItem(ItemStack stack, float centerX, float centerY, float size, float alpha) {
        Item item = stack.getItem();
        if (item == null) {
            return false;
        }
        // The whole item as in the inventory (a block's icon alone is one face; own renderers have none). Its
        // picture isn't taken here, while the world is drawn, but next time the HUD is.
        if (ItemSprites.draw(stack, centerX, centerY, size, false, alpha)) {
            GL11.glColor4f(1f, 1f, 1f, 1f);
            return true;
        }
        Minecraft mc = Minecraft.getMinecraft();
        TextureManager textureManager = mc.getTextureManager();
        boolean drew = false;
        try {
            textureManager.bindTexture(textureManager.getResourceLocation(stack.getItemSpriteNumber()));
            boolean multiPass = item.requiresMultipleRenderPasses();
            int passes = multiPass ? item.getRenderPasses(stack.getItemDamage()) : 1;
            float x0 = centerX - size / 2f, y0 = centerY - size / 2f, x1 = x0 + size, y1 = y0 + size;
            Tessellator tessellator = Tessellator.instance;
            for (int pass = 0; pass < passes; pass++) {
                IIcon icon = multiPass ? item.getIcon(stack, pass) : stack.getIconIndex();
                if (icon == null) {
                    continue;
                }
                int color = item.getColorFromItemStack(stack, pass);
                GL11.glColor4f(
                    ((color >> 16) & 0xFF) / 255f,
                    ((color >> 8) & 0xFF) / 255f,
                    (color & 0xFF) / 255f,
                    alpha);
                tessellator.startDrawingQuads();
                tessellator.addVertexWithUV(x0, y1, 0, icon.getMinU(), icon.getMaxV());
                tessellator.addVertexWithUV(x1, y1, 0, icon.getMaxU(), icon.getMaxV());
                tessellator.addVertexWithUV(x1, y0, 0, icon.getMaxU(), icon.getMinV());
                tessellator.addVertexWithUV(x0, y0, 0, icon.getMinU(), icon.getMinV());
                tessellator.draw();
                drew = true;
            }
        } catch (Throwable ignored) {
            // Some modded items can't give an icon outside of their own renderer.
        }
        GL11.glColor4f(1f, 1f, 1f, 1f);
        return drew;
    }

    /**
     * Forgets the pictures and the world they were taken in (the world left): kept, they held the old world in memory
     * until an item icon was drawn in another one, and their textures until then too.
     */
    public static void reset() {
        BROKEN_ITEMS.clear();
        for (DynamicTexture old : PICTURES.values()) {
            old.deleteGlTexture();
        }
        PICTURES.clear();
        EMPTY.clear();
        QUEUE.clear();
        pictureWorld = null;
    }

    /**
     * Draws the item's picture as a square of {@code size} centered on (cx, cy) in the current coordinates (a GUI or
     * a billboard in the world), with the current blending.
     *
     * @return false if there is no picture of it (then it is drawn another way)
     */
    static boolean draw(ItemStack stack, double cx, double cy, double size, boolean mayTake) {
        return draw(stack, cx, cy, size, mayTake, 1f);
    }

    /** Same, at the given opacity. */
    static boolean draw(ItemStack stack, double cx, double cy, double size, boolean mayTake, float alpha) {
        DynamicTexture picture = picture(stack, mayTake);
        if (picture == null) {
            return false;
        }
        double x0 = cx - size / 2, y0 = cy - size / 2, x1 = x0 + size, y1 = y0 + size;
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, picture.getGlTextureId());
        GL11.glColor4f(1f, 1f, 1f, alpha);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2d(0, 1);
        GL11.glVertex3d(x0, y1, 0);
        GL11.glTexCoord2d(1, 1);
        GL11.glVertex3d(x1, y1, 0);
        GL11.glTexCoord2d(1, 0);
        GL11.glVertex3d(x1, y0, 0);
        GL11.glTexCoord2d(0, 0);
        GL11.glVertex3d(x0, y0, 0);
        GL11.glEnd();
        return true;
    }

    /**
     * Takes the pictures asked for while the world was drawn. Called while the HUD is drawn: the same state as the
     * inventory, which the world's drawing is not (pictures taken in it could come out broken).
     */
    static void takeQueued() {
        if (QUEUE.isEmpty()) {
            return;
        }
        for (ItemStack stack : new ArrayList<>(QUEUE.values())) {
            picture(stack, true);
        }
    }

    private static DynamicTexture picture(ItemStack stack, boolean mayTake) {
        Item item = stack.getItem();
        if (item == null || failures >= 5 || !OpenGlHelper.isFramebufferEnabled()) {
            return null;
        }
        Object world = Minecraft.getMinecraft().theWorld;
        long now = System.currentTimeMillis();
        if (world != pictureWorld) {
            // Taken again in each world, and only once it has settled: a picture taken while the game was still
            // setting the world up could be wrong.
            pictureWorld = world;
            worldSince = now;
            for (DynamicTexture old : PICTURES.values()) {
                old.deleteGlTexture();
            }
            PICTURES.clear();
            EMPTY.clear();
            QUEUE.clear();
        }
        // Items drawn from their NBT (Tinkers' tools) look different with each.
        String key = Item.getIdFromItem(item) + ":"
            + stack.getItemDamage()
            + (stack.hasTagCompound() ? ":" + stack.getTagCompound()
                .toString()
                .hashCode() : "");
        DynamicTexture picture = PICTURES.get(key);
        if (picture != null) {
            return picture;
        }
        Long emptyAt = EMPTY.get(key);
        if (emptyAt != null && now - emptyAt < RETRY_MS) {
            return null;
        }
        if (!mayTake || now - worldSince < SETTLE_MS) {
            QUEUE.put(key, stack);
            return null;
        }
        long nanos = System.nanoTime();
        if (nanos - frameStart > FRAME_NANOS) {
            frameStart = nanos;
            takenThisFrame = 0;
        }
        if (takenThisFrame >= NEW_PER_FRAME) {
            QUEUE.put(key, stack);
            return null;
        }
        takenThisFrame++;
        QUEUE.remove(key);
        int[] pixels = take(stack);
        if (pixels == null) {
            // Drawn the old way for now; tried again later (a mod's textures may not have been ready).
            EMPTY.put(key, now);
            return null;
        }
        picture = new DynamicTexture(SIZE, SIZE);
        System.arraycopy(pixels, 0, picture.getTextureData(), 0, pixels.length);
        picture.updateDynamicTexture();
        // Smaller copies of the picture, for when it is drawn small (a list, the map): without them it flickered.
        // Up close its pixels stay sharp squares, like the item's own texture.
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, picture.getGlTextureId());
        boolean mipmaps = Symbols.generateMipmaps(MIPMAP_LEVELS);
        GL11.glTexParameteri(
            GL11.GL_TEXTURE_2D,
            GL11.GL_TEXTURE_MIN_FILTER,
            mipmaps ? GL11.GL_LINEAR_MIPMAP_LINEAR : GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        PICTURES.put(key, picture);
        return picture;
    }

    /** Draws the item as in an inventory slot into the buffer and reads it back; null if nothing was drawn. */
    private static int[] take(ItemStack stack) {
        Minecraft mc = Minecraft.getMinecraft();
        int previous = GL11.glGetInteger(FRAMEBUFFER_BINDING);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        try {
            if (framebuffer == null) {
                framebuffer = new Framebuffer(SIZE, SIZE, true);
                readBuffer = BufferUtils.createIntBuffer(SIZE * SIZE);
            }
            framebuffer.bindFramebuffer(true);
            GL11.glClearColor(0f, 0f, 0f, 0f);
            GL11.glClearDepth(1.0);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            // The game's GUI projection for a 16x16 slot.
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            GL11.glOrtho(0, 16, 16, 0, 1000, 3000);
            // No light map, as in the inventory: taken while the world is drawn (the in-world marker) it tinted the
            // picture with the light of some place, often black, and the broken picture stayed.
            OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            OpenGlHelper
                .glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            GL11.glTranslatef(0f, 0f, -2000f);
            GL11.glDisable(GL11.GL_FOG);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(true);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.1f);
            GL11.glEnable(GL12.GL_RESCALE_NORMAL);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            RenderHelper.enableGUIStandardItemLighting();
            boolean rendered = renderItemSafely(RENDER_ITEM, mc, stack);
            RenderHelper.disableStandardItemLighting();
            if (!rendered) {
                return null;
            }

            readBuffer.clear();
            GL11.glReadPixels(0, 0, SIZE, SIZE, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, readBuffer);
            int[] all = new int[SIZE * SIZE];
            readBuffer.get(all);
            // The top of the picture is read last: turn the rows around.
            int[] pixels = new int[SIZE * SIZE];
            boolean drawn = false;
            for (int row = 0; row < SIZE; row++) {
                System.arraycopy(all, (SIZE - 1 - row) * SIZE, pixels, row * SIZE, SIZE);
            }
            for (int pixel : pixels) {
                if ((pixel >>> 24) != 0) {
                    drawn = true;
                    break;
                }
            }
            failures = 0;
            return drawn ? pixels : null;
        } catch (Throwable t) {
            // A modded renderer that fails here: the item is drawn another way.
            if (++failures >= 5) {
                Log.LOGGER.warn("Waypoint icons can't be drawn off-screen; plain icons are used", t);
            }
            return null;
        } finally {
            OwnFramebuffer.bind(previous);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glPopMatrix();
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }
}
