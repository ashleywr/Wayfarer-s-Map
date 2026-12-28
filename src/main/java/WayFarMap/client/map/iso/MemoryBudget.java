package WayFarMap.client.map.iso;

import WayFarMap.Config;

/** Limits for cached data. A builder may also hold a temporary decoded chunk. */
final class MemoryBudget {

    private MemoryBudget() {}

    private static volatile boolean exporting;

    static void export(boolean active) {
        exporting = active;
    }

    static long share(long limit) {
        return exporting ? limit / 2 : limit;
    }

    /** Memory of the graphics card for the drawings, in bytes: block by block, and from afar. */
    static final long NEAR_BYTES = 448L << 20, TILE_BYTES = 320L << 20;
    /** Memory for the chunks' columns. */
    static final long COLUMNS_BYTES = Math.max(
        64L << 20,
        Math.min(
            256L << 20,
            Runtime.getRuntime()
                .maxMemory() / 24));

    /** Memory for unpacked regions, in bytes: the setting, or a sixth of the game's memory (256 MB to 2 GB). */
    static long regionBudget() {
        if (Config.isoRegionMemoryMb.get() > 0) {
            return (long) Config.isoRegionMemoryMb.get() << 20;
        }
        return Math.max(
            256L << 20,
            Math.min(
                2048L << 20,
                Runtime.getRuntime()
                    .maxMemory() / 6));
    }
}
