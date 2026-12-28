package WayFarMap.share;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.zip.DeflaterOutputStream;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

public final class ChunkCodecChecks {

    private ChunkCodecChecks() {}

    public static void run() throws IOException {
        ChunkRecord previous = new ChunkRecord();
        previous.colors[0] = previous.colors[1] = 0xff123456;
        previous.biomes = new byte[ChunkRecord.AREA];
        previous.extra[0] = 74;
        previous.biomes[0] = 11;
        ChunkRecord incoming = new ChunkRecord();
        incoming.colors[1] = 0xffabcdef;
        incoming.extra[1] = 91;
        incoming.fillGaps(previous);
        check(incoming.colors[0] == previous.colors[0] && incoming.extra[0] == 74 && incoming.biomes[0] == 11);
        check(incoming.colors[1] == 0xffabcdef && incoming.extra[1] == 91 && previous.colors[1] == 0xff123456);

        ChunkRecord chunk = new ChunkRecord();
        chunk.biomes = new byte[ChunkRecord.AREA];
        Random random = new Random(41);
        random.nextBytes(chunk.biomes);
        random.nextBytes(chunk.extra);
        for (int i = 0; i < chunk.colors.length; i++) chunk.colors[i] = random.nextInt();
        byte[] packed = ChunkCodec.encode(Collections.nCopies(32, chunk));
        List<ChunkRecord> decoded = ChunkCodec.decode(packed, ChunkCodec.MAX_BYTES);
        check(
            decoded != null && decoded.size() == 32
                && decoded.get(31)
                    .contentHash() == chunk.contentHash());
        reject(Arrays.copyOf(packed, packed.length + 1));
        reject(Arrays.copyOf(packed, packed.length - 1));
        reject(new byte[ChunkCodec.MAX_PACKED + 1]);
        check(ChunkCodec.decode(packed, ChunkCodec.MAX_BYTES - 1) == null);
        chunk.light = new byte[ChunkRecord.AREA];
        chunk.bare = new int[ChunkRecord.AREA];
        random.nextBytes(chunk.light);
        for (int i = 0; i < chunk.bare.length; i++) chunk.bare[i] = random.nextInt();
        byte[] modern = ChunkCodec.encode(Collections.nCopies(ChunkCodec.EXTENDED_RECORDS, chunk), true);
        decoded = ChunkCodec.decode(modern, ChunkCodec.EXTENDED_BYTES, true);
        check(
            decoded != null && decoded.get(0)
                .contentHash() == chunk.contentHash());
        check(ChunkCodec.decode(modern, ChunkCodec.EXTENDED_BYTES - 1, true) == null);
        check(ChunkCodec.decode(modern, ChunkCodec.MAX_BYTES) == null);
        check(Arrays.equals(packed, ChunkCodec.encode(Collections.nCopies(32, chunk))));
        chunk.time = 15000;
        chunk.translate(ChunkRecord.clockOffset(1000, 15500), 1000);
        check(chunk.time == 500);
        chunk.time = Long.MAX_VALUE;
        chunk.translate(100, 1000);
        check(chunk.time == 1000);
        packets(chunk);
        chunk.biomes = null;
        reject(ChunkCodec.encode(Collections.nCopies(33, chunk)));
        chunk.layer = -2;
        reject(ChunkCodec.encode(Collections.singletonList(chunk)));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DeflaterOutputStream out = new DeflaterOutputStream(bytes)) {
            out.write(new byte[ChunkCodec.MAX_BYTES + 1]);
        }
        reject(bytes.toByteArray());
        RequestLimits limits = new RequestLimits();
        check(limits.take(RequestLimits.Kind.HELLO, 0));
        check(!limits.take(RequestLimits.Kind.HELLO, 4999999999L));
        check(limits.take(RequestLimits.Kind.HELLO, 5000000000L));
        check(limits.take(RequestLimits.Kind.POLLUTION, 1));
        check(!limits.take(RequestLimits.Kind.POLLUTION, 2));
        check(limits.allowUpload(1024 * 1024));
        check(!limits.allowUpload(1));
        check(!limits.badUpload() && !limits.badUpload() && limits.badUpload());
        check(!limits.take(RequestLimits.Kind.UPLOAD, 0));
        UUID player = UUID.randomUUID();
        check(RequestLimits.backfill(player, 1, 0) && !RequestLimits.backfill(player, 1, 1));
        check(RequestLimits.backfill(player, 1, 86400000L));
        check(!RequestLimits.backfill(player, 4, 86400000L, 4));
        check(RequestLimits.backfill(player, 4, 86400000L, 3));
        check(RequestLimits.withinBorder(-1875000, 1874999));
        check(!RequestLimits.withinBorder(Integer.MIN_VALUE, 0) && !RequestLimits.withinBorder(0, 1875000));
    }

    private static void packets(ChunkRecord chunk) {
        UUID id = UUID.randomUUID();
        ShareNetwork.Hello hello = new ShareNetwork.Hello("team", "group");
        hello.worldId = id;
        hello.clock = 123456;
        hello.dailyLimit = 12;
        ShareNetwork.Hello modern = roundTrip(hello, new ShareNetwork.Hello());
        check(id.equals(modern.worldId) && modern.clock == 123456 && modern.dailyLimit == 12);
        hello.protocol = 5;
        ShareNetwork.Hello legacy = roundTrip(hello, new ShareNetwork.Hello());
        check(legacy.worldId == null && "group".equals(legacy.mapGroup) && "team".equals(legacy.team));
        check(id.equals(roundTrip(MapTransfer.ready(id), new MapTransfer()).mapId));
        ShareNetwork.Chunks upload = new ShareNetwork.Chunks(-1, Collections.singletonList(chunk), true);
        ShareNetwork.Chunks old = roundTrip(upload, new ShareNetwork.Chunks());
        check(old.unpack() && !old.extended && old.records.get(0).bare == null);
        ShareNetwork.Chunks batch = new ShareNetwork.Chunks(-1, Collections.singletonList(chunk)).transfer(8, 2, 88);
        ShareNetwork.Chunks packet = roundTrip(batch, new ShareNetwork.Chunks());
        check(packet.unpack() && packet.extended && packet.serial == 8 && packet.sequence == 2 && packet.stamp == 88);
        check(
            packet.records.get(0)
                .contentHash() == chunk.contentHash());
        ShareNetwork.Waypoints join = new ShareNetwork.Waypoints();
        join.full = true;
        for (int i = 0; i < 2101; i++) join.ids.add(new UUID(0, i));
        int offset = 0;
        for (ShareNetwork.Waypoints group : join.split(true)) {
            ShareNetwork.Waypoints part = roundTrip(group, new ShareNetwork.Waypoints());
            check(part.full && part.part == offset / 500 && part.ids.size() <= 500);
            for (UUID key : part.ids) check(key.equals(join.ids.get(offset++)));
            check(part.last == (offset == join.ids.size()));
        }
        check(offset == join.ids.size());
    }

    private static <T extends IMessage> T roundTrip(T in, T out) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            in.toBytes(buffer);
            out.fromBytes(buffer);
            check(buffer.readableBytes() == 0);
            return out;
        } finally {
            buffer.release();
        }
    }

    private static void reject(byte[] data) {
        check(ChunkCodec.decode(data, ChunkCodec.MAX_BYTES) == null);
    }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError();
    }
}
