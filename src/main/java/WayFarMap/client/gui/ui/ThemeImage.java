package WayFarMap.client.gui.ui;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Inspect an atlas before the decoder allocates the backing raster. */
final class ThemeImage {

    private static final int MAX_SIDE = 4096;

    private ThemeImage() {}

    static BufferedImage read(InputStream source) throws IOException {
        try (ImageInputStream in = new MemoryCacheImageInputStream(source)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new IOException("Unknown theme image format");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int width = reader.getWidth(0), height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > MAX_SIDE || height > MAX_SIDE) {
                    throw new IOException("Unsupported theme atlas size " + width + " x " + height);
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }
}
