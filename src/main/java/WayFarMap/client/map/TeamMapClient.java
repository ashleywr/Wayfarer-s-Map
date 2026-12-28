package WayFarMap.client.map;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import net.minecraft.client.Minecraft;

import WayFarMap.Config;
import WayFarMap.Log;
import WayFarMap.client.TeamMates;
import WayFarMap.client.waypoint.TeamWaypoints;
import WayFarMap.io.SafeFile;
import WayFarMap.io.WorldIdentity;
import WayFarMap.share.ChunkRecord;
import WayFarMap.share.MapTransfer;
import WayFarMap.share.ShareNetwork;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;

/**
 * Client side of the team map. Every account keeps its own map; in a ServerUtilities team (on a server with this
 * mod) it is also the team's:
 * <ul>
 * <li>on joining the server the client says hello, and the server answers with the player's team (and again
 * whenever the player creates, joins or leaves one);</li>
 * <li>in a team, the client uploads in the background the whole map it already has (all dimensions and caves),
 * only what it hasn't given this team yet, and from then on every chunk it maps;</li>
 * <li>the server sends what the team mapped meanwhile in every dimension, and teammates' new chunks as they come;
 * chunks of other dimensions go straight into those dimensions' maps, to be looked at from the world map.</li>
 * </ul>
 * Every chunk carries the time it was mapped, so when maps merge the newer chunk wins on both sides.
 * <p>
 * The same channel carries the waypoints teammates share: see {@link TeamWaypoints}.
 */
public final class TeamMapClient {

    public static final TeamMapClient INSTANCE = new TeamMapClient();

    /** Received chunks written into the map per tick (each is 256 pixels). */
    private static final int APPLY_PER_TICK = 48;
    /** More than that per tick while there is time left. */
    private static final long APPLY_NANOS = 2_000_000L;
    /** Chunks waiting to be uploaded at most; the oldest are dropped (they get rescanned anyway). */
    private static final int MAX_OUTGOING = 2048;
    private static final int SENT_MEMORY = 8192;
    /** Old map chunks uploaded per tick: 160 a second, a large map takes minutes but costs little bandwidth. */
    private static final int BACKFILL_PER_TICK = 8;
    /**
     * Chunks uploaded per tick in all (new and old ones): 320 a second, under the server's limit of 400, which would
     * drop the rest.
     */
    private static final int UPLOADS_PER_TICK = ShareNetwork.MAX_UPLOAD_RECORDS;

    private static final class TransferChunk {

        final int dimension;
        final ChunkRecord record;
        final MapReceipt receipt;

        TransferChunk(int dimension, ChunkRecord record, MapReceipt receipt) {
            this.dimension = dimension;
            this.record = record;
            this.receipt = receipt;
        }
    }

    private final Queue<IMessage> inbox = new ConcurrentLinkedQueue<>();
    private final ArrayDeque<ChunkRecord> outgoing = new ArrayDeque<>();
    private final ArrayDeque<TransferChunk> incoming = new ArrayDeque<>();
    /** What each recently uploaded chunk looked like, so unchanged rescans aren't sent again. */
    private final Map<Long, Integer> sent = new LinkedHashMap<Long, Integer>(1024, 0.75f, true) {

        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Integer> eldest) {
            return size() > SENT_MEMORY;
        }
    };
    private boolean modern, ready;
    private UUID mapId;
    private MapReceipt receipt;
    private long nextReady, nextSave, offset;
    private boolean helloSent;
    private boolean serverShares;
    /**
     * Whose map this one shares, as the server last said: the player's team, or everyone on the server when the
     * server is set so; empty for none. Team waypoints go by the team itself ({@link #waypointTeam}).
     */
    private String team = "";
    /** The player's team as the server last said, for team waypoints and teammates; empty without one. */
    private String waypointTeam = "";
    private int dimension = Integer.MIN_VALUE;
    private Backfill backfill;

    private TeamMapClient() {}

    String mapGroup() {
        return team;
    }

    /** True while connected to a server that shares team maps, in a team, with sharing on. */
    public boolean isActive() {
        return serverShares && !team.isEmpty() && Config.shareMapWithTeam.get();
    }

    /** From the network thread. */
    public void receive(IMessage message) {
        inbox.add(message);
    }

    public void leave() {
        helloSent = false;
        modern = ready = serverShares = false;
        mapId = null;
        nextReady = nextSave = offset = 0;
        dimension = Integer.MIN_VALUE;
        receipt = null;
        team = waypointTeam = "";
        stopBackfill();
        inbox.clear();
        outgoing.clear();
        incoming.clear();
        sent.clear();
        TeamMates.INSTANCE.clear();
        TeamWaypoints.INSTANCE.reset();
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.thePlayer == null) return;
        if (!helloSent) {
            helloSent = true;
            ShareNetwork.sendToServer(new ShareNetwork.Hello());
        }
        int currentDimension = mc.theWorld.provider.dimensionId;
        if (currentDimension != dimension) {
            dimension = currentDimension;
            outgoing.clear();
            sent.clear();
        }

        IMessage message;
        while ((message = inbox.poll()) != null) {
            if (message instanceof ShareNetwork.Hello) {
                onServerHello((ShareNetwork.Hello) message);
            } else if (message instanceof ShareNetwork.Teammates) {
                TeamMates.INSTANCE.update(((ShareNetwork.Teammates) message).mates);
            } else if (message instanceof ShareNetwork.Waypoints) {
                TeamWaypoints.INSTANCE.receive((ShareNetwork.Waypoints) message);
            } else if (message instanceof MapTransfer && modern && isActive()) {
                MapTransfer transfer = (MapTransfer) message;
                if (transfer.kind == MapTransfer.READY && transfer.mapId.equals(mapId)) ready = true;
                if (transfer.kind == MapTransfer.UPLOAD_RESULT && backfill != null) backfill.result(transfer);
                if (transfer.kind == MapTransfer.CHECKPOINT && receipt != null
                    && receipt.serial == transfer.serial
                    && receipt.dimension == transfer.dimension) receipt.finish(transfer.count, transfer.stamp);
            } else if (message instanceof ShareNetwork.Chunks && isActive()) {
                ShareNetwork.Chunks chunks = (ShareNetwork.Chunks) message;
                MapReceipt tracking = null;
                if (chunks.extended && chunks.serial != 0) {
                    if (!modern) continue;
                    if (chunks.sequence == 0) {
                        receipt = new MapReceipt(chunks.serial, chunks.dimension);
                        incoming.removeIf(queued -> queued.receipt != null);
                    }
                    if (receipt == null || receipt.serial != chunks.serial
                        || receipt.dimension != chunks.dimension
                        || !receipt.accept(chunks.sequence, chunks.records.size())) continue;
                    tracking = receipt;
                }
                for (ChunkRecord record : chunks.records) {
                    if (modern) record.translate(offset, System.currentTimeMillis());
                    incoming.add(new TransferChunk(chunks.dimension, record, tracking));
                }
            }
        }
        TeamWaypoints.INSTANCE.tick();
        if (!isActive()) {
            ready = false;
            receipt = null;
            nextReady = 0;
            incoming.clear();
            outgoing.clear();
            if (backfill != null) stopBackfill();
            return;
        }
        long now = System.currentTimeMillis();
        if (modern && !ready) {
            File directory = MapManager.INSTANCE.getWorldDirectory();
            if (directory != null && now >= nextReady) {
                if (mapId == null) {
                    mapId = WorldIdentity.readOrCreate(new File(directory, "map-id.txt"));
                    if (mapId == null) mapId = UUID.randomUUID();
                }
                ShareNetwork.sendToServer(MapTransfer.ready(mapId));
                nextReady = now + 5000;
            }
            return;
        }
        if (backfill == null) {
            // Sharing was turned back on, or the world folder is ready now.
            startBackfill();
        }

        // Teammates' chunks: written as their regions are ready, without waiting for disk reads. By time: a burst
        // (many teammates exploring at once) is worked through quickly without costing frames.
        long applyEnd = System.nanoTime() + APPLY_NANOS;
        int size = incoming.size();
        for (int i = 0; i < size && !incoming.isEmpty() && (i < APPLY_PER_TICK || System.nanoTime() < applyEnd); i++) {
            TransferChunk next = incoming.peek();
            if (!MapManager.INSTANCE.applySharedChunk(next.dimension, next.record, next.receipt)) {
                // Its region is still loading; move it to the back and go on with the others.
                incoming.add(incoming.poll());
                continue;
            }
            if (next.receipt != null) next.receipt.applied();
            incoming.poll();
        }

        if (receipt != null) {
            if (receipt.stored()) {
                ShareNetwork.sendToServer(
                    new MapTransfer(
                        MapTransfer.STORED,
                        receipt.dimension,
                        receipt.serial,
                        receipt.stamp,
                        receipt.count()));
                receipt = null;
            } else if (receipt.complete() && now >= nextSave) {
                MapManager.INSTANCE.saveAll();
                nextSave = now + 2000;
            }
        }
        int budget = modern ? 10 : UPLOADS_PER_TICK;
        if (!outgoing.isEmpty()) {
            List<ChunkRecord> part = new ArrayList<>();
            while (part.size() < budget && !outgoing.isEmpty()) {
                part.add(outgoing.poll());
            }
            ShareNetwork.Chunks upload = new ShareNetwork.Chunks(dimension, part);
            if (modern) upload.transfer(0, 0, 0);
            ShareNetwork.sendToServer(upload);
            budget -= part.size();
        }
        if (backfill != null) {
            backfill.sendSome(Math.min(BACKFILL_PER_TICK, budget));
        }
    }

    private void onServerHello(ShareNetwork.Hello hello) {
        modern = hello.protocol >= ShareNetwork.MAP_SYNC_PROTOCOL && hello.worldId != null;
        offset = ChunkRecord.clockOffset(System.currentTimeMillis(), hello.clock);
        MapManager.INSTANCE.identify(hello.worldId);
        if (!serverShares) {
            Log.LOGGER.info("This server shares the map between team members");
        }
        serverShares = true;
        TeamWaypoints.INSTANCE.onTeam(hello.protocol >= ShareNetwork.WAYPOINTS_PROTOCOL, hello.team, modern);
        if (!hello.team.equals(waypointTeam)) {
            waypointTeam = hello.team;
            TeamMates.INSTANCE.clear();
        }
        // An older server says only the team: the map goes with it.
        String mapGroup = hello.mapGroup != null ? hello.mapGroup : hello.team;
        if (!mapGroup.equals(team)) {
            ready = false;
            receipt = null;
            nextReady = 0;
            incoming.clear();
            outgoing.clear();
            team = mapGroup;
            Log.LOGGER.info(
                team.isEmpty() ? "Team map: not in a team"
                    : team.equals("everyone") ? "Team map: this server shares the map with every player"
                        : "Team map: in team " + team);
            stopBackfill();
            sent.clear();
        }
    }

    private void startBackfill() {
        File worldDirectory = MapManager.INSTANCE.getWorldDirectory();
        if (worldDirectory == null) {
            return;
        }
        // What was mapped so far may still be only in memory: saved first, and the upload reads the files after.
        backfill = new Backfill(
            worldDirectory,
            team,
            modern,
            System.currentTimeMillis(),
            MapManager.INSTANCE.saveAll());
        Thread thread = new Thread(backfill, "WayFarMap team map upload");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private void stopBackfill() {
        if (backfill != null) {
            backfill.cancelled = true;
            backfill = null;
        }
    }

    /** Called by the map right after it scanned a chunk: queues it for the teammates if it changed. */
    void onChunkScanned(MapDimension map, MapDimension biomeMap, int layer, int chunkX, int chunkZ) {
        if (!isActive() || map.dimensionId != dimension) {
            return;
        }
        int rx = chunkX >> (MapRegion.SHIFT - 4), rz = chunkZ >> (MapRegion.SHIFT - 4);
        MapRegion region = map.getLoadedRegion(rx, rz);
        if (region == null) {
            return;
        }
        MapRegion biomeRegion = layer < 0 && biomeMap != null ? biomeMap.getLoadedRegion(rx, rz) : null;
        ChunkRecord record = toRecord(
            region,
            biomeRegion,
            biomeRegion != null ? biomeMap.biomePalette() : null,
            layer,
            chunkX,
            chunkZ);
        if (record == null) {
            return;
        }
        if (modern) addDetails(
            record,
            region,
            map.plantless() == null ? null
                : map.plantless()
                    .getLoadedRegion(rx, rz));
        record.time = modern ? region.getChunkTime(chunkX & 31, chunkZ & 31) : System.currentTimeMillis();
        if (modern && (record.time <= 0 || backfill != null && backfill.confirmed(dimension, layer, record.time)))
            return;
        long key = ((long) chunkX << 36) ^ ((long) (chunkZ & 0xFFFFFFFL) << 4) ^ (layer + 1);
        int hash = record.contentHash();
        Integer previous = sent.get(key);
        if (previous != null && previous == hash) {
            return;
        }
        sent.put(key, hash);
        if (outgoing.size() >= MAX_OUTGOING) {
            outgoing.poll();
        }
        outgoing.add(record);
    }

    private static void addDetails(ChunkRecord record, MapRegion region, MapRegion bare) {
        record.light = new byte[ChunkRecord.AREA];
        if (bare != null) record.bare = new int[ChunkRecord.AREA];
        int x = (record.chunkX & 31) << 4, z = (record.chunkZ & 31) << 4;
        for (int i = 0; i < ChunkRecord.AREA; i++) {
            int px = x + (i & 15), pz = z + (i >> 4);
            record.light[i] = (byte) region.getLight(px, pz);
            if (bare != null) record.bare[i] = bare.getPixel(px, pz);
        }
    }

    /** The chunk of a region as a record (time not set), or null if nothing of it is explored. */
    static ChunkRecord toRecord(MapRegion region, MapRegion biomeRegion, BiomePalette palette, int layer, int chunkX,
        int chunkZ) {
        ChunkRecord record = new ChunkRecord();
        record.chunkX = chunkX;
        record.chunkZ = chunkZ;
        record.layer = layer;
        if (biomeRegion != null) {
            record.biomes = new byte[ChunkRecord.AREA];
        }
        int baseX = (chunkX * 16) & (MapRegion.SIZE - 1);
        int baseZ = (chunkZ * 16) & (MapRegion.SIZE - 1);
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                int i = lz * 16 + lx;
                record.colors[i] = region.getPixel(baseX + lx, baseZ + lz);
                if (layer < 0) {
                    record.extra[i] = (byte) region.getExtra(baseX + lx, baseZ + lz);
                }
                if (biomeRegion != null) {
                    // Sent as the biome's id + 1, which teammates read whatever their palettes; a biome with an id
                    // above 254 can't be told that way, and goes as unknown.
                    int id = palette == null ? -1 : palette.biomeId(biomeRegion.getExtra(baseX + lx, baseZ + lz));
                    record.biomes[i] = (byte) (id >= 0 && id < 255 ? id + 1 : 0);
                }
            }
        }
        return record.hasPixels() ? record : null;
    }

    /**
     * Uploads the map the account already has to its team: reads the saved regions of every dimension and cave
     * layer on a background thread and hands the chunks newer than what this team already got from us to the
     * game thread, which sends a few per tick. What was sent is remembered per team in {@code team-<id>.dat}.
     */
    private static final class Backfill implements Runnable {

        private final File worldDirectory;
        private final File progressFile;
        private final List<Future<?>> saves;
        private final BlockingQueue<TransferChunk> ready = new ArrayBlockingQueue<>(256);
        private final boolean confirm;
        private volatile Properties progress = new Properties();

        boolean confirmed(int dimension, int layer, long time) {
            String key = "dim" + dimension + (layer < 0 ? ".surface" : ".cave" + layer);
            long through = parseLong(progress.getProperty(key));
            return through <= System.currentTimeMillis() + 300000L && time <= through;
        }

        private final long cutoff;
        private long serial = java.util.concurrent.ThreadLocalRandom.current()
            .nextLong(Long.MAX_VALUE / 2);
        private ShareNetwork.Chunks inFlight;
        private long retryAt;
        private volatile boolean skipped;
        volatile boolean cancelled;

        Backfill(File worldDirectory, String team, boolean confirm, long cutoff, List<Future<?>> saves) {
            this.worldDirectory = worldDirectory;
            this.confirm = confirm;
            this.cutoff = cutoff;
            // Older clients advanced before acknowledgement, so start a fresh progress file.
            this.progressFile = new File(
                worldDirectory,
                "team-" + team.replaceAll("[^a-zA-Z0-9_-]", "_") + (confirm ? ".v3.dat" : ".v2.dat"));
            this.saves = saves;
        }

        @Override
        public void run() {
            // Only read the map once everything mapped so far is on disk; what is mapped from now on is uploaded
            // as it is mapped, so marking a layer as sent "up to when we started reading it" loses nothing.
            for (Future<?> save : saves) {
                try {
                    save.get();
                } catch (Exception e) {
                    if (confirm) return;
                }
            }
            Log.LOGGER.info("Team map: uploading the existing map from {}", worldDirectory);
            SafeFile.Loaded<Properties> loaded = SafeFile.load(progressFile, in -> {
                Properties value = new Properties();
                try {
                    value.load(in);
                } catch (IllegalArgumentException invalid) {
                    throw new SafeFile.Damaged(invalid);
                }
                return value;
            });
            if (!loaded.writable()) return;
            if (loaded.value != null) progress = loaded.value;
            File[] dimensions = worldDirectory.listFiles(
                file -> file.isDirectory() && file.getName()
                    .matches("dim-?\\d+"));
            if (dimensions == null) {
                return;
            }
            int total = 0;
            for (File dimensionDir : dimensions) {
                int dimensionId;
                try {
                    dimensionId = Integer.parseInt(
                        dimensionDir.getName()
                            .substring(3));
                } catch (NumberFormatException malformed) {
                    continue;
                }
                // The surface (with its biomes), then every cave layer.
                total += upload(progress, dimensionId, -1, dimensionDir, new File(dimensionDir, "biomes"));
                for (int layer = 0; layer < 16; layer++) {
                    File caveDir = new File(new File(dimensionDir, "caves"), String.valueOf(layer));
                    if (caveDir.isDirectory()) {
                        total += upload(progress, dimensionId, layer, caveDir, null);
                    }
                }
                if (cancelled) {
                    return;
                }
            }
            Log.LOGGER.info("Team map: existing map uploaded ({} chunks)", total);
        }

        /** Uploads one layer of one dimension; returns the number of chunks queued. */
        private int upload(Properties progress, int dimensionId, int layer, File dir, File biomeDir) {
            String key = "dim" + dimensionId + (layer < 0 ? ".surface" : ".cave" + layer);
            long since = parseLong(progress.getProperty(key));
            if (since > System.currentTimeMillis() + 300000L) since = 0;
            long started = confirm ? cutoff : System.currentTimeMillis();
            skipped = false;
            File[] files = dir.listFiles(
                file -> file.getName()
                    .startsWith("r.")
                    && file.getName()
                        .endsWith(".png"));
            if (files == null) {
                return 0;
            }
            boolean complete = true;
            int count = 0;
            for (File file : files) {
                if (cancelled) {
                    return count;
                }
                // Nothing in a file older than what this team already got can be newer.
                if (file.lastModified() <= since) {
                    continue;
                }
                String[] parts = file.getName()
                    .split("\\.");
                int rx, rz;
                try {
                    rx = Integer.parseInt(parts[1]);
                    rz = Integer.parseInt(parts[2]);
                } catch (Exception e) {
                    continue;
                }
                MapRegion region, biomeRegion = null, bare = null;
                try {
                    region = MapRegion.read(file, rx, rz);
                    if (confirm) {
                        File bareFile = MapRegion.getFile(new File(dir, MapDimension.PLANTLESS_FOLDER), rx, rz);
                        if (bareFile.isFile()) bare = MapRegion.read(bareFile, rx, rz);
                    }
                    File biomeFile = biomeDir != null ? MapRegion.getFile(biomeDir, rx, rz) : null;
                    if (biomeFile != null && biomeFile.isFile()) {
                        biomeRegion = MapRegion.read(biomeFile, rx, rz);
                    }
                } catch (IOException e) {
                    complete = false;
                    Log.LOGGER.warn("Team map: retrying layer next session after read failure in " + file, e);
                    continue;
                }
                for (int cz = 0; cz < MapRegion.CHUNKS; cz++) {
                    for (int cx = 0; cx < MapRegion.CHUNKS; cx++) {
                        long time = region.getChunkTime(cx, cz);
                        // Chunks we got from a team are not ours to upload again.
                        if (time <= since || region.isFromTeammate(cx, cz)) {
                            continue;
                        }
                        ChunkRecord record = toRecord(
                            region,
                            biomeRegion,
                            biomeRegion != null ? BiomePalette.of(biomeDir) : null,
                            layer,
                            rx * MapRegion.CHUNKS + cx,
                            rz * MapRegion.CHUNKS + cz);
                        if (record == null) {
                            continue;
                        }
                        if (confirm) addDetails(record, region, bare);
                        record.time = time;
                        try {
                            while (!ready.offer(new TransferChunk(dimensionId, record, null), 1, TimeUnit.SECONDS)) {
                                if (cancelled) {
                                    return count;
                                }
                            }
                        } catch (InterruptedException e) {
                            return count;
                        }
                        count++;
                    }
                }
            }
            // Wait until the game thread sent it all before remembering this layer as done.
            while (!ready.isEmpty()) {
                if (cancelled) {
                    return count;
                }
                try {
                    Thread.sleep(200);
                } catch (InterruptedException e) {
                    return count;
                }
            }
            synchronized (this) {
                if (!complete || cancelled || skipped) return count;
                progress.setProperty(key, String.valueOf(started));
                try {
                    SafeFile.replace(
                        progressFile,
                        out -> progress
                            .store(out, "WayFarMap: map already uploaded to this team, per dimension and layer"));
                } catch (IOException e) {
                    Log.LOGGER.warn("Team map: could not save " + progressFile, e);
                }
            }
            return count;
        }

        private static long parseLong(String value) {
            try {
                return value == null ? 0 : Long.parseLong(value);
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        void result(MapTransfer reply) {
            if (inFlight == null || reply.serial != inFlight.serial || reply.dimension != inFlight.dimension) return;
            int sent = inFlight.records.size();
            if (reply.count > sent) return;
            if (reply.count == 0 && reply.stamp >= 0) {
                retryAt = System.currentTimeMillis() + Math.min(60000, Math.max(100, reply.stamp));
                return;
            }
            // Unregistered dimensions or read-only regions must not block other layers or advance this one.
            if (reply.stamp < 0) skipped = true;
            int remove = reply.stamp < 0 ? sent : reply.count;
            for (int i = 0; i < remove; i++) ready.poll();
            inFlight = null;
        }

        /** Game thread: sends a few of the prepared chunks, one dimension per message. */
        void sendSome(int max) {
            if (max <= 0) return;
            if (confirm) {
                long now = System.currentTimeMillis();
                if (inFlight == null) {
                    List<ChunkRecord> batch = new ArrayList<>();
                    int dimension = 0;
                    for (TransferChunk next : ready) {
                        if (batch.size() >= max || !batch.isEmpty() && next.dimension != dimension) break;
                        dimension = next.dimension;
                        batch.add(next.record);
                    }
                    if (batch.isEmpty()) return;
                    inFlight = new ShareNetwork.Chunks(dimension, batch, true).transfer(++serial, 0, 0);
                    retryAt = 0;
                }
                if (now >= retryAt) {
                    ShareNetwork.sendToServer(inFlight);
                    retryAt = now + 10000;
                }
                return;
            }
            List<ChunkRecord> part = new ArrayList<>();
            int dimensionId = 0;
            while (part.size() < max) {
                TransferChunk next = ready.peek();
                if (next == null || !part.isEmpty() && next.dimension != dimensionId) {
                    break;
                }
                ready.poll();
                dimensionId = next.dimension;
                part.add(next.record);
            }
            if (!part.isEmpty()) {
                ShareNetwork.sendToServer(new ShareNetwork.Chunks(dimensionId, part, true));
            }
        }
    }
}
