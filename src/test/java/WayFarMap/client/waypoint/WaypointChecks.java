package WayFarMap.client.waypoint;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

public final class WaypointChecks {

    private WaypointChecks() {}

    public static void run(Path root) throws Exception {
        Path directory = Files.createDirectory(root.resolve("markers"));
        Path primary = directory.resolve("waypoints.json");
        WaypointManager manager = WaypointManager.INSTANCE;
        try {
            Path legacy = Files.createDirectory(root.resolve("legacy-waypoints"));
            Path mixed = legacy.resolve("waypoints.json");
            String old = "{\"waypoints\":[{\"name\":\"Home\"},{\"name\":\"Remote\",\"owner\":\"Mate\",\"shareId\":\"123\"}]}";
            Files.write(mixed, old.getBytes(StandardCharsets.UTF_8));
            manager.load(legacy.toFile());
            check(
                manager.getWaypoints()
                    .size() == 2
                    && manager.getMapWaypoints(0)
                        .size() == 1);
            check(Files.isRegularFile(legacy.resolve("team-waypoints.json")));
            check(!new String(Files.readAllBytes(mixed), StandardCharsets.UTF_8).contains("Remote"));
            manager.unload();
            manager.load(legacy.toFile());
            check(
                manager.getWaypoints()
                    .size() == 2);
            manager.removeWaypoint(
                manager.getWaypoints()
                    .get(1));
            manager.unload();
            manager.load(legacy.toFile());
            check(
                manager.getWaypoints()
                    .size() == 1 && "Home".equals(
                        manager.getWaypoints()
                            .get(0).name));
            manager.unload();
            manager.load(directory.toFile());
            manager.addWaypoint(new Waypoint("Портал", 10, 64, 15, -1));
            manager.unload();
            manager.load(directory.toFile());
            manager.addWaypoint(new Waypoint("Mine", 4, 25, -5, 0));
            check(Files.isRegularFile(directory.resolve("waypoints.json.bak")));
            manager.unload();
            Files.write(primary, "{\"waypoints\":[".getBytes(StandardCharsets.UTF_8));
            manager.load(directory.toFile());
            check(
                manager.getWaypoints()
                    .size() == 1 && "Портал".equals(
                        manager.getWaypoints()
                            .get(0).name));
            check(!Files.exists(primary));
            Waypoint newest = null;
            for (int time : new int[] { 200, 100, 300 }) {
                newest = new Waypoint("Death", time, 30, -15, 0);
                newest.diedAt = time;
                manager.addDeathWaypoint(newest, "Death", Collections.emptySet(), 2);
            }
            manager.unload();
            manager.load(directory.toFile());
            check(manager.sameDeath(newest));
            check(
                manager.getWaypointsInGroup("Death")
                    .size() == 2);
            check(
                manager.getWaypointsInGroup("Death")
                    .stream()
                    .noneMatch(w -> w.diedAt == 100));
            manager.respawned();
            manager.unload();
            manager.load(directory.toFile());
            check(!manager.sameDeath(newest));
            Waypoint share = new Waypoint("Old base", 1, 2, 3, 0);
            WaypointManager.setShared(share, true);
            manager.addWaypoint(share);
            manager.removeWaypoint(share);
            manager.unload();
            manager.load(directory.toFile());
            check(
                manager.pendingDeletions()
                    .contains(share.shareId));
            manager.restoreShares(Collections.singletonList(share));
            check(
                !manager.getWaypoints()
                    .contains(share));
            manager.confirmDeletions(Collections.singleton(share.shareId));
            manager.unload();
            manager.load(directory.toFile());
            check(
                manager.pendingDeletions()
                    .isEmpty());
            manager.restoreShares(Collections.singletonList(share));
            manager.restoreShares(Collections.singletonList(share));
            check(
                manager.getWaypoints()
                    .stream()
                    .filter(w -> w.isShared())
                    .count() == 1);
            manager.unload();

            // A temporarily inaccessible path must stay read-only even when it becomes writable.
            Path original = directory.resolve("saved");
            Files.move(primary, original);
            Files.createDirectory(primary);
            manager.load(directory.toFile());
            Files.delete(primary);
            Files.move(original, primary);
            byte[] intact = Files.readAllBytes(primary);
            manager.addWaypoint(new Waypoint("Session", 0, 0, 0, 0));
            check(java.util.Arrays.equals(intact, Files.readAllBytes(primary)));
        } finally {
            manager.unload();
        }
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Waypoint recovery check failed");
    }
}
