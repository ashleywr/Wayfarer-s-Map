package WayFarMap.client.map;

/** Two rows are needed for smoothing a contour on the other side of a region boundary. */
final class RegionEdges {

    static final int WIDTH = 2;
    static final int KNOWN = 1 << 16;
    private final int[][] edges = new int[9][];
    private final int size;

    RegionEdges(int size) {
        this.size = size;
    }

    void put(int dx, int dz, int[] edge) {
        edges[4 + dx + 3 * dz] = edge;
    }

    /** Outside the centre square only. Returns zero where the adjoining region is missing. */
    int sample(int x, int z) {
        int dx = Math.floorDiv(x, size), dz = Math.floorDiv(z, size);
        int[] edge = edges[4 + dx + 3 * dz];
        if (edge == null) return 0;
        int localX = x - dx * size, localZ = z - dz * size;
        if (localX < WIDTH) return edge[localX * size + localZ];
        if (localX >= size - WIDTH) return edge[(WIDTH + size - 1 - localX) * size + localZ];
        if (localZ < WIDTH) return edge[(2 * WIDTH + localZ) * size + localX];
        return edge[(3 * WIDTH + size - 1 - localZ) * size + localX];
    }

    /** Keep only the perimeter in export caches. */
    static int[] copy(PixelSource source) {
        int size = source.size();
        int[] edge = new int[4 * WIDTH * size];
        for (int i = 0; i < WIDTH; i++) {
            for (int j = 0; j < size; j++) {
                edge[i * size + j] = pixel(source, i, j);
                edge[(WIDTH + i) * size + j] = pixel(source, size - 1 - i, j);
                edge[(2 * WIDTH + i) * size + j] = pixel(source, j, i);
                edge[(3 * WIDTH + i) * size + j] = pixel(source, j, size - 1 - i);
            }
        }
        return edge;
    }

    private static int pixel(PixelSource source, int x, int z) {
        if (source.getPixel(x, z) >>> 24 == 0) return 0;
        return KNOWN | (source.getExtra(x, z) & 255) | ((source.getLight(x, z) & 255) << 8);
    }

    /** Both the revision and the source can change when a neighbour is unloaded and later read back. */
    static long revision(MapDimension map, int rx, int rz, boolean reduced) {
        long version = 0;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                PixelSource source = map.loaded(rx + dx, rz + dz, reduced);
                version = 31 * version + System.identityHashCode(source);
                version = 31 * version + (source == null ? 0 : source.getChanges());
            }
        }
        return version;
    }

    static RegionEdges around(MapDimension map, int rx, int rz, boolean reduced, int size) {
        RegionEdges result = new RegionEdges(size);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dz == 0) continue;
                PixelSource source = map.loaded(rx + dx, rz + dz, reduced);
                if (source != null) result.put(dx, dz, copy(source));
            }
        }
        return result;
    }
}
