package WayFarMap.share;

/** Signed X in the high word and signed Z in the low word. Also used for region coordinates. */
public final class ChunkKey {

    private ChunkKey() {}

    public static long of(int x, int z) {
        return (long) x << 32 | (z & 0xFFFFFFFFL);
    }

    public static int x(long key) {
        return (int) (key >> 32);
    }

    public static int z(long key) {
        return (int) key;
    }

    public static long region(long chunk) {
        return of(x(chunk) >> 5, z(chunk) >> 5);
    }
}
