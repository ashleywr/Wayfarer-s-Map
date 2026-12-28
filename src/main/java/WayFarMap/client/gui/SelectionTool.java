package WayFarMap.client.gui;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import WayFarMap.share.ChunkKey;

/** A mouse drag owns its button, action and original dimension until released or cancelled. */
final class SelectionTool {

    interface Filter {

        boolean accepts(int action, int x, int z, int dimension);
    }

    static final class Result {

        final int dimension, action;
        final Set<Long> chunks;

        private Result(int dimension, int action, Set<Long> chunks) {
            this.dimension = dimension;
            this.action = action;
            this.chunks = Collections.unmodifiableSet(chunks);
        }
    }

    private final int limit;
    private final Filter filter;
    private Set<Long> selection = new LinkedHashSet<>();
    private int startX, startZ, endX, endZ, dimension;
    private int button = -1, action = -1;

    SelectionTool(int limit, Filter filter) {
        this.limit = limit;
        this.filter = filter;
    }

    boolean active() {
        return button >= 0;
    }

    int action() {
        return action;
    }

    int width() {
        return Math.abs(endX - startX) + 1;
    }

    int height() {
        return Math.abs(endZ - startZ) + 1;
    }

    Set<Long> chunks() {
        return selection;
    }

    void press(int button, int action, int dimension, int x, int z) {
        this.button = button;
        this.action = action;
        this.dimension = dimension;
        startX = x;
        startZ = z;
        endX = Integer.MIN_VALUE;
        move(dimension, x, z);
    }

    void move(int current, int x, int z) {
        if (!active()) return;
        if (dimension != current) {
            cancel();
            return;
        }
        int lastX = clamp(startX, x), lastZ = clamp(startZ, z);
        if (endX == lastX && endZ == lastZ) return;
        endX = lastX;
        endZ = lastZ;
        selection.clear();
        int maxX = Math.max(startX, endX), maxZ = Math.max(startZ, endZ);
        for (int cx = Math.min(startX, endX); cx <= maxX; cx++) {
            for (int cz = Math.min(startZ, endZ); cz <= maxZ; cz++) {
                if (filter == null || filter.accepts(action, cx, cz, dimension)) selection.add(ChunkKey.of(cx, cz));
            }
        }
    }

    private int clamp(int start, int end) {
        return Math.max(start - (limit - 1), Math.min(start + (limit - 1), end));
    }

    Result release(int released, int current) {
        if (!active() || released != button) return null;
        Result result = current == dimension ? new Result(dimension, action, selection) : null;
        selection = new LinkedHashSet<>();
        cancel();
        return result;
    }

    void cancel() {
        button = action = -1;
        selection.clear();
    }
}
