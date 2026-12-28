package WayFarMap.io;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.google.gson.Gson;

import WayFarMap.Log;

/** Ordered writes of detached JSON snapshots. A reopen can use the newest snapshot even during a failed save. */
public final class FileQueue {

    public static final FileQueue LAYERS = new FileQueue();

    private final Map<Path, Entry> pending = new HashMap<>();
    private final ScheduledExecutorService writer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "WayFarMap layer saver");
        thread.setDaemon(true);
        return thread;
    });

    private static final class Entry {

        final Object snapshot;
        final Gson gson;
        int failures;

        Entry(Object snapshot, Gson gson) {
            this.snapshot = snapshot;
            this.gson = gson;
        }
    }

    private static Path key(File file) {
        return file.toPath()
            .toAbsolutePath()
            .normalize();
    }

    public <T> SafeFile.Loaded<T> read(File file, Gson gson, Class<T> type) {
        synchronized (this) {
            Entry current = pending.get(key(file));
            if (current != null) return new SafeFile.Loaded<>(SafeFile.State.OK, type.cast(current.snapshot));
        }
        return JsonFile.load(file, gson, type);
    }

    /** The caller must not mutate the snapshot after submission. */
    public synchronized void write(File file, Gson gson, Object snapshot) {
        Path path = key(file);
        Entry old = pending.put(path, new Entry(snapshot, gson));
        if (old == null || old.failures > 0) writer.execute(() -> flush(path));
    }

    private void flush(Path path) {
        Entry current;
        synchronized (this) {
            current = pending.get(path);
            if (current == null) return;
        }
        boolean saved = false;
        try {
            JsonFile.write(path.toFile(), current.gson.toJson(current.snapshot));
            saved = true;
        } catch (IOException | RuntimeException | OutOfMemoryError failure) {
            if (current.failures == 0) Log.LOGGER.warn("Could not save " + path, failure);
        } finally {
            synchronized (this) {
                if (current != pending.get(path)) {
                    writer.execute(() -> flush(path));
                } else if (saved) {
                    pending.remove(path);
                    notifyAll();
                } else {
                    int seconds = Math.min(60, 1 << Math.min(6, current.failures++));
                    writer.schedule(() -> flush(path), seconds, TimeUnit.SECONDS);
                }
            }
        }
    }

    public synchronized boolean finish(long timeoutMillis) {
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        while (!pending.isEmpty()) {
            long remaining = end - System.nanoTime();
            if (remaining <= 0) return false;
            try {
                TimeUnit.NANOSECONDS.timedWait(this, remaining);
            } catch (InterruptedException stopped) {
                Thread.currentThread()
                    .interrupt();
                return false;
            }
        }
        return true;
    }
}
