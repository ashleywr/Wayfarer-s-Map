package WayFarMap.share;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongConsumer;

/** 32 by 32 chunk selections, packed as 16 words per occupied region. */
final class ChunkSet {

    private static final int STRIDE = 34;
    private final Map<Long, long[]> regions = new HashMap<>();
    private int size;

    int size() {
        return size;
    }

    boolean isEmpty() {
        return size == 0;
    }

    private static long region(long chunk) {
        return (chunk >> 37 << 32) | (((int) chunk >> 5) & 0xFFFFFFFFL);
    }

    private static int index(long chunk) {
        return ((int) chunk & 31) << 5 | (int) (chunk >> 32) & 31;
    }

    boolean contains(long chunk) {
        long[] words = regions.get(region(chunk));
        int bit = index(chunk);
        return words != null && (words[bit >> 6] & (1L << bit)) != 0;
    }

    void add(long chunk) {
        long[] words = regions.computeIfAbsent(region(chunk), k -> new long[16]);
        int bit = index(chunk);
        if ((words[bit >> 6] & (1L << bit)) == 0) {
            words[bit >> 6] |= 1L << bit;
            size++;
        }
    }

    boolean remove(long chunk) {
        long key = region(chunk);
        long[] words = regions.get(key);
        int bit = index(chunk);
        if (words == null || (words[bit >> 6] & (1L << bit)) == 0) return false;
        words[bit >> 6] &= ~(1L << bit);
        size--;
        if (words[bit >> 6] == 0) {
            for (long word : words) if (word != 0) return true;
            regions.remove(key);
        }
        return true;
    }

    void forEach(LongConsumer consumer) {
        regions.forEach((key, words) -> {
            int x = (int) (key >> 32) << 5;
            int z = key.intValue() << 5;
            for (int i = 0; i < words.length; i++) {
                for (long bits = words[i]; bits != 0; bits &= bits - 1) {
                    int bit = i * 64 + Long.numberOfTrailingZeros(bits);
                    consumer.accept((long) (x + (bit & 31)) << 32 | (z + (bit >> 5)) & 0xFFFFFFFFL);
                }
            }
        });
    }

    int radius(int cx, int cz) {
        int[] radius = { 1 };
        forEach(chunk -> {
            int dx = Math.abs((int) (chunk >> 32) - cx);
            int dz = Math.abs((int) chunk - cz);
            radius[0] = Math.max(radius[0], Math.max(dx, dz));
        });
        return radius[0];
    }

    int[] snapshot() {
        int[] result = new int[regions.size() * STRIDE];
        int i = 0;
        for (Map.Entry<Long, long[]> entry : regions.entrySet()) {
            long key = entry.getKey();
            result[i++] = (int) (key >> 32);
            result[i++] = (int) key;
            for (long word : entry.getValue()) {
                result[i++] = (int) (word >> 32);
                result[i++] = (int) word;
            }
        }
        return result;
    }

    static ChunkSet read(int[] data) {
        if (data.length % STRIDE != 0) throw new IllegalArgumentException("Invalid chunk selection length");
        ChunkSet result = new ChunkSet();
        for (int i = 0; i < data.length;) {
            long key = (long) data[i++] << 32 | data[i++] & 0xFFFFFFFFL;
            long[] words = new long[16];
            if (result.regions.put(key, words) != null) throw new IllegalArgumentException("Duplicate selection region");
            for (int j = 0; j < words.length; j++) {
                words[j] = (long) data[i++] << 32 | data[i++] & 0xFFFFFFFFL;
                result.size += Long.bitCount(words[j]);
            }
        }
        return result;
    }

    static ChunkSet legacy(int[] pairs) {
        if (pairs.length == 0) return null;
        if ((pairs.length & 1) != 0) throw new IllegalArgumentException("Invalid chunk pair");
        ChunkSet set = new ChunkSet();
        for (int i = 0; i < pairs.length; i += 2) set.add((long) pairs[i] << 32 | pairs[i + 1] & 0xFFFFFFFFL);
        return set;
    }
}
