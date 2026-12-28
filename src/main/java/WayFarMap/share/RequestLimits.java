package WayFarMap.share;

import java.util.Map;
import java.util.WeakHashMap;

/** One budget per connection. Respawns keep the handler, reconnects replace it. */
final class RequestLimits {

    private static final Map<Object, RequestLimits> CONNECTIONS = new WeakHashMap<>();
    private static final int MAX_BAD = 3;
    private static final int BYTES_PER_SECOND = 1024 * 1024;
    private int bad;
    private int bytes;
    private long reset;

    static synchronized RequestLimits forConnection(Object handler) {
        return CONNECTIONS.computeIfAbsent(handler, key -> new RequestLimits());
    }

    static synchronized void clear() {
        CONNECTIONS.clear();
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
