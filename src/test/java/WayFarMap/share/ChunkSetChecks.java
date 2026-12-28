package WayFarMap.share;

public final class ChunkSetChecks {

    private ChunkSetChecks() {}

    public static void run() {
        ChunkSet set = ChunkSet.legacy(new int[] { -33, -32, 0, 0, -33, -32, -1, 31 });
        if (set.size() != 3 || !set.contains(pack(-33, -32)) || set.contains(pack(31, 0))) throw new AssertionError();
        if (!set.remove(pack(-1, 31)) || set.remove(pack(-1, 31))) throw new AssertionError();
        for (int x = -300; x < 300; x++) {
            for (int z = -250; z < 250; z++) set.add(pack(x, z));
        }
        int[] snapshot = set.snapshot();
        if (set.size() != 300000 || snapshot.length * 4 > 45000 || set.radius(0, 0) != 300) throw new AssertionError();
        ChunkSet restored = ChunkSet.read(snapshot);
        if (restored.size() != set.size()) throw new AssertionError();
        restored.forEach(chunk -> {
            if (!set.remove(chunk)) throw new AssertionError();
        });
        if (!set.isEmpty() || set.snapshot().length != 0) throw new AssertionError();
    }

    private static long pack(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }
}
