package WayFarMap.client;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.CRC32;

import javax.imageio.ImageIO;

import WayFarMap.io.SafeFile;

/** Verify the PNG writer and record visual diagnostics on its worker thread, outside the measured frames. */
final class TestImages {

    private final Map<String, String> rows = new ConcurrentHashMap<>();
    private final Map<String, String> problems = new ConcurrentHashMap<>();

    void write(int[] pixels, int width, int height, File file) {
        String name = file.getName();
        try {
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            int[] rgb = ((DataBufferInt) image.getRaster()
                .getDataBuffer()).getData();
            CRC32 fingerprint = new CRC32();
            int low = 255, high = 0;
            long total = 0;
            for (int y = 0; y < height; y++) {
                int row = (height - 1 - y) * width;
                for (int x = 0; x < width; x++) {
                    int color = pixels[row + x];
                    rgb[y * width + x] = color;
                    int r = color >> 16 & 255, g = color >> 8 & 255, b = color & 255;
                    // Sample the frame at a fixed stride so PNG compression remains the dominant work.
                    if ((x & 3) == 0 && (y & 3) == 0) {
                        fingerprint.update(r);
                        fingerprint.update(g);
                        fingerprint.update(b);
                    }
                    int value = (54 * r + 183 * g + 19 * b) >> 8;
                    total += value;
                    low = Math.min(low, value);
                    high = Math.max(high, value);
                }
            }
            SafeFile.replace(
                file,
                out -> { if (!ImageIO.write(image, "png", out)) throw new IOException("Missing PNG encoder"); });
            rows.put(
                name,
                width + "\t"
                    + height
                    + "\t"
                    + file.length()
                    + "\t"
                    + low
                    + "\t"
                    + total / rgb.length
                    + "\t"
                    + high
                    + "\t"
                    + Long.toHexString(fingerprint.getValue()));
            if (low == high) problems.put(name, "uniform brightness");
        } catch (Exception e) {
            problems.put(name, "write failed " + e);
        }
    }

    int report(File dir, TestMetrics metrics) throws IOException {
        try (PrintWriter output = new PrintWriter(new File(dir, "images.tsv"), "UTF-8")) {
            output.println("image\twidth\theight\tbytes\tluma_min\tluma_mean\tluma_max\tsampled_rgb_crc32");
            for (Map.Entry<String, String> row : new TreeMap<>(rows).entrySet()) {
                File png = new File(new File(dir, "screenshots"), row.getKey());
                if (png.length() == 0) problems.put(row.getKey(), "missing image");
                output.println("screenshots/" + row.getKey() + "\t" + row.getValue());
            }
            if (output.checkError()) throw new IOException("Cannot write images.tsv");
        }
        for (Map.Entry<String, String> issue : problems.entrySet()) {
            String name = issue.getKey();
            String id = name.substring(name.startsWith("map-") ? 4 : 0, name.length() - 4);
            metrics.issue(id, name + " " + issue.getValue());
        }
        return problems.size();
    }
}
