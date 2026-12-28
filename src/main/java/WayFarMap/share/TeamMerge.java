package WayFarMap.share;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import WayFarMap.io.SafeFile;

/** Writer-thread cursor. A checkpoint is committed only after the destination region has been replaced. */
final class TeamMerge {

    private static final Pattern REGION = Pattern
        .compile("dim(-?\\d+)/(surface|cave\\d+)/r\\.(-?\\d+)\\.(-?\\d+)\\.bin");

    static final class Entry {

        final File file;
        final String relative;
        final int dimension, layer, x, z;

        Entry(Path path, String relative, Matcher match) {
            file = path.toFile();
            this.relative = relative;
            dimension = Integer.parseInt(match.group(1));
            String name = match.group(2);
            layer = name.equals("surface") ? -1 : Integer.parseInt(name.substring(4));
            x = Integer.parseInt(match.group(3));
            z = Integer.parseInt(match.group(4));
        }
    }

    private final File shared, completed;
    private final Set<String> merged = new LinkedHashSet<>();
    private final ArrayDeque<File> teams = new ArrayDeque<>();
    private final ArrayDeque<Entry> remaining = new ArrayDeque<>();
    private File checkpoint;
    private String team;

    TeamMerge(File shared) throws IOException {
        this.shared = shared;
        completed = new File(shared, "merged-teams.txt");
        if (!Files.notExists(completed.toPath())) {
            merged.addAll(Files.readAllLines(completed.toPath(), StandardCharsets.UTF_8));
        }
        if (Files.notExists(
            shared.getParentFile()
                .toPath()))
            return;
        File[] dirs = shared.getParentFile()
            .listFiles();
        if (dirs == null) throw new IOException("Cannot list " + shared.getParent());
        Arrays.sort(dirs);
        for (File dir : dirs) {
            if (!dir.equals(shared) && !merged.contains(dir.getName())
                && Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) teams.add(dir);
        }
    }

    Entry next() throws IOException {
        while (remaining.isEmpty()) {
            if (team != null) {
                merged.add(team);
                write(completed, String.join("\n", merged));
                team = null;
            }
            if (teams.isEmpty()) return null;
            openTeam();
        }
        return remaining.peek();
    }

    private void openTeam() throws IOException {
        Path root = teams.remove()
            .toPath();
        team = root.getFileName()
            .toString();
        checkpoint = new File(shared, "merge-" + team + ".txt");
        String after = Files.notExists(checkpoint.toPath()) ? ""
            : new String(Files.readAllBytes(checkpoint.toPath()), StandardCharsets.UTF_8);
        try (Stream<Path> paths = Files.walk(root, 3)) {
            Iterator<Path> files = paths.sorted()
                .iterator();
            boolean skip = !after.isEmpty();
            while (files.hasNext()) {
                Path file = files.next();
                String relative = root.relativize(file)
                    .toString()
                    .replace(File.separatorChar, '/');
                Matcher match = REGION.matcher(relative);
                if (!match.matches()) continue;
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid " + file);
                if (!skip) remaining.add(new Entry(file, relative, match));
                if (relative.equals(after)) skip = false;
            }
            if (skip) throw new IOException("Merge checkpoint missing from " + root);
        }
    }

    void commit(Entry entry) throws IOException {
        if (remaining.peek() != entry) throw new IllegalStateException("Out-of-order team map checkpoint");
        write(checkpoint, entry.relative);
        remaining.remove();
    }

    private static void write(File file, String text) throws IOException {
        SafeFile.replace(file, out -> out.write(text.getBytes(StandardCharsets.UTF_8)));
    }
}
