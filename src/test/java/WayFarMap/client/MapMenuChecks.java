package WayFarMap.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class MapMenuChecks {

    private static final String[] SUITES = { "miniSquare", "miniRound", "mini3d", "world2d", "world3d" };

    @TempDir
    Path folder;

    @AfterEach
    void reset() {
        TestSettings.from(new Properties());
    }

    @Test
    void allMapSelectionsRoundTripWithoutABlockGrid() {
        for (int mask = 0; mask < 1 << SUITES.length; mask++) {
            Properties p = new Properties();
            p.setProperty("auto", "true");
            for (int i = 0; i < SUITES.length; i++) {
                p.setProperty(SUITES[i], String.valueOf((mask & (1 << i)) != 0));
            }
            TestSettings.from(p);
            assertTrue(TestSettings.save(folder.toFile()));
            reset();
            TestSettings.load(folder.toFile());
            assertEquals(mask != 0, TestSettings.mapsOn());
            assertEquals(mask == 0, TestSettings.nothing());
            assertTrue(TestSettings.auto);
            assertFalse(TestSettings.partial());
            assertEquals(TestSettings.Time.BOTH, TestSettings.time);
            boolean[] loaded = { TestSettings.miniSquare, TestSettings.miniRound, TestSettings.mini3d,
                TestSettings.world2d, TestSettings.world3d };
            for (int i = 0; i < loaded.length; i++) {
                assertEquals((mask & (1 << i)) != 0, loaded[i], SUITES[i]);
            }
        }
    }

    @Test
    void optionsAndBlocksKeepOneAnothersSelections() {
        Properties legacy = new Properties();
        legacy.setProperty("mods", "minecraft");
        legacy.setProperty("only", "gregtech.*");
        legacy.setProperty("multiblocks", "MODS");
        legacy.setProperty("multiMods", "gregtech");
        legacy.setProperty("bench", "on");
        legacy.setProperty("time", "night");
        TestSettings.from(legacy);
        assertFalse(TestSettings.mapsOn());
        assertFalse(TestSettings.nothing());
        Properties options = TestSettings.snapshot();
        options.setProperty("miniRound", "true");
        assertFalse(TestSettings.mapsOn());
        assertTrue(TestSettings.save(folder.toFile(), options));
        assertTrue(TestSettings.mods.contains("minecraft"));
        assertTrue(TestSettings.selected("gregtech", "gregtech:block@0", ""));
        Properties blocks = TestSettings.snapshot();
        blocks.setProperty("mods", "");
        blocks.setProperty("regex", "");
        assertTrue(TestSettings.save(folder.toFile(), blocks));
        reset();
        TestSettings.load(folder.toFile());
        assertFalse(TestSettings.partial());
        assertTrue(TestSettings.miniRound);
        assertTrue(TestSettings.multiOn());
        assertTrue(TestSettings.multiMods.contains("gregtech"));
        assertTrue(TestSettings.bench);
        assertEquals(TestSettings.Time.NIGHT, TestSettings.time);
    }

    @Test
    void savingToAnInvalidDirectoryLeavesDraftUnapplied() throws IOException {
        reset();
        Properties options = TestSettings.snapshot();
        options.setProperty("world3d", "true");
        options.setProperty("auto", "true");
        Path file = Files.createFile(folder.resolve("file"));
        assertFalse(TestSettings.save(file.toFile(), options));
        assertFalse(TestSettings.auto);
        assertTrue(TestSettings.nothing());
    }
}
