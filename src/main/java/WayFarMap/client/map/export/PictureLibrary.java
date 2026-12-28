package WayFarMap.client.map.export;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import WayFarMap.Log;

/** Serializes gallery modifications and publishes results on the screen's render thread. */
public final class PictureLibrary {

    private static final ExecutorService FILES = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "WayFarMap gallery");
        thread.setDaemon(true);
        return thread;
    });

    public static final class Snapshot {

        public final List<MapPictures.Picture> pictures = MapPictures.list();
        public final long bytes = MapPictures.folderSize();
        public final Map<File, int[]> dimensions = new HashMap<>();

        public Snapshot() {
            for (MapPictures.Picture picture : pictures) {
                dimensions.put(picture.image, MapPictures.dimensions(picture.image));
            }
        }
    }

    private final ConcurrentLinkedQueue<Runnable> finished = new ConcurrentLinkedQueue<>();

    /** One scan of the available layers. Workers receive only sources captured by the screen. */
    public static final class Layers {

        public final long[][] sizes;
        public final boolean hasBlocks;

        private Layers(List<? extends TilePyramid.Source> sources, BooleanSupplier probe) {
            sizes = new long[sources.size()][];
            for (int i = 0; i < sizes.length; i++) {
                if (Thread.currentThread()
                    .isInterrupted()) {
                    hasBlocks = false;
                    return;
                }
                TilePyramid.Source source = sources.get(i);
                sizes[i] = TilePyramid.pictureSize(source.tiles(), source.tileSize());
            }
            hasBlocks = probe.getAsBoolean();
        }
    }

    public Future<?> layers(List<? extends TilePyramid.Source> sources, BooleanSupplier probe, Consumer<Layers> apply) {
        return submit(() -> new Layers(sources, probe), apply);
    }

    public <T> Future<?> submit(Supplier<T> read, Consumer<T> apply) {
        return FILES.submit(() -> {
            try {
                T result = read.get();
                if (!Thread.currentThread()
                    .isInterrupted()) finished.add(() -> apply.accept(result));
            } catch (RuntimeException | OutOfMemoryError failure) {
                Log.LOGGER.warn("Could not update the map gallery", failure);
                finished.add(() -> apply.accept(null));
            }
        });
    }

    public void publish() {
        Runnable result;
        while ((result = finished.poll()) != null) result.run();
    }
}
