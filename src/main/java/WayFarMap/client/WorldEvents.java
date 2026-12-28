package WayFarMap.client;

import java.util.ArrayList;
import java.util.List;

import WayFarMap.Log;

/** Game-thread lifecycle. Connection and world use identity, even when the server reuses the same address. */
final class WorldEvents {

    private final List<Runnable> dimension = new ArrayList<>();
    private final List<Runnable> leave = new ArrayList<>();
    private Object connection, world;

    void onDimensionEnd(Runnable action) {
        dimension.add(action);
    }

    void onLeave(Runnable action) {
        leave.add(action);
    }

    /** True when a new world is available. The player can be temporarily absent during respawn. */
    boolean update(Object next, Object channel) {
        boolean switched = channel != null && connection != null && connection != channel;
        if (world == next && !switched) {
            if (next != null && channel != null) connection = channel;
            return false;
        }
        if (world != null) {
            run(dimension);
            if (next == null || switched) run(leave);
        }
        world = next;
        if (next == null) connection = null;
        else if (channel != null) connection = channel;
        return next != null;
    }

    private static void run(List<Runnable> actions) {
        for (int i = actions.size() - 1; i >= 0; i--) {
            try {
                actions.get(i)
                    .run();
            } catch (RuntimeException | LinkageError failure) {
                Log.LOGGER.warn("Could not release a world resource", failure);
            }
        }
    }
}
