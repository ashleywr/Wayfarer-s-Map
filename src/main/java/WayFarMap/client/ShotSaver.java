package WayFarMap.client;

import java.io.File;
import java.nio.IntBuffer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.shader.Framebuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

/**
 * Screenshots of the test: the pixels read on the client thread at once, the picture made and written to its file
 * on threads of its own, so a shot holds the game up for the read alone. {@link #flush()} waits for the files.
 */
final class ShotSaver {

    private ShotSaver() {}

    private static IntBuffer buffer;
    private static ExecutorService pool;
    private static TestImages images;

    static void begin() {
        images = new TestImages();
    }

    static void saveHud(File dir, String name, int width, int height, Framebuffer fb) {
        save(dir, name, width, height, fb, true);
    }

    /** Takes what the framebuffer holds now and writes it to {@code dir/screenshots/name} later. */
    static void save(File dir, String name, int width, int height, Framebuffer fb) {
        save(dir, name, width, height, fb, false);
    }

    private static void save(File dir, String name, int width, int height, Framebuffer fb, boolean hud) {
        boolean fbo = OpenGlHelper.isFramebufferEnabled();
        int tw = fbo ? fb.framebufferTextureWidth : width, th = fbo ? fb.framebufferTextureHeight : height;
        int w = fbo ? fb.framebufferWidth : width, h = fbo ? fb.framebufferHeight : height;
        int n = tw * th;
        if (buffer == null || buffer.capacity() < n) {
            buffer = BufferUtils.createIntBuffer(n);
        }
        buffer.clear();
        int binding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int pack = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        try {
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
            if (fbo) {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, fb.framebufferTexture);
                GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, buffer);
            } else {
                GL11.glReadPixels(0, 0, tw, th, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, buffer);
            }
        } finally {
            if (fbo) GL11.glBindTexture(GL11.GL_TEXTURE_2D, binding);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, pack);
        }
        // Capture the composited HUD, including the actual mask and border. GL rows go bottom up.
        int[] box = hud ? MinimapRenderer.hudBounds(w, h) : new int[] { 0, 0, w, h };
        int left = box[0], bottom = h - box[3], wide = box[2] - left, tall = box[3] - box[1];
        if (wide <= 0 || tall <= 0) throw new IllegalStateException("Empty screenshot " + name);
        int[] px = new int[wide * tall];
        for (int row = 0; row < tall; row++) {
            buffer.position((bottom + row) * tw + left);
            buffer.get(px, row * wide, wide);
        }
        File to = new File(new File(dir, "screenshots"), name);
        TestImages batch = images;
        pool().execute(() -> batch.write(px, wide, tall, to));
    }

    private static synchronized ExecutorService pool() {
        if (pool == null) {
            int threads = Math.max(
                1,
                Math.min(
                    2,
                    Runtime.getRuntime()
                        .availableProcessors() / 2));
            // Bound queued raw frames on slow disks and high-resolution displays.
            pool = new ThreadPoolExecutor(
                threads,
                threads,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(2),
                r -> {
                    Thread t = new Thread(r, "wayfarmap-shots");
                    t.setDaemon(true);
                    t.setPriority(Thread.MIN_PRIORITY);
                    return t;
                },
                new ThreadPoolExecutor.CallerRunsPolicy());
        }
        return pool;
    }

    /** Waits for every shot taken so far to be in its file. */
    static synchronized int flush(File dir, TestMetrics metrics) throws java.io.IOException {
        if (pool != null) {
            pool.shutdown();
            boolean interrupted = false;
            while (!pool.isTerminated()) {
                try {
                    pool.awaitTermination(1, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            pool = null;
            if (interrupted) Thread.currentThread()
                .interrupt();
        }
        return images == null ? 0 : images.report(dir, metrics);
    }
}
