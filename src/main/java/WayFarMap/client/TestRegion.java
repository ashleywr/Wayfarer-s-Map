package WayFarMap.client;

import java.awt.image.BufferedImage;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import javax.imageio.ImageIO;

/**
 * The map test's single 32 by 32 chunk region. All coordinates, including the input to Column, are world coordinates.
 */
final class TestRegion {

    static final int ORIGIN = -4096, SIZE = 512;
    private static final int CENTER = ORIGIN + SIZE / 2 + 8, SPACING = 64;
    private static final int SURFACE = 64, FLOOR = 34;
    /** Cut below the rock ceiling, high enough to leave the torch visible. */
    static final int CUT = 42;

    private TestRegion() {}

    static int x(int light) {
        return CENTER + (light - 1) * SPACING;
    }

    static int z(int light) {
        return CENTER;
    }

    static int feet(boolean cave, int light) {
        return (cave ? FLOOR : SURFACE) + 1;
    }

    static int expectedLight(int light) {
        return light == 0 ? 0 : light == 1 ? 11 : 12;
    }

    enum Cell {
        AIR,
        BEDROCK,
        STONE,
        ORE,
        DIRT,
        GRASS,
        TALL_GRASS,
        FLOWER,
        MUSHROOM,
        TORCH,
        LAVA
    }

    enum Biome {
        PLAINS,
        FOREST,
        TAIGA,
        HILLS
    }

    private static final Biome[] BIOMES = Biome.values();

    /** Distance along one axis from the nearest of the three pads. */
    private static int offset(int coordinate) {
        int relative = coordinate - CENTER;
        return relative - Math.max(-1, Math.min(1, Math.floorDiv(relative + SPACING / 2, SPACING))) * SPACING;
    }

    /**
     * Three rows of matching chambers below matching clearings. The middle row holds the camera positions, the
     * other two stay in view when zooming out. The landscape, vegetation and ore depend only on x and z.
     */
    static final class Column {

        final int surface, ceiling;
        final Biome biome;
        private final Cell plant, fungus, floor;
        private final boolean lava;
        private final int lightAtFeet;

        Column(int x, int z) {
            int dx = offset(x), dz = offset(z);
            int radiusSq = dx * dx + dz * dz;
            int u = x - ORIGIN, v = z - ORIGIN;
            double east = StrictMath.sin(u * 0.051), south = StrictMath.cos(v * 0.071);
            double ridge = StrictMath.sin((u + 2 * v) * 0.037);
            // The light of a torch or lava never reaches the sloping parts or the walls of its chamber.
            double blend = Math.min(1, Math.max(0, (StrictMath.sqrt(radiusSq) - 18) / 14));
            surface = SURFACE + (int) StrictMath.round(blend * (8 + 9 * east + 8 * south + 4 * ridge));
            int zone = Math.floorDiv(u + (int) (10 * south), 48) + 2 * Math.floorDiv(v + (int) (9 * east), 48);
            biome = BIOMES[zone & 3];

            boolean inside = u >= 5 && u < SIZE - 5 && v >= 5 && v < SIZE - 5;
            boolean tunnel = Math.abs(dx + 5 * south) < 4 || Math.abs(dz + 6 * east) < 5
                || Math.abs(east + south + ridge) < 0.22;
            ceiling = inside && (radiusSq <= 21 * 21 || tunnel) ? CUT + 2 + (int) (2 * ridge) : 0;

            int pad = 1 + (x - dx - CENTER) / SPACING;
            int spread = pad == 2 ? 1 : 0;
            int distance = Math.max(0, Math.abs(dx - 3) - spread) + Math.max(0, Math.abs(dz) - spread);
            lava = pad == 2 && distance == 0;
            lightAtFeet = pad == 0 ? 0 : Math.max(0, 14 - distance);

            int pattern = u * 73856093 ^ v * 19349663;
            pattern ^= pattern >>> 13;
            boolean clear = radiusSq <= 2 || lava;
            boolean torch = pad == 1 && distance == 0;
            plant = clear ? Cell.AIR
                : torch ? Cell.TORCH
                    : (pattern & 15) == 0 ? Cell.FLOWER : (pattern & 3) == 1 ? Cell.TALL_GRASS : Cell.AIR;
            fungus = clear ? Cell.AIR : torch ? Cell.TORCH : (pattern & 31) == 3 ? Cell.MUSHROOM : Cell.AIR;
            floor = (pattern & 15) == 7 ? Cell.ORE : Cell.STONE;
        }

        Cell cell(int y) {
            if (y == 0) return Cell.BEDROCK;
            if (y > surface) return y == surface + 1 ? plant : Cell.AIR;
            if (y == surface) return lava ? Cell.LAVA : Cell.GRASS;
            if (y >= surface - 3) return Cell.DIRT;
            if (ceiling != 0 && y >= FLOOR && y < ceiling) {
                if (y == FLOOR) return lava ? Cell.LAVA : floor;
                return y == FLOOR + 1 ? fungus : Cell.AIR;
            }
            return Cell.STONE;
        }

        /**
         * Actual block light to store before any neighbouring chunks are loaded. A standing torch emits 14, a
         * recessed pool emits 15 at floor level and 14 one block above. In either case only open space lies between
         * the source and every lit air block, so ordinary one-level-per-block attenuation is exact across borders.
         */
        int blockLight(int y) {
            if (lightAtFeet == 0) return 0;
            int ground = y >= surface ? surface : FLOOR;
            if (y == ground && lava) return 15;
            if (y <= ground || (ground == FLOOR && y >= ceiling)) return 0;
            return Math.max(0, lightAtFeet - (y - ground - 1));
        }
    }

    /** Coordinates of all observation points and sources, plus one pixel per block for the surface and cave plans. */
    static void writeLayout(File dir) throws IOException {
        Files.createDirectories(dir.toPath());
        try (BufferedWriter rows = Files
            .newBufferedWriter(new File(dir, "region.tsv").toPath(), StandardCharsets.UTF_8)) {
            rows.write(
                "layer\tlight\trow\tx\tfeetY\tz\tbiome\tblockLight\tskyLight\tsourceX\tsourceY\tsourceZ\tcutY\n");
            for (boolean cave : new boolean[] { false, true }) {
                for (int row = -1; row <= 1; row++) {
                    for (int light = 0; light < 3; light++) {
                        int x = x(light), z = z(light) + row * SPACING, y = feet(cave, light);
                        Column point = new Column(x, z);
                        String source = light == 0 ? "-\t-\t-" : (x + 3) + "\t" + (light == 1 ? y : y - 1) + "\t" + z;
                        String kind = light == 0 ? "dark" : light == 1 ? "torch" : "lava";
                        rows.write(
                            (cave ? "cave" : "surface") + "\t"
                                + kind
                                + "\t"
                                + row
                                + "\t"
                                + x
                                + "\t"
                                + y
                                + "\t"
                                + z
                                + "\t"
                                + point.biome
                                + "\t"
                                + point.blockLight(y)
                                + "\t"
                                + (cave ? 0 : 15)
                                + "\t"
                                + source
                                + "\t"
                                + (cave ? CUT : "-")
                                + "\n");
                    }
                }
            }
        }
        BufferedImage image = new BufferedImage(2 * SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        for (int v = 0; v < SIZE; v++) {
            for (int u = 0; u < SIZE; u++) {
                Column c = new Column(ORIGIN + u, ORIGIN + v);
                int surface = 0x224010 + (c.surface - 50) * 0x020302;
                int cave = c.ceiling == 0 ? 0x181A22 : 0x62697A;
                int marker = c.lava ? 0xFF4900 : c.plant == Cell.TORCH ? 0xFFEF40 : 0;
                if (Math.abs(ORIGIN + v - CENTER) <= 1 && Math.abs(offset(ORIGIN + u)) <= 1) marker = 0xFFFFFF;
                image.setRGB(u, v, marker == 0 ? surface : marker);
                image.setRGB(SIZE + u, v, marker == 0 ? cave : marker);
            }
        }
        if (!ImageIO.write(image, "png", new File(dir, "region-layout.png")))
            throw new IOException("Missing PNG writer");
    }
}
