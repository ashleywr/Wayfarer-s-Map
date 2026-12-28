package WayFarMap.client.map.iso;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

public final class BlockStoreChecks {

    private BlockStoreChecks() {}

    private static BlockStore open(Path root) {
        return new BlockStore(0, root.toFile(), (store, x, z, top, box, added) -> {});
    }

    public static void run(Path root) throws Exception {
        ChunkBlocks air = new ChunkBlocks(1, 1, new int[256], new int[256], new int[256], new int[256]);
        ChunkBlocks ore = new ChunkBlocks(1, 1, new int[256], new int[256], new int[256], new int[256]);
        ore.cells[0] = ChunkBlocks.OPEN_SKY | 241;
        ore.metas = new short[256];
        ore.metas[0] = 8000;
        ChunkBlocks old = ChunkBlocks.decode(ore.encode());
        if (old.wholeMeta(0) != 8000 || old.signature() != ore.signature()) throw new AssertionError();
        ore.metas[0] = 8016;
        if (old.signature() == ore.signature() || old.quietSignature() == ore.quietSignature()
            || old.onlyNoiseChanged(ore)
            || old.changedBox(ore).length != 6) throw new AssertionError();

        legacy(root.resolve("legacy"), air);
        checksum(ore);
        MemoryBudget.export(true);
        if (MemoryBudget.share(32L << 20) != 16L << 20) throw new AssertionError();
        MemoryBudget.export(false);
        if (MemoryBudget.share(32L << 20) != 32L << 20) throw new AssertionError();

        Path file = root.resolve("blocks/r.0.0.wfb");
        BlockStore store = open(root);
        pipeline(store, ore);
        store.put(0, 0, air, new long[7], null);
        store.put(1, 0, air, new long[7], null);
        store.save();
        Path saved = root.resolve("old-3d");
        Files.move(file, saved);
        Files.createDirectory(file);
        store = open(root);
        store.put(2, 0, air, new long[7], null);
        store.save();
        if (!Files.isDirectory(file)) throw new AssertionError();
        Files.delete(file);
        Files.move(saved, file);
        store.save();
        store = open(root);
        if (store.chunk(0, 0) == null || store.chunk(2, 0) == null) throw new AssertionError();
        try (RandomAccessFile broken = new RandomAccessFile(file.toFile(), "rw")) {
            broken.seek(4 + 16 + 12);
            broken.writeInt(Integer.MAX_VALUE);
        }
        store = open(root);
        if (store.chunk(0, 0) == null || store.chunk(1, 0) != null) throw new AssertionError();
        store.save();
        if (open(root).chunk(0, 0) == null) throw new AssertionError();
        if (file.getParent()
            .toFile()
            .list((dir, name) -> name.contains(".bad-")).length != 1) {
            throw new AssertionError();
        }
    }

    private static void checksum(ChunkBlocks ore) throws Exception {
        byte[] packed = ore.encode();
        int[] remap = new int[65536];
        remap[241] = 501;
        ChunkBlocks moved = ChunkBlocks.decode(packed, remap);
        if (moved.legacyMetadata || moved.state(0) != (501 | 8016 << 16)) throw new AssertionError();
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (InflaterInputStream in = new InflaterInputStream(new ByteArrayInputStream(packed))) {
            for (int value; (value = in.read()) != -1;) raw.write(value);
        }
        byte[] bad = raw.toByteArray();
        bad[bad.length - 10] ^= 1;
        ByteArrayOutputStream corrupt = new ByteArrayOutputStream();
        try (DeflaterOutputStream out = new DeflaterOutputStream(corrupt)) {
            out.write(bad);
        }
        try {
            ChunkBlocks.decode(corrupt.toByteArray());
            throw new AssertionError("Corruption with a valid zlib trailer accepted");
        } catch (IOException expected) {
            if (!expected.getMessage()
                .contains("checksum")) throw expected;
        }
    }

    private static void legacy(Path root, ChunkBlocks air) throws Exception {
        byte[] packed = null;
        for (int version = 1; version <= 4; version++) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(data))) {
                out.writeByte(version);
                out.writeShort(1);
                out.writeShort(1);
                out.write(new byte[256 * 13]);
                if (version > 1) out.writeLong(0);
            }
            packed = data.toByteArray();
            if (!ChunkBlocks.decode(packed).legacyMetadata) throw new AssertionError();
        }
        Path file = Files.createDirectories(root.resolve("blocks"))
            .resolve("r.0.0.wfb");
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file))) {
            out.writeInt(0x57464231);
            out.writeLong(1);
            out.writeShort(1);
            out.writeShort(1);
            out.writeInt(packed.length);
            out.write(new byte[1023 * 16]);
            out.write(packed);
        }
        byte[] original = Files.readAllBytes(file);
        BlockStore store = open(root);
        if (!store.chunk(0, 0).legacyMetadata) throw new AssertionError();
        store.put(1, 0, air, new long[7], null);
        store.save();
        if (!Arrays.equals(original, Files.readAllBytes(file.resolveSibling("r.0.0.wfb.v1.bak"))))
            throw new AssertionError();
        BlockStore restored = open(root);
        if (!restored.chunk(0, 0).legacyMetadata || restored.chunk(1, 0).legacyMetadata) throw new AssertionError();
    }

    public static void concurrentBudget() throws Exception {
        java.util.concurrent.atomic.AtomicLong resident = new java.util.concurrent.atomic.AtomicLong(11);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.List<java.util.concurrent.Future<Integer>> attempts = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++) {
                attempts.add(pool.submit(() -> {
                    start.await();
                    int admitted = 0;
                    while (MemoryBudget.reserveDecoded(resident, 5, 40000)) admitted++;
                    return admitted;
                }));
            }
            start.countDown();
            int admitted = 0;
            for (java.util.concurrent.Future<Integer> task : attempts) admitted += task.get();
            if (admitted != 1997 || resident.get() != 9996) throw new AssertionError();
            if (!MemoryBudget.reserveDecoded(resident, 4, 40000) || MemoryBudget.reserveDecoded(resident, 1, 40000))
                throw new AssertionError();
        } finally {
            pool.shutdownNow();
        }
    }

    private static void pipeline(BlockStore store, ChunkBlocks ore) throws Exception {
        FreePipeline pipeline = new FreePipeline(store, (job, worker) -> {}, 40L * 8192);
        try {
            long[] times = { 1 };
            byte[] packed = ore.encode();
            FreePipeline.Snapshot data = pipeline.new Snapshot(times, new ChunkBlocks[1], new byte[][] { packed });
            long initial = data.weight();
            ChunkBlocks first = data.get(0);
            if (data.weight() != initial + first.weight()) throw new AssertionError();
            if (data.releaseDecoded(1) != first.weight() || data.weight() != initial) throw new AssertionError();
            ChunkBlocks second = data.get(0);
            if (first == second || first.signature() != second.signature()) throw new AssertionError();
            java.util.List<long[]> tiles = java.util.Arrays
                .asList(new long[] { FreePipeline.TILE, 1, -3, 0, 0 }, new long[] { FreePipeline.TILE, 1, 0, 2, 1 });
            long important = FreePipeline.Job.id(FreePipeline.TILE, 1, -3, 0);
            java.util.Set<Long> admitted = pipeline.columns.batch(tiles);
            if (admitted.size() != 1 || !admitted.contains(important)) throw new AssertionError();
            pipeline.done(important);
            admitted = pipeline.columns.batch(tiles);
            if (admitted.size() != 1 || admitted.contains(important)) throw new AssertionError();
        } finally {
            pipeline.close();
            pipeline.cache.releaseLoader();
        }
    }
}
