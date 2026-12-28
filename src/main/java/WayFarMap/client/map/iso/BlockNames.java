package WayFarMap.client.map.iso;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.BitSet;
import java.util.zip.CRC32;

import net.minecraft.block.Block;

import WayFarMap.io.SafeFile;

/** One name table per region. Never silently substitute an unrelated block if its mod is missing. */
final class BlockNames {

    private static final int MAX_BYTES = 4 << 20;
    int bytes;
    int[] translation;

    static void write(DataOutputStream out, BitSet ids) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (DataOutputStream names = new DataOutputStream(data)) {
            for (int id = ids.nextSetBit(1); id >= 0; id = ids.nextSetBit(id + 1)) {
                Block block = Block.getBlockById(id);
                String name = block == null ? null : Block.blockRegistry.getNameForObject(block);
                if (name == null || name.isEmpty()) throw new IOException("Unknown block ID " + id);
                names.writeShort(id);
                names.writeUTF(name);
                if (data.size() > MAX_BYTES) throw new IOException("Block name table too large");
            }
        }
        byte[] raw = data.toByteArray();
        CRC32 sum = new CRC32();
        sum.update(raw);
        out.writeInt(raw.length);
        out.writeInt((int) sum.getValue());
        out.write(raw);
    }

    static BlockNames read(DataInputStream in, BitSet ids) throws IOException {
        BlockNames table = new BlockNames();
        int length = in.readInt();
        if (length < 0 || length > MAX_BYTES) throw new SafeFile.Damaged("Invalid block name table size");
        int expected = in.readInt();
        byte[] raw = new byte[length];
        in.readFully(raw);
        CRC32 sum = new CRC32();
        sum.update(raw);
        if ((int) sum.getValue() != expected) throw new SafeFile.Damaged("Invalid block name checksum");
        table.bytes = length + 8;
        try (DataInputStream names = new DataInputStream(new ByteArrayInputStream(raw))) {
            int previous = 0;
            while (names.available() > 0) {
                int old = names.readUnsignedShort();
                if (old <= previous) throw new SafeFile.Damaged("Invalid block ID order");
                previous = old;
                String name = names.readUTF();
                Block block = (Block) Block.blockRegistry.getObject(name);
                int id = block == null ? 0 : Block.getIdFromBlock(block);
                if (id <= 0 || id > 65535) throw new IOException("Unavailable block " + name);
                ids.set(id);
                if (old == id) continue;
                if (table.translation == null) {
                    table.translation = new int[65536];
                    for (int i = 0; i < table.translation.length; i++) table.translation[i] = i;
                }
                table.translation[old] = id;
            }
        }
        return table;
    }
}
