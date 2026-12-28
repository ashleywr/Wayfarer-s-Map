package WayFarMap.client.map.iso;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;

public final class BlockStoreChecks {

    private BlockStoreChecks() {}

    private static BlockStore open(Path root) {
        return new BlockStore(0, root.toFile(), (store, x, z, top, box, added) -> {});
    }

    public static void run(Path root) throws Exception {
        ChunkBlocks air = new ChunkBlocks(1, 1, new int[256], new int[256], new int[256], new int[256]);
        Path file = root.resolve("blocks/r.0.0.wfb");
        BlockStore store = open(root);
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
        if (file.getParent().toFile().list((dir, name) -> name.contains(".bad-")).length != 1) {
            throw new AssertionError();
        }
    }
}
