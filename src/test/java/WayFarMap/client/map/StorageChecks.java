package WayFarMap.client.map;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import WayFarMap.Config;
import WayFarMap.Options;
import WayFarMap.client.WorldEventsChecks;
import WayFarMap.client.gui.CameraChecks;
import WayFarMap.client.gui.ui.ThemeImageChecks;
import WayFarMap.client.integration.MachineRequestChecks;
import WayFarMap.client.map.export.PictureLibrary;
import WayFarMap.client.map.export.PreviewChecks;
import WayFarMap.client.map.export.TilePyramid;
import WayFarMap.client.map.iso.BlockStoreChecks;
import WayFarMap.client.waypoint.WaypointChecks;
import WayFarMap.io.AsyncLog;
import WayFarMap.io.FileQueue;
import WayFarMap.io.SafeFile;
import WayFarMap.io.WorldIdentity;
import WayFarMap.io.WorldWrites;
import WayFarMap.share.ChunkCodecChecks;
import WayFarMap.share.ChunkSetChecks;
import WayFarMap.share.HeaderChecks;
import WayFarMap.share.TeamMergeChecks;

/** Headless regression checks. Run with ./gradlew storageChecks. */
public final class StorageChecks {

    @TempDir
    Path root;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @AfterEach
    void closeWorker() {
        worker.shutdownNow();
    }

    @Test
    void worldEvents() throws Exception {
        WorldEventsChecks.run();
    }

    @Test
    void camera() throws Exception {
        CameraChecks.run();
    }

    @Test
    void themeImage() throws Exception {
        ThemeImageChecks.run();
    }

    @Test
    void machineRequest() throws Exception {
        MachineRequestChecks.run();
    }

    @Test
    void preview() throws Exception {
        PreviewChecks.run(root);
    }

    @Test
    void waypoint() throws Exception {
        WaypointChecks.run(root);
    }

    @Test
    void blockStore() throws Exception {
        BlockStoreChecks.run(root);
    }

    @Test
    void header() throws Exception {
        HeaderChecks.run(root);
    }

    @Test
    void teamMerge() throws Exception {
        TeamMergeChecks.run(root);
    }

    @Test
    void chunkCodec() throws Exception {
        ChunkCodecChecks.run();
    }

    @Test
    void concurrentDecodeBudget() throws Exception {
        BlockStoreChecks.concurrentBudget();
    }

    @Test
    void chunkSet() throws Exception {
        ChunkSetChecks.run();
    }

    @Test
    void clean() throws IOException {
        MapCleaner cleaner = new MapCleaner();
        Path world = Files.createDirectory(root.resolve("clean"));
        Path dim = Files.createDirectory(world.resolve("dim-18"));
        Path columns = Files.createDirectory(dim.resolve("columns"));
        Path info = Files.write(dim.resolve("dimension.txt"), new byte[7]);
        Path outside = Files.write(world.resolve("waypoints.json"), new byte[19]);
        Files.write(dim.resolve("r.0.0.png"), new byte[11]);
        Files.write(columns.resolve("r.0.0.dat"), new byte[13]);
        check(Arrays.equals(MapCleaner.sizes(dim.toFile()), new long[] { 11, 13, 7 }));
        check(Arrays.equals(MapCleaner.deletableSizes(dim.toFile()), new long[] { 11, 13 }));
        File localMap = world.resolve("map-id.txt")
            .toFile();
        UUID previous = WorldIdentity.readOrCreate(localMap);
        check(cleaner.deleteAll(world.toFile(), false) == 11 && Files.isDirectory(columns));
        UUID next = WorldIdentity.readOrCreate(localMap);
        check(next != null && !next.equals(previous));
        check(cleaner.deleteAll(world.toFile(), true) == 13 && !Files.exists(columns));
        check(Arrays.equals(MapCleaner.deletableSizes(dim.toFile()), new long[] { 0, 0 }));
        check(Arrays.equals(MapCleaner.sizes(dim.toFile()), new long[] { 0, 0, 7 }));
        check(next.equals(WorldIdentity.readOrCreate(localMap)));
        check(cleaner.failures() == 0 && Files.exists(info) && Files.exists(outside));
        try {
            Files.createSymbolicLink(dim.resolve("link"), world);
        } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
            // Some systems require separate privileges to create symbolic links.
            return;
        }
        check(MapCleaner.size(dim.toFile()) == 7);
        check(cleaner.delete2d(dim.toFile()) == 0 && cleaner.failures() == 1);
        check(Files.size(outside) == 19);
    }

    @Test
    void settings() {
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (Options.Option option : Config.OPTIONS) {
            check(keys.add(option.langKey()));
            check(option.parent == null || keys.contains(option.parent.langKey()));
            option.reset();
            check(option.isDefault());
        }
        check(Config.minimapCompass.parent == Config.minimapEnabled);
        check(Config.minimapCompassScale.parent == Config.minimapCompass);
        Config.showUndergroundFluids.set(true);
        check(!Config.oreVeins(false) && !Config.oreVeins(true));
        Config.showClaims.set(true);
        check(Config.showOreVeins.toggleMinimap());
        check(Config.claims(true) && Config.oreVeins(true) && !Config.undergroundFluids(true));
        Config.showClaims.set(false);
        check(!Config.claims(false) && Config.claims(true));
        check(!Config.oreVeins(false) && Config.undergroundFluids(false));
        check(!Config.minimapOwnMobs.get());
        for (Options.Option option : Config.OPTIONS) option.reset();
        Config.flush();
    }

    @Test
    void layerSnapshots() throws IOException {
        FileQueue queue = FileQueue.LAYERS;
        com.google.gson.Gson gson = new com.google.gson.Gson();
        Path file = Files.createDirectory(root.resolve("layers.json"));
        queue.write(file.toFile(), gson, new int[] { 1 });
        check(!queue.finish(50));
        for (int i = 2; i <= 50; i++) queue.write(file.toFile(), gson, new int[] { i });
        check(queue.read(file.toFile(), gson, int[].class).value[0] == 50);
        Files.delete(file);
        check(queue.finish(10000));
        check(queue.read(file.toFile(), gson, int[].class).value[0] == 50);
    }

    @Test
    void transfers() throws IOException {
        File address = Files.createDirectories(root.resolve("servers/host"))
            .toFile();
        UUID first = UUID.randomUUID(), reset = UUID.randomUUID();
        check(address.equals(WorldIdentity.resolve(address, first)));
        check(
            address.equals(
                WorldIdentity.resolve(
                    root.resolve("servers/alias")
                        .toFile(),
                    first)));
        File second = WorldIdentity.resolve(address, reset);
        check(
            second.getName()
                .equals(
                    "host-" + reset.toString()
                        .substring(0, 8)));
        File idFile = new File(address, "map-id.txt");
        UUID map = WorldIdentity.readOrCreate(idFile);
        check(map != null && map.equals(WorldIdentity.readOrCreate(idFile)));
        check(!map.equals(WorldIdentity.readOrCreate(new File(second, "map-id.txt"))));

        MapReceipt gap = new MapReceipt(1, 0);
        check(!gap.accept(1, 1));
        gap.finish(0, 123);
        check(!gap.stored());
        MapReceipt batch = new MapReceipt(2, 0);
        MapRegion region = new MapRegion(1, 2);
        region.setPixel(2, 3, 0xffabcdef);
        long target = region.snapshotForSave().revision;
        check(batch.accept(0, 2));
        batch.track(region);
        batch.applied();
        batch.finish(1, 123);
        check(!batch.complete());
        batch.applied();
        region.saveDone(target, false);
        check(batch.complete() && !batch.stored());
        check(region.snapshotForSave().revision == target);
        region.setPixel(3, 4, 0xff234567);
        region.saveDone(target, true);
        check(batch.stored() && region.isSaveDirty());
    }

    @Test
    void shutdown() throws Exception {
        File folder = root.resolve("old")
            .toFile();
        ExecutorService writer = Executors.newSingleThreadExecutor();
        ExecutorService saver = Executors.newSingleThreadExecutor();
        ExecutorService flat = Executors.newSingleThreadExecutor();
        java.util.concurrent.CountDownLatch flatRelease = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger step = new java.util.concurrent.atomic.AtomicInteger();
        try {
            writer.submit(() -> {
                release.await();
                step.incrementAndGet();
                return null;
            });
            saver.submit(() -> step.addAndGet(2));
            WorldWrites.finish(folder, writer, saver, () -> check(step.compareAndSet(3, 4)));
            flat.submit(() -> {
                flatRelease.await();
                return null;
            });
            WorldWrites.finishFlat(folder, flat);
            WorldWrites.await(
                root.resolve("new")
                    .toFile());
            Future<?> reopen = worker.submit(
                () -> WorldWrites.await(
                    root.resolve("old/../old")
                        .toFile()));
            check(!reopen.isDone() && step.get() < 3);
            release.countDown();
            check(saver.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS));
            check(!reopen.isDone());
            flatRelease.countDown();
            reopen.get(5, java.util.concurrent.TimeUnit.SECONDS);
            check(step.get() == 4);
        } finally {
            release.countDown();
            flatRelease.countDown();
            flat.shutdown();
            writer.shutdown();
            saver.shutdown();
        }
    }

    @Test
    void contours() throws Exception {
        File dir = Files.createDirectory(root.resolve("contours"))
            .toFile();
        MapDimension map = new MapDimension(0, dir, worker);
        MapRegion west = map.getRegion(-1, 0, true), east = map.getRegion(0, 0, true);
        int last = MapRegion.SIZE - 1;
        west.setPixel(last, 7, 0xffabcdef, 45);
        west.setLight(last, 7, MapRegion.TOPO_KNOWN | MapRegion.TOPO_WATER);
        int index = 7 * MapRegion.SIZE + last;
        int alone = Topography.picture(west, false)[index];
        long before = RegionEdges.revision(map, -1, 0, false);
        east.setPixel(0, 7, 0xffabcdef, 81);
        east.setLight(0, 7, MapRegion.TOPO_KNOWN);
        check(RegionEdges.revision(map, -1, 0, false) != before);
        RegionEdges edges = RegionEdges.around(map, -1, 0, false, MapRegion.SIZE);
        int shore = Topography.picture(west, false, edges)[index];
        check(shore != alone && shore != 0);
        for (Future<?> job : map.save(worker, true)) job.get();
        check(
            FlatExport.topography(map, 1)
                .render(-1, 0)[index] == shore);
        MapDimension dark = new MapDimension(42, dir, worker).withPlantless(true);
        check(
            dark.plantless()
                .isDark());
        check(
            FlatExport.topography(dark, 1)
                .render(0, 0)[7 * MapRegion.SIZE] == Topography.picture(east, true)[7 * MapRegion.SIZE]);
    }

    @Test
    void galleryCountsOnWorkerAndPublishesOnlyOnScreen() throws Exception {
        File directory = Files.createDirectory(root.resolve("layers"))
            .toFile();
        FlatExport source = new FlatExport(new MapDimension(0, directory, worker), 1);
        Files.createFile(
            MapRegion.getFile(directory, -1, 0)
                .toPath());
        Files.createFile(
            MapRegion.getFile(directory, 1, 0)
                .toPath());
        PictureLibrary library = new PictureLibrary();
        Thread main = Thread.currentThread();
        boolean[] applied = { false };
        library.layers(Arrays.asList(source), () -> Thread.currentThread() != main, result -> {
            check(Thread.currentThread() == main && result.hasBlocks);
            check(result.sizes[0][0] == 3 * MapRegion.SIZE && result.sizes[0][1] == MapRegion.SIZE);
            applied[0] = true;
        })
            .get();
        check(!applied[0]);
        library.publish();
        check(applied[0]);
    }

    @Test
    void flatExport() throws Exception {
        File directory = Files.createDirectory(root.resolve("export"))
            .toFile();
        MapDimension map = new MapDimension(0, directory, worker);
        MapRegion region = map.getRegion(0, 0, true);
        region.setPixel(1, 2, 0xffabcdef, 70);
        region.setChunkTime(0, 0, 123);
        for (Future<?> job : map.save(worker, true)) job.get();
        java.util.BitSet mapped = MapRegion.mappedChunks(MapRegion.getFile(directory, 0, 0), 0, 0);
        check(mapped != null && mapped.cardinality() == 1 && mapped.get(0));
        File broken = MapRegion.getFile(directory, 1, 0);
        Files.write(broken.toPath(), new byte[] { 1, 2, 3 });
        FlatExport source = new FlatExport(map, 1);
        File output = root.resolve("picture.png")
            .toFile();
        long[] end = new long[2];
        int tiles = TilePyramid.writePicture(source, output, new TilePyramid.Progress() {

            @Override
            public boolean cancelled() {
                return false;
            }

            @Override
            public synchronized void progress(long done, long total) {
                if (done == 0) check(total >= 4);
                end[0] = done;
                end[1] = total;
            }
        });
        check(end[0] > 0 && end[0] == end[1]);
        check(tiles == 1 && source.skippedRegions() == 1 && broken.isFile());
        PreviewChecks.checkGenerated(output);
        check(
            javax.imageio.ImageIO.read(output)
                .getRGB(1, 2) == 0xffabcdef);
    }

    @Test
    void diagnostics() throws IOException {
        Path directory = root.resolve("logs");
        AsyncLog log = new AsyncLog("view");
        File last = null;
        for (int i = 0; i < 7; i++) {
            last = log.open(directory.toFile());
            log.offer("Снимок " + i);
            log.close();
            log.offer("closed");
            check(
                Files.readAllLines(last.toPath())
                    .equals(java.util.Collections.singletonList("Снимок " + i)));
        }
        try (java.util.stream.Stream<Path> files = Files.list(directory)) {
            check(files.count() == 5);
        }
    }

    @Test
    void replacement() throws IOException {
        File file = root.resolve("state")
            .toFile();
        check(SafeFile.load(file, in -> in.read()).state == SafeFile.State.MISSING);
        SafeFile.replace(file, out -> out.write(42));
        try {
            SafeFile.replace(file, out -> {
                out.write(99);
                throw new IOException("test write failure");
            });
            throw new AssertionError("Expected failed write");
        } catch (IOException expected) {
            check(SafeFile.load(file, in -> in.read()).value == 42);
        }
        check(SafeFile.load(file, in -> { throw new SafeFile.Newer(42); }).state == SafeFile.State.NEWER);
        check(
            SafeFile.load(file, in -> { throw new OutOfMemoryError("test allocation failure"); }).state
                == SafeFile.State.UNAVAILABLE);
        check(Files.readAllBytes(file.toPath())[0] == 42);
    }

    @Test
    void clearCave() throws Exception {
        File directory = root.resolve("dim0/caves/2")
            .toFile();
        MapDimension map = new MapDimension(0, directory, worker);
        MapRegion region = map.getRegion(-1, 0, true);
        region.setPixel(511, 2, 0xffabcdef, 48);
        region.setPixel(477, 2, 0xffdeadbe, 48);
        region.setChunkTime(31, 0, 1000);
        for (Future<?> job : map.save(worker, true)) job.get();
        map = new MapDimension(0, directory, worker);
        map.clearWhenLoaded(-1, 0, java.util.Collections.singletonList(-1L << 32));
        check(map.requestLod(-1, 0) == null);
        check(map.pendingClears() == 1 && map.chunkTimeInMemory(-1, 0) == 0 && map.chunkTimeInMemory(-2, 0) < 0);
        check(
            !map.mappedChunks(-1, 0, () -> {})
                .get()
                .get(31));
        check(map.clearNext(false));
        map.retain((x, z) -> false);
        worker.submit(() -> {})
            .get();
        check(!map.clearNext(false));
        check(map.pendingClears() == 0 && map.takeSkippedClears() == 0);
        for (Future<?> job : map.save(worker, true)) job.get();
        MapRegion saved = MapRegion.read(MapRegion.getFile(directory, -1, 0), -1, 0);
        check(saved.getPixel(511, 2) == 0 && saved.getPixel(477, 2) == 0xffdeadbe);
        check(saved.getChunkTime(31, 0) == 0);
    }

    @Test
    void originsFollowEachChunkAcrossTeams() throws Exception {
        File directory = Files.createDirectory(root.resolve("groups"))
            .toFile();
        File png = MapRegion.getFile(directory, 0, 0);
        MapDimension map = new MapDimension(0, directory, worker);
        MapRegion region = map.getRegion(0, 0, true);
        region.setPixel(0, 0, 0xff224466);
        region.received(0, 0, 120, "group A");
        region.received(31, 31, 240, "команда");
        region.setChunkTime(10, 10, 300, true);
        for (Future<?> job : map.save(worker, true)) job.get();
        MapRegion saved = MapRegion.read(png, 0, 0);
        check(saved.isFromTeammate(0, 0) && saved.isFromTeammate(31, 31));
        saved.observedUnchanged(0, 0, "команда", 400);
        saved.observedUnchanged(31, 31, "команда", 400);
        check(!saved.isFromTeammate(0, 0) && !saved.isFromTeammate(31, 31));
        check(saved.getChunkTime(0, 0) == 400 && saved.getChunkTime(31, 31) == 240);
        check(saved.isFromTeammate(10, 10));
        saved.observedUnchanged(0, 0, "group A", 500);
        check(
            saved.getChunkTime(0, 0) == 400 && MapRegion.mappedChunks(png, 0, 0)
                .cardinality() == 3);
    }

    @Test
    void regions() throws Exception {
        File directory = root.resolve("flat")
            .toFile();
        File png = MapRegion.getFile(directory, 0, 0);
        MapDimension map = new MapDimension(0, directory, worker);
        MapRegion region = map.getRegion(0, 0, true);
        region.setPixel(3, 8, 0xff334455, 56);
        region.setLight(3, 8, 12);
        region.setChunkTime(0, 0, 123, true);
        MapRegion.Snapshot old = region.snapshotForSave();
        region.setPixel(4, 8, 0xff121212);
        MapRegion.Snapshot current = region.snapshotForSave();
        region.saveDone(old.revision, true);
        check(region.isSaving() && region.isSaveDirty());
        region.saveDone(current.revision, false);
        map.trim(10, 10, 1);
        check(map.getLoadedRegion(0, 0) == region && !region.isSaving() && region.isSaveDirty());
        check(
            map.save(worker)
                .isEmpty());
        for (Future<?> job : map.save(worker, true)) job.get();
        check(!region.isSaveDirty() && png.isFile());

        Path time = new File(directory, "r.0.0.time").toPath();
        byte[] truncated = Files.readAllBytes(time);
        Files.write(time, Arrays.copyOf(truncated, truncated.length - 2));
        MapRegion partial = MapRegion.read(png, 0, 0);
        check(partial.getExtra(3, 8) == 56 && partial.getLight(3, 8) == 12);
        check(partial.isFromTeammate(0, 0) && !Files.exists(time));
        check(
            MapRegion.read(png, 0, 0)
                .isFromTeammate(0, 0));

        Path saved = root.resolve("old");
        Files.move(png.toPath(), saved);
        Files.createDirectory(png.toPath());
        MapDimension recovering = new MapDimension(0, directory, worker);
        MapRegion overlay = recovering.getRegion(0, 0, true);
        overlay.setPixel(80, 80, 0xff112233, 7);
        check(
            overlay.noSave() && !recovering.isKnownMissing(0, 0)
                && recovering.save(worker)
                    .isEmpty());
        Files.delete(png.toPath());
        Files.move(saved, png.toPath());
        for (Future<?> job : recovering.save(worker, true)) job.get();
        MapRegion merged = MapRegion.read(png, 0, 0);
        check(merged.getPixel(3, 8) == 0xff334455 && merged.getExtra(80, 80) == 7);

        Files.write(png.toPath(), new byte[] { 1, 2, 3 });
        check(MapRegion.load(png, 0, 0, new MapRegion.IoTrace()).state == SafeFile.State.DAMAGED);
        check(directory.list((dir, name) -> name.contains(".bad-")).length == 5);
        check(!png.exists());
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
}
