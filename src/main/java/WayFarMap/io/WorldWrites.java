package WayFarMap.io;

import java.io.File;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import WayFarMap.Log;

/** The render thread owns opening and closing. The shutdown hook may wait concurrently. */
public final class WorldWrites {

    private static final ConcurrentMap<Path, CompletableFuture<Void>> PENDING = new ConcurrentHashMap<>();

    private WorldWrites() {}

    private static Path key(File folder) {
        return folder.toPath()
            .toAbsolutePath()
            .normalize();
    }

    /** Flush after both the final captured chunk and all previous checkpoints. */
    public static void finish(File folder, ExecutorService writer, ExecutorService saver, Runnable flush) {
        Path path = key(folder);
        CompletableFuture<Void> done = new CompletableFuture<>();
        if (PENDING.putIfAbsent(path, done) != null) throw new IllegalStateException("Still saving " + folder);
        CompletableFuture<Void> captures = CompletableFuture.runAsync(() -> {}, writer);
        writer.shutdown();
        saver.execute(() -> {
            try {
                captures.join();
                flush.run();
                done.complete(null);
            } catch (Throwable failure) {
                Log.LOGGER.warn("Could not finish saving " + folder, failure);
                done.completeExceptionally(failure);
            } finally {
                PENDING.remove(path, done);
            }
        });
        saver.shutdown();
    }

    /** Add the flat writer's barrier after handing the 3D stores to finish. Both queues can drain concurrently. */
    public static void finishFlat(File folder, ExecutorService saver) {
        Path path = key(folder);
        CompletableFuture<Void> flat = CompletableFuture.runAsync(() -> {}, saver);
        CompletableFuture<Void> all = PENDING
            .compute(path, (key, blocks) -> blocks == null ? flat : CompletableFuture.allOf(blocks, flat));
        all.whenComplete((ignored, failure) -> PENDING.remove(path, all));
    }

    /** Only this folder needs to wait. Interruption cannot release a still active writer. */
    public static void await(File folder) {
        Path path = key(folder);
        CompletableFuture<Void> done = PENDING.get(path);
        if (done == null) return;
        Log.LOGGER.info("Waiting for the previous map save in {}", folder);
        done.handle((value, error) -> null)
            .join();
        PENDING.remove(path, done);
    }

    public static void shutdown() {
        try {
            CompletableFuture.allOf(
                PENDING.values()
                    .toArray(new CompletableFuture<?>[0]))
                .get(60, TimeUnit.SECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread()
                .interrupt();
        } catch (Exception failure) {
            Log.LOGGER.warn("Map saves did not finish cleanly at shutdown", failure);
        }
    }
}
