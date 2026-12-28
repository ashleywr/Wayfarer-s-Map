package WayFarMap.client.map.iso;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;

import org.lwjgl.opengl.GL11;

import WayFarMap.Config;
import WayFarMap.io.AsyncLog;
import WayFarMap.Log;

/**
 * A log of the 3D map while it is open and looked at, for catching what it draws wrong: every view (zoom, turn,
 * tilt, cut), what each second drew (chunks block by block, tiles from afar, chunks drawn as part of a tile, holes),
 * chunks built, renderers of the game that failed, blocks drawn as a box, colors from afar that are a guess, what a
 * renderer left behind, OpenGL errors. Written to {@code .minecraft/wayfarmap/logs/view3d-*.log} by a thread of its
 * own. Only while {@link Config#logView3d} is on (at once, no need to join the world again).
 */
public final class ViewLog {

    private static final AsyncLog LINES = new AsyncLog("view3d");
    private static final long START = System.nanoTime();
    /** Lines written once (per block, per kind of problem). */
    private static final Set<String> ONCE = ConcurrentHashMap.newKeySet();
    private static volatile File file;

    private ViewLog() {}

    /** Whether lines are taken. */
    public static boolean on() {
        return Config.logView3d;
    }

    /** A line of a kind; the file is started with the first one. */
    static void log(String kind, String text) {
        if (!Config.logView3d) {
            return;
        }
        if (file == null && !start()) {
            return;
        }
        String line = String.format(Locale.ROOT, "%10.1f %s %s", (System.nanoTime() - START) / 1e6, kind, text);
        LINES.offer(line);
    }

    /** {@link #log}, the first time only for {@code key}. */
    static void once(String key, String kind, String text) {
        if (Config.logView3d && ONCE.add(key)) {
            log(kind, text);
        }
    }

    /** A block's name and meta from a key of the 3D map ({@code id | meta << 16}). */
    static String block(int key) {
        try {
            Block block = Block.getBlockById(key & 0xFFFF);
            String name = block == null ? null : Block.blockRegistry.getNameForObject(block);
            return (name == null ? "#" + (key & 0xFFFF) : name) + ":" + (key >>> 16 & 15);
        } catch (Throwable t) {
            return "#" + (key & 0xFFFF) + ":" + (key >>> 16 & 15);
        }
    }

    static String block(Block block, int meta) {
        try {
            return Block.blockRegistry.getNameForObject(block) + ":" + meta;
        } catch (Throwable t) {
            return String.valueOf(block) + ":" + meta;
        }
    }

    static String error(Throwable t) {
        StackTraceElement[] trace = t.getStackTrace();
        return t + (trace.length > 0 ? " at " + trace[0] : "") + (trace.length > 1 ? " < " + trace[1] : "");
    }

    /** The OpenGL errors since the last look (named where). */
    static void glErrors(String where) {
        if (!Config.logView3d) {
            return;
        }
        for (int i = 0; i < 8; i++) {
            int code = GL11.glGetError();
            if (code == GL11.GL_NO_ERROR) {
                return;
            }
            log("GL_ERROR", "0x" + Integer.toHexString(code) + " " + where);
        }
    }

    private static synchronized boolean start() {
        if (file != null) {
            return true;
        }
        try {
            File directory = new File(new File(Minecraft.getMinecraft().mcDataDir, "wayfarmap"), "logs");
            file = LINES.open(directory);
            LINES.offer(
                "LEGEND times in ms. OPEN = the 3D map opened (the game, the graphics card, Angelica). VIEW = "
                    + "the view changed: level (0 = block by block, n = cubes of 2^(n-1) blocks), pixels a block, "
                    + "turn and tilt in degrees, middle, cut, screen. SECOND = each second while open: frames, their "
                    + "time, chunks drawn block by block (near), tiles from afar (tiles), chunks drawn as their part "
                    + "of a tile while built (clips), holes (recorded chunks in sight drawn by nothing), builds "
                    + "waiting, memory. HOLE = a chunk in sight drawn by nothing for 5 s. NEAR = a chunk built block "
                    + "by block (quads, blocks the game's renderers draw = specials). RENDERER_FAILED = a block's "
                    + "renderer threw: drawn as a box from then on. AS_BOX = a block drawn by its tile entity with no "
                    + "model recorded: a box of its side icons. MODEL_FAILED = a recorded model could not be drawn. "
                    + "FAR_OFF = a renderer drew far from its block (left out). STACKS = a renderer left matrices "
                    + "or attributes on the stacks (undone; else other chunks are moved). LOD_COLOR = the color a "
                    + "block has from afar and where it came from (model = from its recorded model, icon = its "
                    + "texture, guess = gray: a block that may look like stone from afar). GL_ERROR = an OpenGL "
                    + "error after drawing the map. MODELS = a chunk stored before all its models are made (the "
                    + "rest drawn as cubes meanwhile). LOD_FULL = no room for more model colors from afar: the "
                    + "nearest ones are used. PICK = the block under the mouse when I was pressed (as the map has it, as the game "
                    + "has it, how it is drawn, the column from afar). LAYERS = layers hidden with 1-5, the kinds of block left "
                    + "out with 6 and 7. MATRIX = a block whose renderer changed the matrix and left it so (undone). KIND = a "
                    + "kind of block drawn its own way up close, numbered. CHECK = the drawing on the screen checked against the "
                    + "blocks recorded (key 8): whole blocks seen through (holes), with the blocks next to "
                    + "them.");
            return true;
        } catch (IOException | RuntimeException e) {
            Log.LOGGER.warn("3D view log could not be started", e);
            return false;
        }
    }

    static synchronized void close() {
        file = null;
        ONCE.clear();
        LINES.close();
    }
}
