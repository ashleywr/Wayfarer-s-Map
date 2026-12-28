package WayFarMap.client.map.export;

import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.zip.CRC32;
import java.util.zip.InflaterInputStream;

import javax.imageio.ImageIO;

/** A bounded sample of a map PNG, taken while the picture is written or while reading an older export. */
final class PngPreview {

    private final int step;
    private final BufferedImage image;
    private int row;

    PngPreview(int width, int height, int maxSide) {
        step = 1 + (Math.max(width, height) - 1) / maxSide;
        image = new BufferedImage(1 + (width - 1) / step, 1 + (height - 1) / step, BufferedImage.TYPE_INT_ARGB);
    }

    void sample(int[] pixels, int offset) {
        int y = row++;
        if (y % step != 0) return;
        for (int x = 0; x < image.getWidth(); x++) image.setRGB(x, y / step, pixels[offset + x * step]);
    }

    void write(File target) throws IOException {
        if (!ImageIO.write(image, "png", target)) throw new IOException("No PNG writer");
    }

    static File file(File picture) {
        String name = picture.getName();
        return new File(
            new File(picture.getParentFile(), ".previews"),
            name.substring(0, name.length() - 4) + ".preview.png");
    }

    /** The format written by PngStream uses only non-interlaced RGBA rows and the Up filter. */
    static BufferedImage read(File file, int maxSide) throws IOException {
        try (
            DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file.toPath())))) {
            if (input.readLong() != 0x89504E470D0A1A0AL || input.readInt() != 13 || input.readInt() != 0x49484452) {
                throw new IOException("Invalid PNG header");
            }
            int width = input.readInt(), height = input.readInt();
            if (width <= 0 || width > 1 << 24 || height <= 0 || input.readInt() != 0x08060000 || input.read() != 0) {
                throw new IOException("Unsupported map PNG");
            }
            input.readInt();
            PngPreview preview = new PngPreview(width, height, maxSide);
            byte[] previous = new byte[width * 4];
            byte[] delta = new byte[8192];
            try (DataInputStream rows = new DataInputStream(new InflaterInputStream(new ImageData(input)))) {
                for (int y = 0; y < height; y++) {
                    if (Thread.currentThread()
                        .isInterrupted()) throw new IOException("Preview cancelled");
                    int filter = rows.readUnsignedByte();
                    if (filter != 0 && filter != 2) throw new IOException("Unexpected map PNG filter");
                    for (int i = 0; i < previous.length; i += delta.length) {
                        int n = Math.min(delta.length, previous.length - i);
                        rows.readFully(delta, 0, n);
                        for (int j = 0; j < n; j++) {
                            previous[i + j] = (byte) (delta[j] + (filter == 0 ? 0 : previous[i + j]));
                        }
                    }
                    if (y % preview.step != 0) continue;
                    for (int x = 0; x < preview.image.getWidth(); x++) {
                        int i = x * preview.step * 4;
                        int color = previous[i + 3] << 24 | (previous[i] & 255) << 16
                            | (previous[i + 1] & 255) << 8
                            | previous[i + 2] & 255;
                        preview.image.setRGB(x, y / preview.step, color);
                    }
                }
                if (rows.read() != -1) throw new IOException("Excess PNG rows");
            }
            return preview.image;
        }
    }

    /** Present the consecutive IDAT chunks as one zlib stream. */
    private static final class ImageData extends InputStream {

        private final DataInputStream input;
        private final CRC32 crc = new CRC32();
        private int remaining;
        private boolean ended;

        ImageData(DataInputStream input) {
            this.input = input;
        }

        @Override
        public int read(byte[] bytes, int off, int len) throws IOException {
            if (len == 0) return 0;
            if (ended) return -1;
            while (remaining == 0) {
                remaining = input.readInt();
                int type = input.readInt();
                if (type == 0x49454E44 && remaining == 0) {
                    ended = true;
                    return -1;
                }
                if (remaining < 0 || type != 0x49444154) throw new IOException("Invalid image data");
                crc.reset();
                crc.update(new byte[] { 'I', 'D', 'A', 'T' });
                if (remaining == 0) verify();
            }
            int count = Math.min(len, remaining);
            input.readFully(bytes, off, count);
            crc.update(bytes, off, count);
            remaining -= count;
            if (remaining == 0) verify();
            return count;
        }

        private void verify() throws IOException {
            if ((int) crc.getValue() != input.readInt()) throw new IOException("Invalid image data checksum");
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
        }
    }
}
