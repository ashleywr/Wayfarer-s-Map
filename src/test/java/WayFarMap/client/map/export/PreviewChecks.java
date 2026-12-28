package WayFarMap.client.map.export;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import javax.imageio.ImageIO;

public final class PreviewChecks {

    private PreviewChecks() {}

    public static void checkGenerated(File picture) throws Exception {
        if (ImageIO.read(PngPreview.file(picture))
            .getRGB(1, 2) != 0xffabcdef) throw new AssertionError();
    }

    public static void run(Path root) throws Exception {
        File legacy = root.resolve("old.png")
            .toFile();
        int width = 2077, height = 149;
        Random random = new Random(7);
        int[] pixels = new int[width * height];
        try (PngStream out = new PngStream(Files.newOutputStream(legacy.toPath()), width, height)) {
            for (int i = 0; i < pixels.length; i++) pixels[i] = random.nextInt();
            for (int y = 0; y < height; y++) out.row(pixels, y * width);
        }
        BufferedImage reduced = PngPreview.read(legacy, 512);
        if (reduced.getWidth() != 416 || reduced.getHeight() != 30) throw new AssertionError();
        for (int y = 0; y < reduced.getHeight(); y++) {
            for (int x = 0; x < reduced.getWidth(); x++) {
                if (reduced.getRGB(x, y) != pixels[(y * width + x) * 5]) throw new AssertionError();
            }
        }
    }
}
