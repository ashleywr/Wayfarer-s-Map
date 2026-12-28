package WayFarMap.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.zip.ZipFile;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import WayFarMap.Config;

final class MapScenarioChecks {

    @TempDir
    Path folder;

    @AfterEach
    void reset() {
        TestSettings.from(new Properties());
    }

    private List<MapScenario> all() {
        reset();
        TestSettings.miniSquare = TestSettings.miniRound = TestSettings.mini3d = true;
        TestSettings.world2d = TestSettings.world3d = true;
        return MapScenario.plan();
    }

    @Test
    void everyRequestedCombinationHasOneStableName() {
        List<MapScenario> plan = all();
        assertEquals(600, plan.size());
        Set<String> names = new HashSet<>();
        for (MapScenario shot : plan) {
            assertTrue(names.add(shot.image()));
            assertEquals(shot.cave ? 35 : 65, shot.y());
            assertEquals(
                shot.column() ? "columns"
                    : !shot.cave ? "surface" : shot.view == MapScenario.View.ISO ? "cut-42" : "cave-2",
                shot.layer());
        }
        for (String level : new String[] { "surface", "cave" }) {
            for (String time : new String[] { "day", "night" }) {
                for (String source : new String[] { "dark", "torch", "lava" }) {
                    String site = "-" + level + "-" + time + "-" + source;
                    for (String view : new String[] { "square", "round", "diorama" }) {
                        for (int size : new int[] { 64, 104, 160 }) {
                            for (int zoom : new int[] { 1, 3, 5 }) {
                                assertTrue(names.remove("map-" + view + site + "-s" + size + "-z" + zoom + ".png"));
                            }
                        }
                    }
                    for (String view : new String[] { "flat", "bare", "biomes", "topo", "chunks" }) {
                        for (int zoom : new int[] { 2, 3, 5, 7 }) {
                            assertTrue(names.remove("map-" + view + site + "-z" + zoom + ".png"));
                        }
                    }
                    for (int zoom : new int[] { 4, 6, 7 })
                        assertTrue(names.remove("map-iso" + site + "-z" + zoom + ".png"));
                }
            }
        }
        assertTrue(names.isEmpty());
    }

    @Test
    void oneShapeAndOneTimeCanRunAlone() {
        reset();
        assertTrue(
            MapScenario.plan()
                .isEmpty());
        TestSettings.miniRound = true;
        TestSettings.time = TestSettings.Time.NIGHT;
        List<MapScenario> shots = MapScenario.plan();
        assertEquals(54, shots.size());
        for (MapScenario shot : shots) {
            assertTrue(shot.night);
            assertEquals(MapScenario.View.ROUND, shot.view);
        }
    }

    @Test
    void configFlushPreservesBothPlayerAndPendingShot() {
        TestMapOptions initial = new TestMapOptions();
        try {
            Config.minimapZoom.set(0);
            Config.minimapEnabled.set(false);
            Config.caveMode.set(Config.CAVES_AUTO);
            Config.mapLightMode.set(Config.LIGHT_DAY);
            Config.minimapOwnView.set(true);
            TestMapOptions player = new TestMapOptions();
            for (MapScenario shot : all()) {
                TestMapOptions.select(shot);
                player.saveAsPlayer(() -> {
                    assertEquals(0, Config.minimapZoom.get());
                    assertTrue(Config.minimapOwnView.get());
                    assertFalse(Config.minimapEnabled.get());
                    assertEquals(Config.CAVES_AUTO, Config.caveMode.get());
                    assertEquals(Config.LIGHT_DAY, Config.mapLightMode.get());
                });
                assertEquals(shot.hud(), Config.minimapEnabled.get());
                assertEquals(shot.cave ? Config.CAVES_ON : Config.CAVES_OFF, Config.caveMode.get());
                assertEquals(Config.LIGHT_AUTO, Config.mapLightMode.get());
                assertEquals(shot.view == MapScenario.View.ISO, Config.isometric.get());
                assertEquals(shot.view != MapScenario.View.BARE, Config.showPlants.get());
                if (shot.hud()) {
                    assertEquals(shot.size, Config.minimapSize.get());
                    assertEquals(shot.zoom, Config.minimapZoom.get());
                    assertFalse(Config.minimapOwnView.get());
                }
            }
        } finally {
            initial.restore();
        }
    }

    @Test
    void pngsAreRightSideUpAndImageFailuresMakeItToTheArchive() throws IOException {
        File dir = folder.toFile();
        TestMetrics metrics = new TestMetrics(dir);
        TestImages images = new TestImages();
        File shots = new File(dir, "screenshots");
        List<MapScenario> plan = all();
        File first = new File(
            shots,
            plan.get(0)
                .image());
        images.write(new int[] { 0x112233, 0x445566, 0x775533, 0x998877 }, 2, 2, first);
        assertEquals(
            0x775533,
            ImageIO.read(first)
                .getRGB(0, 0) & 0xFFFFFF);
        images.write(
            new int[4],
            2,
            2,
            new File(
                shots,
                plan.get(1)
                    .image()));
        images.write(
            new int[4],
            2,
            2,
            new File(
                first,
                plan.get(2)
                    .image()));
        assertEquals(2, images.report(dir, metrics));
        metrics.close();
        String issues = String.join("\n", Files.readAllLines(folder.resolve("issues.tsv")));
        assertTrue(issues.contains(plan.get(1).id));
        assertTrue(issues.contains(plan.get(2).id));
        assertTrue(issues.contains("uniform brightness"));
        assertTrue(issues.contains("write failed"));
        File zip = new File(dir, "test.zip");
        TestArchive.pack(dir, zip);
        try (ZipFile contents = new ZipFile(zip)) {
            assertTrue(
                contents.getEntry("Test/screenshots/" + first.getName())
                    .getSize() > 0);
            assertTrue(
                contents.getEntry("Test/images.tsv")
                    .getSize() > 0);
            assertTrue(
                contents.getEntry("Test/issues.tsv")
                    .getSize() > 0);
        }
    }
}
