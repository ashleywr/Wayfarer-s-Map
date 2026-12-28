package WayFarMap.share;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import WayFarMap.io.SafeFile;

public final class TeamMergeChecks {

    private TeamMergeChecks() {}

    public static void run(Path root) throws Exception {
        File shared = root.resolve("teams/everyone")
            .toFile();
        check(new TeamMerge(shared).next() == null);
        Path dir = Files.createDirectories(root.resolve("teams/aa01/dim-1/cave12"));
        Files.write(dir.resolve("r.-1.4.bin"), new byte[] { 1 });
        Files.write(dir.resolve("r.0.-1.bin"), new byte[] { 2 });
        TeamMerge merge = new TeamMerge(shared);
        TeamMerge.Entry first = merge.next();
        check(first.x == -1 && first.z == 4 && first.dimension == -1 && first.layer == 12);
        merge.commit(first);
        TeamMerge.Entry second = merge.next();
        check(second.x == 0 && second.z == -1);
        SafeFile.Loaded<Void> bad = SafeFile.inspect(second.file, in -> {
            throw new SafeFile.Damaged("incomplete merge source");
        });
        check(bad.state == SafeFile.State.DAMAGED && second.file.exists());
        check(!new File(shared, "merged-teams.txt").exists());
        TeamMerge resumed = new TeamMerge(shared);
        check(resumed.next().file.equals(second.file));
        resumed.commit(resumed.next());
        check(resumed.next() == null && new TeamMerge(shared).next() == null);
        check(
            Files.readAllLines(new File(shared, "merged-teams.txt").toPath())
                .contains("aa01"));
    }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError();
    }
}
