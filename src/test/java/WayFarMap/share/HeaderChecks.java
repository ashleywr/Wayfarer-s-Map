package WayFarMap.share;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

public final class HeaderChecks {

    private HeaderChecks() {}

    public static void run(Path root) throws Exception {
        RegionHeaders cache = new RegionHeaders();
        Path file = root.resolve("region/r.-1.0.mca");
        if (cache.read(root.toFile(), -1, 0) != null || Files.exists(file)) throw new AssertionError();
        Files.createDirectories(file.getParent());
        Files.write(
            file,
            ByteBuffer.allocate(4096)
                .putInt(31 * 4, 513)
                .array());
        RegionHeaders.Header header = cache.read(root.toFile(), -1, 0);
        if (!header.contains(-1, 0) || header.contains(0, 0)) throw new AssertionError();
        Files.write(file, new byte[8192]);
        if (cache.read(root.toFile(), -1, 0)
            .contains(-1, 0)) throw new AssertionError();
        Files.write(file, new byte[200]);
        if (cache.read(root.toFile(), -1, 0) != null) throw new AssertionError();
    }
}
