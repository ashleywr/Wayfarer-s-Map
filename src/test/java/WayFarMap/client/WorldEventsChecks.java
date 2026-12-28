package WayFarMap.client;

/** Check portals, respawns and reconnects without requiring a Minecraft client. */
public final class WorldEventsChecks {

    private WorldEventsChecks() {}

    public static void run() {
        WorldEvents lifecycle = new WorldEvents();
        StringBuilder trace = new StringBuilder();
        lifecycle.onDimensionEnd(() -> trace.append('d'));
        lifecycle.onLeave(() -> trace.append('a'));
        lifecycle.onLeave(() -> trace.append('b'));
        Object first = new Object(), second = new Object(), world = new Object(), portal = new Object();
        if (lifecycle.update(null, null) || !lifecycle.update(world, first)) throw new AssertionError();
        if (lifecycle.update(world, null) || lifecycle.update(world, first)) throw new AssertionError();
        if (!lifecycle.update(portal, first) || !"d".contentEquals(trace)) throw new AssertionError(trace);
        if (!lifecycle.update(world, second) || !"ddba".contentEquals(trace)) throw new AssertionError(trace);
        lifecycle.update(null, null);
        lifecycle.update(null, null);
        if (!"ddbadba".contentEquals(trace)) throw new AssertionError(trace);
    }
}
