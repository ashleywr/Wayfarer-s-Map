package WayFarMap.share;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** One budget per connection. Respawns keep the handler, reconnects replace it. */
final class RequestLimits {

    private static final Map<Object, RequestLimits> CONNECTIONS = new WeakHashMap<>();
    private static final int MAX_BAD = 3;
    private static final int BYTES_PER_SECOND = 1024 * 1024;

    enum Kind {

        HELLO(1, 5),
        MAP_READY(4, 5),
        STORED(40, 1),
        POLLUTION(1, 1),
        MACHINE(16, 1),
        WAYPOINTS(80, 1),
        TELEPORT(4, 1),
        UPLOAD(64, 1),
        LOAD_DONE(64, 1),
        LOAD_CHUNKS(256, 1),
        SAVED_REQUEST(256, 1),
        SAVED_SCAN(32, 1);

        final int count;
        final long interval;

        Kind(int count, int seconds) {
            this.count = count;
            interval = seconds * 1000000000L;
        }
    }

    private static final Map<UUID, Integer> BACKFILL = new HashMap<>();
    private static long day;
    private final long[] start = new long[Kind.values().length];
    private final int[] counts = new int[start.length];
    private int bad;
    private int bytes;
    private long reset;

    static synchronized RequestLimits forConnection(Object handler) {
        return CONNECTIONS.computeIfAbsent(handler, key -> new RequestLimits());
    }

    static synchronized void clear() {
        CONNECTIONS.clear();
        BACKFILL.clear();
    }

    static boolean allow(Object handler, Kind kind) {
        return handler != null && forConnection(handler).take(kind, System.nanoTime());
    }

    synchronized boolean take(Kind kind, long now) {
        int i = kind.ordinal();
        if (counts[i] == 0 || now - start[i] >= kind.interval) {
            counts[i] = 0;
            start[i] = now;
        }
        if (counts[i] >= kind.count || kind == Kind.UPLOAD && bad >= MAX_BAD) return false;
        counts[i]++;
        return true;
    }

    static boolean withinBorder(int x, int z) {
        return x >= -1875000 && x < 1875000 && z >= -1875000 && z < 1875000;
    }

    /** Count by player across reconnects, and expire all counters at midnight UTC. */
    static synchronized boolean backfill(UUID id, int limit, long now) {
        return backfill(id, limit, now, 1);
    }

    static synchronized boolean backfill(UUID id, int limit, long now, int amount) {
        if (amount <= 0 || amount > limit) return false;
        long today = now / 86400000L;
        if (today != day) {
            BACKFILL.clear();
            day = today;
        }
        int count = BACKFILL.getOrDefault(id, 0);
        if (count > limit - amount) return false;
        BACKFILL.put(id, count + amount);
        return true;
    }

    synchronized boolean allowUpload(int length) {
        long now = System.nanoTime();
        if (now - reset >= 1000000000L || reset == 0) {
            reset = now;
            bytes = 0;
        }
        if (bad >= MAX_BAD || length < 0 || length > BYTES_PER_SECOND - bytes) return false;
        bytes += length;
        return true;
    }

    synchronized boolean badUpload() {
        return ++bad == MAX_BAD;
    }
}
