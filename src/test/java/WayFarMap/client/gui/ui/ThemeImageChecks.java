package WayFarMap.client.gui.ui;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

public final class ThemeImageChecks {

    private ThemeImageChecks() {}

    public static void run() throws IOException {
        for (int width = 4096; width <= 4097; width++) {
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(width, 1, BufferedImage.TYPE_INT_ARGB), "png", png);
            try {
                BufferedImage atlas = ThemeImage.read(new ByteArrayInputStream(png.toByteArray()));
                if (width > 4096 || atlas.getWidth() != width) throw new AssertionError();
            } catch (IOException failure) {
                if (width <= 4096) throw failure;
            }
        }
    }
}
