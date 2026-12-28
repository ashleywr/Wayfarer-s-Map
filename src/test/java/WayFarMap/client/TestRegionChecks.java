package WayFarMap.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import WayFarMap.client.TestRegion.Cell;
import WayFarMap.client.TestRegion.Column;

final class TestRegionChecks {

    @Test
    void allSixCameraPositionsHaveClearanceAndExpectedLight() {
        for (boolean cave : new boolean[] { false, true }) {
            for (int light = 0; light < 3; light++) {
                int x = TestRegion.x(light), z = TestRegion.z(light), y = TestRegion.feet(cave, light);
                Column center = new Column(x, z);
                assertEquals(TestRegion.expectedLight(light), center.blockLight(y));
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        Column c = new Column(x + dx, z + dz);
                        assertNotEquals(Cell.LAVA, c.cell(y - 1));
                        assertNotEquals(Cell.AIR, c.cell(y - 1));
                        assertEquals(Cell.AIR, c.cell(y));
                        assertEquals(Cell.AIR, c.cell(y + 1));
                        if (cave) {
                            assertEquals(y >> 4, c.ceiling >> 4);
                            assertTrue(c.ceiling >= TestRegion.CUT && TestRegion.CUT > y + 1);
                            assertEquals(Cell.STONE, c.cell(c.ceiling));
                            assertEquals(0, c.blockLight(c.ceiling));
                        } else {
                            assertEquals(y - 1, c.surface);
                        }
                    }
                }
                Column source = new Column(x + 3, z);
                if (light == 0) {
                    assertEquals(0, source.blockLight(y));
                } else if (light == 1) {
                    assertEquals(Cell.TORCH, source.cell(y));
                    assertEquals(14, source.blockLight(y));
                } else {
                    assertEquals(Cell.LAVA, source.cell(y - 1));
                    assertEquals(15, source.blockLight(y - 1));
                    assertEquals(14, source.blockLight(y));
                }
            }
        }
    }

    @Test
    void recessedLavaAndTorchesLightAcrossTheChunkBoundary() {
        for (boolean cave : new boolean[] { false, true }) {
            for (int light = 1; light <= 2; light++) {
                int x = TestRegion.x(light), z = TestRegion.z(light), y = TestRegion.feet(cave, light);
                int sourceEdge = x + (light == 1 ? 3 : 4);
                assertNotEquals(x >> 4, (sourceEdge + 14) >> 4);
                for (int offset = 14; offset >= 0; offset--) {
                    Column column = new Column(sourceEdge + offset, z);
                    assertEquals(14 - offset, column.blockLight(y));
                    assertEquals(Math.max(0, 13 - offset), column.blockLight(y + 1));
                    assertEquals(0, column.blockLight(y - 2));
                    if (light == 2 && offset == 1) {
                        assertNotEquals(Cell.LAVA, column.cell(y - 1));
                        assertNotEquals(Cell.AIR, column.cell(y - 1));
                    }
                }
            }
        }
    }

    @Test
    void regionHasContrastingReliefBiomesAndPlantedLayers() {
        assertEquals(512, TestRegion.SIZE);
        assertEquals(0, TestRegion.ORIGIN % TestRegion.SIZE);
        EnumSet<TestRegion.Biome> biomes = EnumSet.noneOf(TestRegion.Biome.class);
        EnumSet<Cell> plants = EnumSet.noneOf(Cell.class);
        int min = 255, max = 0, torches = 0, lava = 0;
        for (int x = TestRegion.ORIGIN; x < TestRegion.ORIGIN + TestRegion.SIZE; x++) {
            for (int z = TestRegion.ORIGIN; z < TestRegion.ORIGIN + TestRegion.SIZE; z++) {
                Column c = new Column(x, z);
                biomes.add(c.biome);
                min = Math.min(min, c.surface);
                max = Math.max(max, c.surface);
                plants.add(c.cell(c.surface + 1));
                plants.add(c.cell(TestRegion.feet(true, 0)));
                if (c.cell(c.surface + 1) == Cell.TORCH) torches++;
                if (c.cell(c.surface) == Cell.LAVA) lava++;
            }
        }
        assertTrue(max - min >= 30 && min > TestRegion.CUT + 5);
        assertEquals(EnumSet.allOf(TestRegion.Biome.class), biomes);
        assertTrue(plants.containsAll(EnumSet.of(Cell.FLOWER, Cell.TALL_GRASS, Cell.MUSHROOM)));
        assertEquals(3, torches);
        assertEquals(3 * 9, lava);
    }

    @Test
    void plansUseTheSameGeometryInEitherGenerationOrder(@TempDir Path dir) throws IOException {
        TestRegion.writeLayout(dir.toFile());
        List<String> rows = Files.readAllLines(dir.resolve("region.tsv"), StandardCharsets.UTF_8);
        assertEquals(19, rows.size());
        BufferedImage map = ImageIO.read(
            dir.resolve("region-layout.png")
                .toFile());
        assertEquals(1024, map.getWidth());
        assertEquals(512, map.getHeight());
        for (int i = rows.size() - 1; i >= 1; i--) {
            String[] row = rows.get(i)
                .split("\t");
            int x = Integer.parseInt(row[3]), y = Integer.parseInt(row[4]), z = Integer.parseInt(row[5]);
            Column point = new Column(x, z);
            assertEquals(row[6], point.biome.name());
            assertEquals(Integer.parseInt(row[7]), point.blockLight(y));
            int u = x - TestRegion.ORIGIN + (row[0].equals("cave") ? TestRegion.SIZE : 0);
            int v = z - TestRegion.ORIGIN;
            if (row[2].equals("0")) assertEquals(0xFFFFFF, map.getRGB(u, v) & 0xFFFFFF);
            if (row[1].equals("dark")) continue;
            int source = Integer.parseInt(row[9]);
            int height = Integer.parseInt(row[10]);
            boolean torch = row[1].equals("torch");
            assertEquals(torch ? Cell.TORCH : Cell.LAVA, new Column(source, z).cell(height));
            assertEquals(torch ? 0xFFEF40 : 0xFF4900, map.getRGB(u + 3, v) & 0xFFFFFF);
        }
    }
}
