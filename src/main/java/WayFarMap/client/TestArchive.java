package WayFarMap.client;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import WayFarMap.io.SafeFile;

/** The same set of generated files is used for cleanup and archiving. User files and past ZIPs are never inputs. */
final class TestArchive {

    private static final String SETTINGS = "run-settings.properties";
    private static final String[] OUTPUTS = { SETTINGS, "allblocks.log", "allblocks-layout.tsv", "checks.tsv",
        "region.tsv", "region-layout.png", "scenarios.tsv", "results.tsv", "performance.tsv", "timeline.tsv", "lag.tsv",
        "issues.tsv", "summary.txt", "images.tsv", "environment.tsv" };
    private static final String[] FOLDERS = { "screenshots", "wayfarmap-bench", "logs" };
    private static final Pattern MAP_LOG = Pattern.compile("(?:2d|3d|view3d)-[a-zA-Z0-9._-]+\\.log");
    private static final Pattern SHOT = Pattern.compile(
        "(?:ab-(?:\\p{Nd}+-(?:game|map)|motion)-[^:\\\\]+|map-[a-z0-9_]+-(?:surface|cave)-(?:day|night)-[a-z]+(?:-s[0-9]+)?-z[0-9]+)\\.png");
    private static final Pattern BENCH = Pattern.compile(
        "(?:base|final|zoom-far|zoom-near|(?:yaw360|R|pitch|zoom|pan|pan-far|cut|cut-back|cut-yaw|cut-zoom|cut-end)-(?:now|settled))\\.png");

    private TestArchive() {}

    /** Only an unfinished run with the same effective settings can reuse shots and measurements. */
    static boolean prepare(File dir, Properties settings) throws IOException {
        Path root = Files.createDirectories(dir.toPath());
        Path snapshot = root.resolve(SETTINGS);
        Path done = root.resolve("DONE");
        List<Path> files = outputs(root, true);
        boolean finished = present(done, false, true);
        if (!finished && files.contains(snapshot) && matches(snapshot, settings)) return true;

        // Invalidate the snapshot first so an interrupted cleanup cannot be mistaken for an unfinished test.
        if (files.remove(snapshot)) Files.delete(snapshot);
        for (Path file : files) Files.delete(file);
        if (finished) Files.delete(done);
        SafeFile.replace(snapshot.toFile(), out -> {
            try (Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8)) {
                settings.store(writer, "Wayfarer's Map test run");
            }
        });
        return false;
    }

    private static boolean matches(Path snapshot, Properties settings) throws IOException {
        Properties previous = new Properties();
        try (Reader reader = new InputStreamReader(
            Files.newInputStream(snapshot, NOFOLLOW_LINKS),
            StandardCharsets.UTF_8)) {
            previous.load(reader);
            return previous.equals(settings);
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    /** The on-disk marker is published only after closing and replacing the entire ZIP. */
    static void pack(File dir, File zip) throws IOException {
        Path root = dir.toPath();
        Path done = root.resolve("DONE");
        List<Path> files = outputs(root, false);
        if (!zip.getName()
            .endsWith(".zip")
            || !dir.getAbsoluteFile()
                .equals(
                    zip.getAbsoluteFile()
                        .getParentFile())) {
            throw new IOException("Invalid test archive location: " + zip);
        }
        present(zip.toPath(), false, true);
        present(done, false, true);
        byte[] marker = ("finished " + Instant.now() + "\n").getBytes(StandardCharsets.UTF_8);
        SafeFile.replace(zip, out -> {
            try (ZipOutputStream archive = new ZipOutputStream(new BufferedOutputStream(out, 65536))) {
                archive.setLevel(Deflater.BEST_SPEED);
                byte[] buffer = new byte[65536];
                for (Path file : files) {
                    String name = root.relativize(file)
                        .toString()
                        .replace(File.separatorChar, '/');
                    archive.putNextEntry(new ZipEntry("Test/" + name));
                    try (InputStream input = Files.newInputStream(file, NOFOLLOW_LINKS)) {
                        int n;
                        while ((n = input.read(buffer)) != -1) archive.write(buffer, 0, n);
                    }
                    archive.closeEntry();
                }
                archive.putNextEntry(new ZipEntry("Test/DONE"));
                archive.write(marker);
                archive.closeEntry();
            }
        });
        SafeFile.replace(done.toFile(), out -> out.write(marker));
    }

    static boolean logName(String name) {
        return name.equals("latest.log") || name.equals("fml-client-latest.log")
            || name.equals("ForgeModLoader-client-0.log")
            || MAP_LOG.matcher(name)
                .matches();
    }

    private static boolean generated(String folder, String name) {
        if (folder.equals("logs")) return logName(name);
        if (folder.equals("wayfarmap-bench")) return name.equals("bench.log") || BENCH.matcher(name)
            .matches();
        return SHOT.matcher(name)
            .matches();
    }

    /** Inspect at most one directory level. A link in a future output path must stop the run before writers open. */
    private static List<Path> outputs(Path root, boolean preparing) throws IOException {
        if (!present(root, true, true)) throw new NoSuchFileException(root.toString());
        List<Path> files = new ArrayList<>();
        for (String name : OUTPUTS) {
            Path file = root.resolve(name);
            if (present(file, false, preparing)) files.add(file);
        }
        for (String folder : FOLDERS) {
            Path path = root.resolve(folder);
            if (!present(path, true, preparing)) continue;
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(path)) {
                for (Path file : entries) {
                    if (generated(
                        folder,
                        file.getFileName()
                            .toString())
                        && present(file, false, preparing)) files.add(file);
                }
            }
        }
        Collections.sort(files);
        return files;
    }

    private static boolean present(Path path, boolean directory, boolean strict) throws IOException {
        try {
            BasicFileAttributes info = Files.readAttributes(path, BasicFileAttributes.class, NOFOLLOW_LINKS);
            if (directory ? info.isDirectory() : info.isRegularFile()) return true;
            if (strict) throw new IOException("Unsafe test output path: " + path);
            return false;
        } catch (NoSuchFileException absent) {
            return false;
        }
    }
}
