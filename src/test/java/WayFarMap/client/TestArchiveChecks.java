package WayFarMap.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class TestArchiveChecks {

    private static final String ZIP = "wayfarmap-test.zip";
    private static final String[] GENERATED = { "allblocks.log", "allblocks-layout.tsv", "checks.tsv", "region.tsv",
        "region-layout.png", "scenarios.tsv", "results.tsv", "performance.tsv", "timeline.tsv", "lag.tsv", "issues.tsv",
        "summary.txt", "images.tsv", "environment.tsv", "screenshots/ab-001-map-test.png",
        "screenshots/map-round-cave-day-lava-s64-z1.png", "screenshots/ab-motion-zoom-002,500.png",
        "wayfarmap-bench/bench.log", "wayfarmap-bench/cut-back-now.png", "wayfarmap-bench/final.png",
        "logs/2d-2026-01-02_16-23-45-000-1234.log", "logs/view3d-run.log", "logs/3d-run.log",
        "logs/fml-client-latest.log", "logs/latest.log", "logs/ForgeModLoader-client-0.log" };
    private static final String[] PERSONAL = { "other.zip", ".wayfarer-temp.tmp", "private.txt", "logs/notes.log",
        "screenshots/holiday.png", "screenshots/map-my-base.png", "screenshots/ab-trip.png",
        "screenshots/personal/map-extra.png", "wayfarmap-bench/other.png", "TestSettings.properties",
        "ToggleTest.properties" };

    @TempDir
    Path dir;

    private final Properties settings = new Properties();

    private void write(String name) throws IOException {
        Path path = dir.resolve(name);
        Files.createDirectories(path.getParent());
        Files.write(path, name.getBytes(StandardCharsets.UTF_8));
    }

    private boolean prepare() throws IOException {
        return TestArchive.prepare(dir.toFile(), settings);
    }

    private void pack() throws IOException {
        TestArchive.pack(
            dir.toFile(),
            dir.resolve(ZIP)
                .toFile());
    }

    private static byte[] read(ZipFile archive, String name) throws IOException {
        try (InputStream input = archive.getInputStream(archive.getEntry("Test/" + name))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int b;
            while ((b = input.read()) != -1) out.write(b);
            return out.toByteArray();
        }
    }

    @Test
    void packsOnlyGeneratedFilesAndPublishesMatchingMarker() throws IOException {
        assertFalse(prepare());
        for (String file : GENERATED) write(file);
        for (String file : PERSONAL) write(file);
        write(ZIP);
        pack();
        try (ZipFile archive = new ZipFile(
            dir.resolve(ZIP)
                .toFile())) {
            assertEquals(GENERATED.length + 2, archive.size());
            for (String file : GENERATED) assertArrayEquals(Files.readAllBytes(dir.resolve(file)), read(archive, file));
            assertArrayEquals(Files.readAllBytes(dir.resolve("DONE")), read(archive, "DONE"));
            assertArrayEquals(
                Files.readAllBytes(dir.resolve("run-settings.properties")),
                read(archive, "run-settings.properties"));
        }
        byte[] previous = Files.readAllBytes(dir.resolve(ZIP));
        assertFalse(prepare());
        assertFalse(Files.exists(dir.resolve("DONE")));
        for (String file : GENERATED) assertFalse(Files.exists(dir.resolve(file)), file);
        for (String file : PERSONAL)
            assertArrayEquals(file.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(dir.resolve(file)));
        assertArrayEquals(previous, Files.readAllBytes(dir.resolve(ZIP)));
    }

    @Test
    void resumeRequiresAnUnfinishedRunWithEquivalentSettings() throws IOException {
        settings.setProperty("mods", "Тест");
        settings.setProperty("miniRound", "true");
        assertFalse(prepare());
        write("allblocks.log");
        write("screenshots/map-round-cave-day-lava-s64-z1.png");
        settings.clear();
        settings.setProperty("miniRound", "true");
        settings.setProperty("mods", "Тест");
        assertTrue(prepare());
        assertTrue(Files.exists(dir.resolve("allblocks.log")));
        assertTrue(Files.exists(dir.resolve("screenshots/map-round-cave-day-lava-s64-z1.png")));
        settings.setProperty("miniRound", "false");
        assertFalse(prepare());
        assertFalse(Files.exists(dir.resolve("allblocks.log")));
        assertFalse(Files.exists(dir.resolve("screenshots/map-round-cave-day-lava-s64-z1.png")));
        Properties saved = new Properties();
        try (Reader reader = Files.newBufferedReader(dir.resolve("run-settings.properties"))) {
            saved.load(reader);
        }
        assertEquals(settings, saved);
    }

    @Test
    void invalidSnapshotDoesNotResumeAnUnknownConfiguration() throws IOException {
        write("allblocks.log");
        Files.write(dir.resolve("run-settings.properties"), "x=\\uXXXX".getBytes(StandardCharsets.UTF_8));
        assertFalse(prepare());
        assertFalse(Files.exists(dir.resolve("allblocks.log")));
    }

    @Test
    void unsafeTargetDoesNotMarkTheRunFinished() throws IOException {
        assertFalse(prepare());
        write("summary.txt");
        Files.createDirectory(dir.resolve(ZIP));
        assertThrows(IOException.class, this::pack);
        assertFalse(Files.exists(dir.resolve("DONE")));
        assertTrue(prepare());
        assertTrue(Files.exists(dir.resolve("summary.txt")));
    }

    @Test
    void linkedFilesAndDirectoriesAreNeverFollowed() throws IOException {
        assertFalse(prepare());
        write("private.txt");
        write("user/ab-001-map-test.png");
        write("allblocks.log");
        try {
            Files.createSymbolicLink(dir.resolve("summary.txt"), dir.resolve("private.txt"));
            Files.createSymbolicLink(dir.resolve("screenshots"), dir.resolve("user"));
        } catch (FileSystemException | UnsupportedOperationException e) {
            assumeTrue(false, "Symlinks unavailable on this filesystem");
        }
        pack();
        try (ZipFile archive = new ZipFile(
            dir.resolve(ZIP)
                .toFile())) {
            assertEquals(3, archive.size());
            assertFalse(
                archive.stream()
                    .anyMatch(
                        entry -> entry.getName()
                            .endsWith(".txt")
                            || entry.getName()
                                .endsWith(".png")));
        }
        assertThrows(IOException.class, this::prepare);
        assertTrue(Files.exists(dir.resolve("allblocks.log")));
        assertTrue(Files.isSymbolicLink(dir.resolve("screenshots")));
        assertTrue(Files.exists(dir.resolve("user/ab-001-map-test.png")));
        assertTrue(Files.exists(dir.resolve("private.txt")));
    }
}
