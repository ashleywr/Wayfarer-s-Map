package WayFarMap.share;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;

/** The zlib payload shared by both directions of the team map channel. */
final class ChunkCodec {

    static final int MAX_PACKED = 64 * 1024;
    static final int MAX_RECORDS = 32;
    static final int EXTENDED_RECORDS = 20;
    static final int EXTENDED_BYTES = 2 + EXTENDED_RECORDS * (19 + 11 * ChunkRecord.AREA);
    static final int MAX_BYTES = 2 + MAX_RECORDS * (18 + 6 * ChunkRecord.AREA);

    private ChunkCodec() {}

    static byte[] encode(List<ChunkRecord> records) {
        return encode(records, false);
    }

    static byte[] encode(List<ChunkRecord> records, boolean extended) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Deflater compressor = new Deflater(Deflater.BEST_SPEED);
        try (DataOutputStream out = new DataOutputStream(
            new BufferedOutputStream(new DeflaterOutputStream(bytes, compressor, 8192)))) {
            out.writeShort(records.size());
            for (ChunkRecord record : records) {
                record.write(out, extended);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } finally {
            compressor.end();
        }
        return bytes.toByteArray();
    }

    /** No partial delivery. One extra byte distinguishes an exact fit from an oversized payload. */
    static List<ChunkRecord> decode(byte[] packed, int maxBytes) {
        return decode(packed, maxBytes, false);
    }

    static List<ChunkRecord> decode(byte[] packed, int maxBytes, boolean extended) {
        if (packed == null || packed.length == 0 || packed.length > MAX_PACKED || maxBytes < 2) return null;
        int limit = Math.min(maxBytes, extended ? EXTENDED_BYTES : MAX_BYTES);
        byte[] raw = new byte[limit + 1];
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(packed);
            int size = 0;
            while (!inflater.finished()) {
                int n = inflater.inflate(raw, size, raw.length - size);
                if (n == 0 && !inflater.finished()) return null;
                size += n;
                if (size > limit) return null;
            }
            if (inflater.getRemaining() != 0) return null;
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw, 0, size));
            int count = in.readUnsignedShort();
            if (count < 1 || count > (extended ? EXTENDED_RECORDS : MAX_RECORDS)) return null;
            List<ChunkRecord> records = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                records.add(ChunkRecord.read(in, extended));
            }
            return in.available() == 0 ? records : null;
        } catch (IOException | DataFormatException e) {
            return null;
        } finally {
            inflater.end();
        }
    }
}
