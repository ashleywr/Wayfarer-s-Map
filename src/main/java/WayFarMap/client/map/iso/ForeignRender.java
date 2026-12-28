package WayFarMap.client.map.iso;

import java.util.function.BooleanSupplier;

import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

import WayFarMap.client.OwnFramebuffer;

/** Render thread only. The caller handles failure and chooses the fallback for this object. */
public final class ForeignRender {

    private ForeignRender() {}

    public static boolean run(Object owner, BooleanSupplier renderer) {
        Tessellator tessellator = Tessellator.instance;
        boolean drawing = TessGuard.drawing(tessellator);
        int mode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        int texture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int buffer = OwnFramebuffer.supported() ? GL11.glGetInteger(OwnFramebuffer.BINDING) : -1;
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glMatrixMode(mode);
        int[] stacks = TessGuard.stacks();
        try {
            return renderer.getAsBoolean();
        } finally {
            try {
                if (!drawing && TessGuard.drawing(tessellator)) BlockModels.end(tessellator);
            } finally {
                TessGuard.restore(stacks, owner);
                GL11.glMatrixMode(GL11.GL_MODELVIEW);
                GL11.glPopMatrix();
                GL11.glMatrixMode(GL11.GL_PROJECTION);
                GL11.glPopMatrix();
                GL11.glPopAttrib();
                OpenGlHelper.setActiveTexture(texture);
                GL11.glMatrixMode(mode);
                if (buffer >= 0) OwnFramebuffer.bind(buffer);
            }
        }
    }
}
