package WayFarMap.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class TestMenuChecks {

    @TempDir
    Path game;

    @Test
    void switchWorksInAnOrdinaryGameDirectory() throws IOException {
        Path toggle = game.resolve("wayfarmap/Test/ToggleTest.properties");
        assertFalse(TestSettings.readToggle(game.toFile()));
        assertTrue(
            Files.readAllLines(toggle, StandardCharsets.UTF_8)
                .contains("test=false"));
        Files.write(toggle, "test=true\n".getBytes(StandardCharsets.UTF_8));
        assertTrue(TestSettings.readToggle(game.toFile()));
        assertTrue(
            TestSettings.writeToggle(
                toggle.getParent()
                    .toFile(),
                false));
        assertFalse(TestSettings.readToggle(game.toFile()));
    }

    @Test
    void malformedSwitchLeavesTheMainMenuAvailable() throws IOException {
        Path dir = Files.createDirectories(game.resolve("wayfarmap/Test"));
        Path toggle = dir.resolve("ToggleTest.properties");
        byte[] text = "test=true\nbroken=\\uXXXX\n".getBytes(StandardCharsets.UTF_8);
        Files.write(toggle, text);
        assertFalse(TestSettings.readToggle(game.toFile()));
        assertArrayEquals(text, Files.readAllBytes(toggle));
    }

    @Test
    void oldSettingsMigrateAndKeepTheNewSwitch() throws IOException {
        Path old = game.resolve("wayfarmap-test.properties");
        Files.write(old, "test=true\nbench=true\n".getBytes(StandardCharsets.UTF_8));
        assertTrue(TestSettings.readToggle(game.toFile()));
        Path dir = game.resolve("wayfarmap/Test");
        assertTrue(
            Files.readAllLines(dir.resolve("TestSettings.properties"), StandardCharsets.UTF_8)
                .contains("bench=true"));
        assertTrue(TestSettings.writeToggle(dir.toFile(), false));
        Files.write(old, "test=true\n".getBytes(StandardCharsets.UTF_8));
        assertFalse(TestSettings.readToggle(game.toFile()));
    }
}
