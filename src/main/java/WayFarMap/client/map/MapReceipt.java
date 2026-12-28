package WayFarMap.client.map;

import java.util.IdentityHashMap;
import java.util.Map;

/** One contiguous dimension download. A gap or a failed save prevents acknowledging the checkpoint. */
final class MapReceipt {

    final long serial;
    final int dimension;
    private final Map<MapRegion, Long> writes = new IdentityHashMap<>();
    private int parts, remaining;
    private boolean gap;
    long stamp;
    private int expected = -1;

    MapReceipt(long serial, int dimension) {
        this.serial = serial;
        this.dimension = dimension;
    }

    boolean accept(int sequence, int records) {
        if (sequence != parts || records <= 0) {
            gap = true;
            return false;
        }
        parts++;
        remaining += records;
        return true;
    }

    void track(MapRegion region) {
        if (region != null) writes.put(region, region.revision());
    }

    void applied() {
        remaining--;
    }

    void finish(int count, long through) {
        expected = count;
        stamp = through;
    }

    int count() {
        return expected;
    }

    boolean complete() {
        return !gap && expected == parts && remaining == 0;
    }

    boolean stored() {
        writes.entrySet()
            .removeIf(
                entry -> entry.getKey()
                    .stored(entry.getValue()));
        return complete() && writes.isEmpty();
    }
}
