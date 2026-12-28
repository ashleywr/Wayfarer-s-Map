package WayFarMap.share;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** Server-thread read-only Anvil location tables. Never open a world file through the game's writer cache. */
final class RegionHeaders {

    private final Map<File, Header> cache = new LinkedHashMap<File, Header>(256, 0.75f, true) {

        @Override
        protected boolean removeEldestEntry(Map.Entry<File, Header> eldest) {
            return size() > 256;
        }
    };

    static final class Header {

        final long size;
        final FileTime modified;
        final long[] bits = new long[16];

        Header(BasicFileAttributes attributes) {
            size = attributes.size();
            modified = attributes.lastModifiedTime();
        }

        boolean contains(int x, int z) {
            int index = (z & 31) * 32 + (x & 31);
            return (bits[index >> 6] & 1L << (index & 63)) != 0;
        }
    }

    Header read(File folder, int rx, int rz) {
        File file = new File(new File(folder, "region"), "r." + rx + "." + rz + ".mca");
        try {
            BasicFileAttributes attrs = Files.readAttributes(file.toPath(), BasicFileAttributes.class);
            Header cached = cache.get(file);
            if (cached != null && cached.size == attrs.size() && cached.modified.equals(attrs.lastModifiedTime())) {
                return cached;
            }
            if (attrs.size() < 4096) return null;
            Header header = new Header(attrs);
            try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(Files.newInputStream(file.toPath()), 4096))) {
                for (int i = 0; i < 1024; i++) {
                    if (in.readInt() != 0) header.bits[i >> 6] |= 1L << (i & 63);
                }
            }
            cache.put(file, header);
            return header;
        } catch (NoSuchFileException missing) {
            cache.remove(file);
        } catch (IOException | SecurityException failure) {
            cache.remove(file);
        }
        return null;
    }

    void clear() {
        cache.clear();
    }
}
