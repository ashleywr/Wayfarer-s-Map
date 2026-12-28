package WayFarMap.client;

import java.awt.Desktop;
import java.io.File;
import java.net.URI;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.lwjgl.Sys;

import WayFarMap.Log;

/** Keep platform lookups and application startup off the render thread. */
public final class DesktopLinks {

    private static final Queue<String> FAILED = new ConcurrentLinkedQueue<>();

    private DesktopLinks() {}

    public static void open(File file) {
        CompletableFuture.runAsync(() -> launch(file, file.toURI()));
    }

    public static void browse(String link) {
        CompletableFuture.runAsync(() -> {
            try {
                launch(null, URI.create(link));
            } catch (IllegalArgumentException badLink) {
                FAILED.add(link);
            }
        });
    }

    static String pollFailure() {
        return FAILED.poll();
    }

    private static void launch(File file, URI uri) {
        try {
            Desktop desktop = Desktop.getDesktop();
            if (file == null) desktop.browse(uri);
            else desktop.open(file);
            return;
        } catch (Exception | LinkageError unavailable) {
            try {
                if (Sys.openURL(uri.toASCIIString())) return;
            } catch (RuntimeException | LinkageError fallback) {
                unavailable.addSuppressed(fallback);
            }
            String target = file == null ? uri.toString() : file.getAbsolutePath();
            Log.LOGGER.warn("Could not open " + target, unavailable);
            FAILED.add(target);
        }
    }
}
