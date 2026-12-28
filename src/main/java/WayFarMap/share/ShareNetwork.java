package WayFarMap.share;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

import net.minecraft.entity.player.EntityPlayerMP;

import WayFarMap.Log;
import WayFarMap.WayFarMap;
import WayFarMap.share.RequestLimits.Kind;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufInputStream;
import io.netty.buffer.ByteBufOutputStream;

/**
 * The team map channel. The client says hello when it joins; a server with this mod and ServerUtilities answers,
 * and from then on the client uploads the chunks it maps and gets its teammates' ones, and the same for the waypoints
 * shared with the team. Servers without the mod never answer, so nothing else is ever sent there.
 */
public final class ShareNetwork {

    /** Persistent world IDs, durable map receipts and multipart waypoint lists. */
    public static final int MAP_SYNC_PROTOCOL = 6;
    public static final int PROTOCOL = MAP_SYNC_PROTOCOL;
    public static final int WAYPOINTS_PROTOCOL = 3;
    /** 4: AE2 wireless access points ({@link Wireless}), sent only to clients that say at least that. */
    public static final int WIRELESS_PROTOCOL = 4;
    /**
     * 5: wireless chargers, drone centres, Monster Repellators, MagLev Pylons and Thaumostatic Spires the client has
     * seen ({@link MachineAsk}, {@link MachineList}), only with clients that say at least that. A layer added later
     * needs no new number: an older client ignores a list of a layer it doesn't know, an older server an ask of one.
     */
    public static final int MACHINES_PROTOCOL = 5;
    /** Records per message from the server: at most ~50 KB even uncompressed. */
    public static final int MAX_RECORDS = ChunkCodec.MAX_RECORDS;
    /**
     * Records per upload: client packets are limited to 32 KB, and 16 records stay under it even if they don't
     * compress at all.
     */
    public static final int MAX_UPLOAD_RECORDS = 16;

    private static SimpleNetworkWrapper channel;

    private ShareNetwork() {}

    public static void register() {
        channel = NetworkRegistry.INSTANCE.newSimpleChannel(WayFarMap.MODID);
        server(0, Hello.class, m -> Kind.HELLO, (player, message) -> {
            TeamMapServer.receive(player, message);
            WirelessServer.INSTANCE.receive(player, message);
            MachineServer.INSTANCE.receive(player, message);
        });
        client(1, Hello.class, message -> WayFarMap.proxy.receiveTeamMap(message));
        server(2, Chunks.class, m -> Kind.UPLOAD, TeamMapServer::receive);
        client(3, Chunks.class, message -> { if (message.unpack()) WayFarMap.proxy.receiveTeamMap(message); });
        // ID 4 remains reserved for compatibility.
        client(5, Teammates.class, message -> WayFarMap.proxy.receiveTeamMap(message));
        client(6, LoadBatch.class, message -> {
            if (message.valid) WayFarMap.proxy.receiveChunkLoad(message);
            else if (LoadBatch.WARNED.compareAndSet(false, true)) Log.LOGGER.warn("Ignored invalid map chunk batch");
        });
        server(7, LoadDone.class, m -> Kind.LOAD_DONE, (player, m) -> ChunkLoadServer.INSTANCE.receive(player, m));
        server(
            8,
            LoadChunks.class,
            m -> Kind.LOAD_CHUNKS,
            (player, m) -> { if (m.chunks.length > 0) ChunkLoadServer.INSTANCE.receive(player, m); });
        server(
            9,
            SavedRequest.class,
            m -> Kind.SAVED_REQUEST,
            (player, m) -> ChunkLoadServer.INSTANCE.receive(player, m));
        client(10, SavedChunks.class, message -> WayFarMap.proxy.receiveChunkLoad(message));
        client(11, LoadAllowed.class, message -> WayFarMap.proxy.receiveChunkLoad(message));
        client(12, LoadEnded.class, message -> WayFarMap.proxy.receiveChunkLoad(message));
        server(13, Waypoints.class, m -> Kind.WAYPOINTS, TeamMapServer::receive);
        client(14, Waypoints.class, message -> WayFarMap.proxy.receiveTeamMap(message));
        server(
            15,
            TeleportRequest.class,
            m -> Kind.TELEPORT,
            (player, m) -> TeleportServer.INSTANCE.receive(player, m));
        client(16, Wireless.class, message -> WayFarMap.proxy.receiveWireless(message));
        client(17, MachineList.class, message -> WayFarMap.proxy.receiveMachines(message));
        server(
            18,
            MachineAsk.class,
            m -> m.layer == MachineList.POLLUTION ? Kind.POLLUTION : Kind.MACHINE,
            (player, m) -> {
                if (m.layer >= 0 && m.layer < MachineList.LAYERS) MachineServer.INSTANCE.receive(player, m);
            });
        server(19, SavedScan.class, m -> Kind.SAVED_SCAN, (player, m) -> ChunkLoadServer.INSTANCE.receive(player, m));
        client(20, SavedScan.class, message -> WayFarMap.proxy.receiveChunkLoad(message));
        client(21, PollutionData.class, message -> WayFarMap.proxy.receiveMachines(message));
        server(
            22,
            MapTransfer.class,
            m -> m.kind == MapTransfer.READY ? Kind.MAP_READY : m.kind == MapTransfer.STORED ? Kind.STORED : null,
            TeamMapServer::receive);
        client(23, MapTransfer.class, m -> {
            if (m.kind == MapTransfer.READY || m.kind == MapTransfer.CHECKPOINT || m.kind == MapTransfer.UPLOAD_RESULT)
                WayFarMap.proxy.receiveTeamMap(m);
        });
    }

    /** All server messages pass through the same admission check before any work is queued. */
    private static <T extends IMessage> void server(int id, Class<T> type, Function<T, Kind> classify,
        BiConsumer<EntityPlayerMP, T> receive) {
        IMessageHandler<T, IMessage> handler = (message, context) -> {
            Kind kind = classify.apply(message);
            if (kind != null && RequestLimits.allow(context.getServerHandler(), kind)) {
                receive.accept(context.getServerHandler().playerEntity, message);
            }
            return null;
        };
        channel.registerMessage(handler, type, id, Side.SERVER);
    }

    private static <T extends IMessage> void client(int id, Class<T> type, Consumer<T> receive) {
        IMessageHandler<T, IMessage> handler = (message, context) -> {
            receive.accept(message);
            return null;
        };
        channel.registerMessage(handler, type, id, Side.CLIENT);
    }

    public static void sendToServer(IMessage message) {
        channel.sendToServer(message);
    }

    public static void sendTo(IMessage message, EntityPlayerMP player) {
        channel.sendTo(message, player);
    }

    /**
     * Client hello (asks whether the server shares team maps) and the server's answer, which it sends again
     * whenever the player's team changes: {@code team} is the team id, empty without a team.
     */
    public static final class Hello implements IMessage {

        public int protocol = PROTOCOL;
        public UUID worldId;
        public long clock;
        public int dailyLimit, radiusLimit;
        /** The player's team, for team waypoints; empty without one. */
        public String team = "";
        /**
         * From the server: whose map the player's goes into, the team's or the one shared with everyone (empty: none).
         * Added later, at the end: null from an older server, which shares the map with the team.
         */
        public String mapGroup;

        public Hello() {}

        public Hello(String team) {
            this(team, team);
        }

        public Hello(String team, String mapGroup) {
            this.team = team == null ? "" : team;
            this.mapGroup = mapGroup == null ? "" : mapGroup;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            protocol = buf.readInt();
            team = readString(buf);
            mapGroup = buf.readableBytes() >= 2 ? readString(buf) : null;
            if (protocol >= MAP_SYNC_PROTOCOL && buf.readableBytes() >= 32) {
                worldId = new UUID(buf.readLong(), buf.readLong());
                clock = buf.readLong();
                dailyLimit = buf.readInt();
                radiusLimit = buf.readInt();
            }
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(protocol);
            writeString(buf, team);
            if (mapGroup != null) {
                writeString(buf, mapGroup);
                if (protocol >= MAP_SYNC_PROTOCOL && worldId != null) {
                    buf.writeLong(worldId.getMostSignificantBits());
                    buf.writeLong(worldId.getLeastSignificantBits());
                    buf.writeLong(clock);
                    buf.writeInt(dailyLimit);
                    buf.writeInt(radiusLimit);
                }
            }
        }

        private static String readString(ByteBuf buf) {
            int size = buf.readUnsignedShort();
            byte[] bytes = new byte[Math.min(64, size)];
            buf.readBytes(bytes);
            buf.skipBytes(size - bytes.length);
            return new String(bytes, StandardCharsets.UTF_8);
        }

        private static void writeString(ByteBuf buf, String text) {
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            int length = Math.min(64, bytes.length);
            while (length > 0 && length < bytes.length && (bytes[length] & 0xC0) == 0x80) length--;
            buf.writeShort(length);
            buf.writeBytes(bytes, 0, length);
        }
    }

    /** Map chunks of one dimension: uploads from a client, or teammates' chunks from the server. */
    public static final class Chunks implements IMessage {

        public int dimension;
        /** An upload of the map the player already had (any dimension, anywhere), not of chunks just mapped. */
        public boolean backfill;
        public final List<ChunkRecord> records = new ArrayList<>();
        /**
         * The records compressed, made on the first send: the server sends the same message to every teammate,
         * and compressing it once instead of once per teammate spares the server's tick.
         */
        private byte[] encoded;
        public boolean extended;
        public long serial, stamp;
        public int sequence;

        public Chunks transfer(long round, int part, long highest) {
            extended = true;
            serial = round;
            sequence = part;
            stamp = highest;
            return this;
        }

        public Chunks() {}

        public Chunks(int dimension, List<ChunkRecord> records) {
            this.dimension = dimension;
            this.records.addAll(records);
        }

        public Chunks(int dimension, List<ChunkRecord> records, boolean backfill) {
            this(dimension, records);
            this.backfill = backfill;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            encoded = null;
            records.clear();
            if (buf.readableBytes() < 9) return;
            dimension = buf.readInt();
            backfill = buf.readBoolean();
            int size = buf.readInt();
            if (size <= 0 || size > ChunkCodec.MAX_PACKED) return;
            extended = buf.readableBytes() == size + 20;
            if (!extended && buf.readableBytes() != size) return;
            encoded = new byte[size];
            buf.readBytes(encoded);
            if (extended) {
                serial = buf.readLong();
                sequence = buf.readInt();
                stamp = buf.readLong();
            }
        }

        int packedSize() {
            return encoded == null ? 0 : encoded.length;
        }

        boolean unpack() {
            List<ChunkRecord> decoded = ChunkCodec
                .decode(encoded, extended ? ChunkCodec.EXTENDED_BYTES : ChunkCodec.MAX_BYTES, extended);
            if (decoded == null) return false;
            records.clear();
            records.addAll(decoded);
            return true;
        }

        @Override
        public void toBytes(ByteBuf buf) {
            if (encoded == null) encoded = ChunkCodec.encode(records, extended);
            byte[] data = encoded;
            buf.writeInt(dimension);
            buf.writeBoolean(backfill);
            buf.writeInt(data.length);
            buf.writeBytes(data);
            if (extended) {
                buf.writeLong(serial);
                buf.writeInt(sequence);
                buf.writeLong(stamp);
            }
        }
    }

    /** Where the player's online teammates are (the player not included); sent twice a second. */
    public static final class Teammates implements IMessage {

        /** One teammate. */
        public static final class Mate {

            public UUID id;
            public String name;
            public int dimension;
            public double x, y, z;
            public float yaw;
        }

        public final List<Mate> mates = new ArrayList<>();

        @Override
        public void fromBytes(ByteBuf buf) {
            int count = Math.min(buf.readShort(), 256);
            for (int i = 0; i < count; i++) {
                Mate mate = new Mate();
                mate.id = new UUID(buf.readLong(), buf.readLong());
                mate.name = Hello.readString(buf);
                mate.dimension = buf.readInt();
                mate.x = buf.readDouble();
                mate.y = buf.readDouble();
                mate.z = buf.readDouble();
                mate.yaw = buf.readFloat();
                mates.add(mate);
            }
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeShort(mates.size());
            for (Mate mate : mates) {
                buf.writeLong(mate.id.getMostSignificantBits());
                buf.writeLong(mate.id.getLeastSignificantBits());
                Hello.writeString(buf, mate.name);
                buf.writeInt(mate.dimension);
                buf.writeDouble(mate.x);
                buf.writeDouble(mate.y);
                buf.writeDouble(mate.z);
                buf.writeFloat(mate.yaw);
            }
        }
    }

    /**
     * A batch of chunks of {@code /wf chunkload} was sent to the player (as the game sends chunks, just before this):
     * the client maps the inner ones (the outer ring is there for their neighbours), lets them all go, and answers
     * with {@link LoadDone}.
     */
    public static final class LoadBatch implements IMessage {

        public int job, index, dimension;
        public boolean with3d;
        /** Inner chunks to map and the chunks sent (inner and a ring around), inclusive. */
        public int innerX0, innerZ0, innerX1, innerZ1, outerX0, outerZ0, outerX1, outerZ1;
        /** Chunks of the whole area done before this batch, and in all. */
        public long doneBefore, total;
        /** The server's view distance: chunks this close to the player are the game's, not let go. */
        public int viewDistance;
        /**
         * For the log: chunks sent, those loaded again because the server had let them go before they were sent,
         * those it could not give, and the server's time on the batch (from its start, and working on it).
         */
        public int sent, reloaded, missing;
        public int serverMs, workMs;
        /** For the log: of those sent, the ones the player was made to watch, and those it watched already. */
        public int watched, alreadyWatched;
        /**
         * For chunks picked on the world map: which inner chunks to map (bit (z - innerZ0) * width + x - innerX0);
         * null maps them all. The others are only there for their neighbours (loaded so the picked ones get
         * finished), not to be put on the map.
         */
        public long[] picked;
        private boolean valid;
        private static final java.util.concurrent.atomic.AtomicBoolean WARNED = new java.util.concurrent.atomic.AtomicBoolean();

        private boolean validBounds() {
            return outerX0 >= -1875000 && outerX1 < 1875000
                && outerZ0 >= -1875000
                && outerZ1 < 1875000
                && outerX0 <= innerX0
                && innerX0 <= innerX1
                && innerX1 <= outerX1
                && outerZ0 <= innerZ0
                && innerZ0 <= innerZ1
                && innerZ1 <= outerZ1
                && outerX1 - outerX0 < 64
                && outerZ1 - outerZ0 < 64;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            if (buf.readableBytes() < 89) return;
            job = buf.readInt();
            index = buf.readInt();
            dimension = buf.readInt();
            with3d = buf.readBoolean();
            innerX0 = buf.readInt();
            innerZ0 = buf.readInt();
            innerX1 = buf.readInt();
            innerZ1 = buf.readInt();
            outerX0 = buf.readInt();
            outerZ0 = buf.readInt();
            outerX1 = buf.readInt();
            outerZ1 = buf.readInt();
            doneBefore = buf.readLong();
            total = buf.readLong();
            viewDistance = buf.readInt();
            sent = buf.readInt();
            reloaded = buf.readInt();
            missing = buf.readInt();
            serverMs = buf.readInt();
            workMs = buf.readInt();
            int words = buf.readInt();
            if (!validBounds() || words < 0 || words > 64 || words * 8 > buf.readableBytes()) return;
            int bits = (innerX1 - innerX0 + 1) * (innerZ1 - innerZ0 + 1);
            if (words > 0 && words * 64 < bits) return;
            valid = true;
            if (words > 0) {
                picked = new long[words];
                for (int i = 0; i < picked.length; i++) {
                    picked[i] = buf.readLong();
                }
            }
            // Added later, at the end: a server of an older version sends none (read as 0), an older client
            // leaves them unread.
            if (buf.readableBytes() >= 8) {
                watched = buf.readInt();
                alreadyWatched = buf.readInt();
            }
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(job);
            buf.writeInt(index);
            buf.writeInt(dimension);
            buf.writeBoolean(with3d);
            buf.writeInt(innerX0);
            buf.writeInt(innerZ0);
            buf.writeInt(innerX1);
            buf.writeInt(innerZ1);
            buf.writeInt(outerX0);
            buf.writeInt(outerZ0);
            buf.writeInt(outerX1);
            buf.writeInt(outerZ1);
            buf.writeLong(doneBefore);
            buf.writeLong(total);
            buf.writeInt(viewDistance);
            buf.writeInt(sent);
            buf.writeInt(reloaded);
            buf.writeInt(missing);
            buf.writeInt(serverMs);
            buf.writeInt(workMs);
            buf.writeInt(picked == null ? 0 : picked.length);
            if (picked != null) {
                for (long word : picked) {
                    buf.writeLong(word);
                }
            }
            buf.writeInt(watched);
            buf.writeInt(alreadyWatched);
        }
    }

    /** The client mapped a batch of {@code /wf chunkload}: the server may send the next one. */
    public static final class LoadDone implements IMessage {

        public int job, index;

        public LoadDone() {}

        public LoadDone(int job, int index) {
            this.job = job;
            this.index = index;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            job = buf.readInt();
            index = buf.readInt();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(job);
            buf.writeInt(index);
        }
    }

    /**
     * Chunks picked on the world map's chunk loading view: to load (generating those not made yet) and map, or to
     * take off the queue again.
     */
    public static final class LoadChunks implements IMessage {

        /** Chunks per message: client packets are limited to 32 KB. */
        public static final int MAX = 3000;

        public boolean remove;
        /** Loaded for the 3D map too (the player records its blocks). */
        public boolean with3d;
        /** Only from the world's saved chunks (the region loading view): nothing is generated. */
        public boolean savedOnly;
        /**
         * The client's number of the pick (the parts of one pick share it): the server tells it back when the loading
         * ends ({@link LoadEnded}), so the client knows which of its queued chunks ended with it.
         */
        public int seq;
        public long[] chunks = new long[0];

        public LoadChunks() {}

        public LoadChunks(boolean remove, boolean with3d, boolean savedOnly, int seq, long[] chunks) {
            this.remove = remove;
            this.with3d = with3d;
            this.savedOnly = savedOnly;
            this.seq = seq;
            this.chunks = chunks;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            if (buf.readableBytes() < 11) return;
            remove = buf.readBoolean();
            with3d = buf.readBoolean();
            savedOnly = buf.readBoolean();
            seq = buf.readInt();
            int count = buf.readInt();
            if (count < 1 || count > MAX || count * 8 > buf.readableBytes()) return;
            chunks = new long[count];
            for (int i = 0; i < count; i++) {
                chunks[i] = buf.readLong();
            }
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeBoolean(remove);
            buf.writeBoolean(with3d);
            buf.writeBoolean(savedOnly);
            buf.writeInt(seq);
            buf.writeInt(chunks.length);
            for (long chunk : chunks) {
                buf.writeLong(chunk);
            }
        }
    }

    /** The region loading view asks which chunks of these regions (x, z pairs) are saved in the world. */
    public static final class SavedRequest implements IMessage {

        /** Regions per message. */
        public static final int MAX = 64;

        public int[] regions = new int[0];

        public SavedRequest() {}

        public SavedRequest(int[] regions) {
            this.regions = regions;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            int count = Math.min(MAX, buf.readInt());
            regions = new int[count * 2];
            for (int i = 0; i < regions.length; i++) {
                regions[i] = buf.readInt();
            }
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(regions.length / 2);
            for (int value : regions) {
                buf.writeInt(value);
            }
        }
    }

    /**
     * From the client: asks which chunks of every region file of the player's dimension are saved (for "load only
     * the missing chunks"). The server answers a {@link SavedChunks} per region file, a few a tick, then this message
     * back with {@link #regions} the number of region files, as the end.
     */
    public static final class SavedScan implements IMessage {

        public int dimension, regions;

        public SavedScan() {}

        public SavedScan(int dimension, int regions) {
            this.dimension = dimension;
            this.regions = regions;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            dimension = buf.readInt();
            regions = buf.readInt();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(dimension);
            buf.writeInt(regions);
        }
    }

    /** Which chunks of a region are saved in the world (or loaded): bit lz * 32 + lx. */
    public static final class SavedChunks implements IMessage {

        public int dimension, regionX, regionZ;
        public long[] bits = new long[16];

        @Override
        public void fromBytes(ByteBuf buf) {
            dimension = buf.readInt();
            regionX = buf.readInt();
            regionZ = buf.readInt();
            for (int i = 0; i < 16; i++) {
                bits[i] = buf.readLong();
            }
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(dimension);
            buf.writeInt(regionX);
            buf.writeInt(regionZ);
            for (int i = 0; i < 16; i++) {
                buf.writeLong(bits[i]);
            }
        }
    }

    /**
     * Whether the player may load chunks from the world map (an operator, like the commands), and whether they may
     * use {@code /tp} (by a ServerUtilities rank as well as by being an operator): the client can't tell the second
     * from tab completion, which ignores ranks.
     */
    public static final class LoadAllowed implements IMessage {

        public boolean allowed;
        /** May use /tp. Added later, at the end: an older server sends none (read as false). */
        public boolean teleport;
        /**
         * The server answers {@link SavedScan}. Added later, at the end: an older server sends none (read as false),
         * and is not sent a message it doesn't know.
         */
        public boolean scan = true;

        public LoadAllowed() {}

        public LoadAllowed(boolean allowed, boolean teleport) {
            this.allowed = allowed;
            this.teleport = teleport;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            allowed = buf.readBoolean();
            teleport = buf.isReadable() && buf.readBoolean();
            scan = buf.isReadable() && buf.readBoolean();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeBoolean(allowed);
            buf.writeBoolean(teleport);
            buf.writeBoolean(scan);
        }
    }

    /**
     * The player's area loading ended: finished, stopped ({@code /wf chunkload stop}, the map's Stop button),
     * replaced by a new command, or none is running when the player joins. The chunks the client still shows queued
     * from picks up to {@link #seq} are no longer waited for (they would stay red forever).
     */
    public static final class LoadEnded implements IMessage {

        /** Picks up to this number ({@link LoadChunks#seq}) ended; {@link Integer#MAX_VALUE} for all of them. */
        public int seq;
        /** The area was loaded to the end (not stopped). */
        public boolean finished;

        public LoadEnded() {}

        public LoadEnded(int seq, boolean finished) {
            this.seq = seq;
            this.finished = finished;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            seq = buf.readInt();
            finished = buf.readBoolean();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(seq);
            buf.writeBoolean(finished);
        }
    }

    /**
     * Waypoints shared with the team. From a client: its own ones, new or changed ({@link #puts}) and no longer shared
     * ({@link #ids}). From the server: the same of the teammates. With {@link #full}, {@link #ids} are instead all
     * that are shared (by this player, or by the teammates): the receiver drops the others it knew.
     */
    public static final class Waypoints implements IMessage {

        /** Waypoints per message: client packets are limited to 32 KB. */
        public static final int MAX_PUTS = 8;
        private static final int MAX_IDS = 8192;

        public static final int PART_IDS = 500;
        public boolean full, own, confirmed, last;
        public int part = -1;
        public final List<UUID> ids = new ArrayList<>();
        public final List<SharedWaypoint> puts = new ArrayList<>();

        public List<Waypoints> split(boolean modern) {
            if (!modern) return java.util.Collections.singletonList(this);
            List<Waypoints> result = new ArrayList<>();
            for (int i = 0; i < Math.max(1, ids.size()); i += PART_IDS) {
                Waypoints next = new Waypoints();
                next.part = result.size();
                next.full = full;
                next.confirmed = confirmed;
                next.last = i + PART_IDS >= ids.size();
                next.ids.addAll(ids.subList(i, Math.min(i + PART_IDS, ids.size())));
                result.add(next);
            }
            return result;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            try (ByteBufInputStream in = new ByteBufInputStream(buf)) {
                full = in.readBoolean();
                int count = in.readInt();
                if (count < 0 || count > MAX_IDS) throw new IOException("Invalid waypoint ID count");
                for (int i = 0; i < count; i++) {
                    ids.add(new UUID(in.readLong(), in.readLong()));
                }
                count = in.readInt();
                if (count < 0 || count > MAX_PUTS) throw new IOException("Invalid waypoint count");
                for (int i = 0; i < count; i++) {
                    puts.add(SharedWaypoint.read(in));
                }
                if (in.available() != 0) {
                    int flags = in.readUnsignedByte();
                    part = in.readInt();
                    if ((flags & ~7) != 0 || part < 0 || ids.size() > PART_IDS || in.available() != 0)
                        throw new IOException("Invalid waypoint part");
                    last = (flags & 1) != 0;
                    own = (flags & 2) != 0;
                    confirmed = (flags & 4) != 0;
                }
            } catch (IOException | RuntimeException e) {
                Log.LOGGER.warn("Bad team waypoints message", e);
                full = false;
                ids.clear();
                puts.clear();
            }
        }

        @Override
        public void toBytes(ByteBuf buf) {
            try (ByteBufOutputStream out = new ByteBufOutputStream(buf)) {
                out.writeBoolean(full);
                out.writeInt(ids.size());
                for (UUID id : ids) {
                    out.writeLong(id.getMostSignificantBits());
                    out.writeLong(id.getLeastSignificantBits());
                }
                out.writeInt(puts.size());
                for (SharedWaypoint waypoint : puts) {
                    waypoint.write(out);
                }
                if (part >= 0) {
                    out.writeByte((last ? 1 : 0) | (own ? 2 : 0) | (confirmed ? 4 : 0));
                    out.writeInt(part);
                }
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /**
     * Teleport from the world map, also into another dimension (operators only, see {@link TeleportServer}).
     * {@code y} is 0 when the client doesn't know the height there: the server finds it.
     */
    public static final class TeleportRequest implements IMessage {

        public int dimension, x, y, z;

        public TeleportRequest() {}

        public TeleportRequest(int dimension, int x, int y, int z) {
            this.dimension = dimension;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            dimension = buf.readInt();
            x = buf.readInt();
            y = buf.readInt();
            z = buf.readInt();
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(dimension);
            buf.writeInt(x);
            buf.writeInt(y);
            buf.writeInt(z);
        }
    }

    /**
     * The AE2 wireless access points of the networks the player's wireless terminals are linked to, all of them each
     * time (sent again when one changes). {@link #infinite}: one of those terminals has an Infinity Booster Card, so
     * the range doesn't matter.
     */
    public static final class Wireless implements IMessage {

        private static final int MAX = 4096;

        public boolean infinite;
        public final List<WirelessPoint> points = new ArrayList<>();

        public Wireless() {}

        public Wireless(boolean infinite, List<WirelessPoint> points) {
            this.infinite = infinite;
            this.points.addAll(points);
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            infinite = buf.readBoolean();
            int count = Math.min(MAX, buf.readInt());
            for (int i = 0; i < count; i++) {
                points.add(WirelessPoint.read(buf));
            }
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeBoolean(infinite);
            int count = Math.min(MAX, points.size());
            buf.writeInt(count);
            for (int i = 0; i < count; i++) {
                points.get(i)
                    .write(buf);
            }
        }
    }

    /**
     * The server's answer about the machines of one layer the client asked about ({@link MachineAsk}), those of them
     * in loaded chunks; all of them each time, sent again when one changes. An empty one after the hello tells the
     * client the server answers. {@code foreign}: GregTech chargers there that don't charge this player.
     */
    public static final class MachineList implements IMessage {

        /**
         * {@link #POLLUTION}: an empty list of it says the server can tell GregTech pollution; the client then asks
         * with a {@link MachineAsk} of that layer ({dimension, radius in chunks, 0, 0}) and gets a
         * {@link PollutionData}.
         */
        public static final int CHARGERS = 0, DRONES = 1, GUARDS = 2, FLIGHT = 3, POLLUTION = 4, LAYERS = 5;

        public int layer;
        public final List<MachinePoint> points = new ArrayList<>(), foreign = new ArrayList<>();

        public MachineList() {}

        public MachineList(int layer) {
            this.layer = layer;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            layer = buf.readByte();
            read(buf, points);
            read(buf, foreign);
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeByte(layer);
            write(buf, points);
            write(buf, foreign);
        }

        private static void read(ByteBuf buf, List<MachinePoint> into) {
            int count = Math.min(MachineAsk.MAX, buf.readInt());
            for (int i = 0; i < count; i++) {
                into.add(MachinePoint.read(buf));
            }
        }

        private static void write(ByteBuf buf, List<MachinePoint> from) {
            int count = Math.min(MachineAsk.MAX, from.size());
            buf.writeInt(count);
            for (int i = 0; i < count; i++) {
                from.get(i)
                    .write(buf);
            }
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof MachineList && layer == ((MachineList) o).layer
                && points.equals(((MachineList) o).points)
                && foreign.equals(((MachineList) o).foreign);
        }

        @Override
        public int hashCode() {
            return points.hashCode() * 31 + foreign.hashCode();
        }
    }

    /**
     * GregTech pollution of the loaded chunks around the player, from the server: each chunk's offset from
     * ({@link #chunkX}, {@link #chunkZ}) and its pollution (0 too, so the client forgets what was cleaned). Only sent
     * to a client that asked for it.
     */
    public static final class PollutionData implements IMessage {

        /** Chunks per message at most: a square of 129 x 129. */
        public static final int MAX = 129 * 129;

        public int dimension, chunkX, chunkZ;
        public short[] dx = new short[0], dz = new short[0];
        public int[] values = new int[0];

        @Override
        public void fromBytes(ByteBuf buf) {
            dimension = buf.readInt();
            chunkX = buf.readInt();
            chunkZ = buf.readInt();
            int count = Math.max(0, Math.min(MAX, buf.readInt()));
            dx = new short[count];
            dz = new short[count];
            values = new int[count];
            for (int i = 0; i < count; i++) {
                dx[i] = buf.readShort();
                dz[i] = buf.readShort();
                values[i] = buf.readInt();
            }
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(dimension);
            buf.writeInt(chunkX);
            buf.writeInt(chunkZ);
            int count = Math.min(MAX, values.length);
            buf.writeInt(count);
            for (int i = 0; i < count; i++) {
                buf.writeShort(dx[i]);
                buf.writeShort(dz[i]);
                buf.writeInt(values[i]);
            }
        }
    }

    /** The machines of one layer the client has seen: {dimension, x, y, z} each, at most {@link #MAX}. */
    public static final class MachineAsk implements IMessage {

        public static final int MAX = 256;

        public int layer;
        public final List<int[]> positions = new ArrayList<>();

        public MachineAsk() {}

        public MachineAsk(int layer, List<int[]> positions) {
            this.layer = layer;
            this.positions.addAll(positions.subList(0, Math.min(MAX, positions.size())));
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            layer = buf.readByte();
            int count = buf.readInt();
            if (layer < 0 || layer >= MachineList.LAYERS || count < 0 || count > MAX) {
                layer = -1;
                return;
            }
            for (int i = 0; i < count; i++) {
                positions.add(new int[] { buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt() });
            }
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeByte(layer);
            buf.writeInt(positions.size());
            for (int[] p : positions) {
                for (int v : p) {
                    buf.writeInt(v);
                }
            }
        }
    }
}
