package WayFarMap.share;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.common.DimensionManager;

import WayFarMap.Config;
import WayFarMap.Log;
import WayFarMap.Perf;
import WayFarMap.io.SafeFile;
import WayFarMap.io.WorldIdentity;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;

/**
 * Server side of the team map: every ServerUtilities team gets a shared map. Clients with the mod upload the chunks
 * they map, and on joining a team (or the server, while in one) the whole map they already had; the server keeps
 * the most recently mapped version of each chunk per team, passes new chunks on to all online teammates (whatever
 * dimension they are in), and when a player joins sends everything the team got since that player last synced, in
 * every dimension: the player's own first, nearest regions first. So the maps of a team merge, newer chunks winning,
 * and every dimension the team explored can be looked at right away.
 * <p>
 * Stored in {@code <world>/wayfarmap/teams/<team>/dim<id>/<surface|caveN>/r.X.Z.bin}, one file per 32x32 chunks.
 * <p>
 * The waypoints teammates share with each other go through here too, to {@link TeamWaypointServer}.
 */
public final class TeamMapServer {

    public static final TeamMapServer INSTANCE = new TeamMapServer();

    private static final int REGION_SHIFT = 5;
    private static final int FILE_MAGIC = 0x57464D54;
    private static final int FILE_VERSION = 3;
    /** Upload sanity limits: chunks must be near the uploader, and not too many per second. */
    private static final int MAX_UPLOAD_DISTANCE = 96;
    private static final int MAX_UPLOADS_PER_SECOND = 400;
    /** Messages of teammates' chunks sent per player per tick while catching up. */
    private static final int SYNC_MESSAGES_PER_TICK = 1;
    private static final long SAVE_INTERVAL_MS = 30_000, IDLE_UNLOAD_MS = 120_000;

    private static Boolean active;

    /**
     * Region files are written here, not on the server thread: a save of many changed regions (a teammate uploading
     * a big map) would otherwise lag the server. One thread, so writes of the same file never overlap.
     */
    static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "WayFarMap team map saver");
        thread.setDaemon(true);
        return thread;
    });

    /** Team maps are shared only where ServerUtilities (teams) is installed. */
    public static boolean isActive() {
        if (active == null) {
            active = Loader.isModLoaded("serverutilities");
        }
        return active;
    }

    private final Queue<ServerRequest<EntityPlayerMP, IMessage>> inbox = new ConcurrentLinkedQueue<>();
    /** Players whose client has the mod (said hello). */
    private final Set<UUID> capable = new HashSet<>();
    /** Those of them whose client knows team waypoints. */
    private final Set<UUID> waypointCapable = new HashSet<>();
    private final TeamWaypointServer waypoints = new TeamWaypointServer(this);
    private final Map<String, TeamStore> teams = new HashMap<>();
    private final Map<UUID, Sync> syncs = new HashMap<>();
    private final Map<UUID, int[]> uploadBudget = new HashMap<>();
    /** When the upload budgets were last reset: every real second, whatever the server's tick rate. */
    private long budgetReset;
    /** The team each capable player was last told about, to notice joining, creating or leaving one. */
    private final Map<UUID, String> knownTeams = new HashMap<>();
    private Merge merge;
    private File root;
    private UUID worldId;
    private final Set<UUID> modern = new HashSet<>();
    private final Map<UUID, UUID> maps = new HashMap<>();
    private final Map<UUID, MapTransfer> lastUpload = new HashMap<>();
    private final Map<UUID, Long> offsets = new HashMap<>();
    private long serial;
    private long lastSave;
    private int tick;

    private TeamMapServer() {}

    /** From the network thread: queued for the server thread. */
    static void receive(EntityPlayerMP player, IMessage message) {
        if (player != null && (isActive() || message instanceof ShareNetwork.Hello
            && ((ShareNetwork.Hello) message).protocol >= ShareNetwork.MAP_SYNC_PROTOCOL)) {
            INSTANCE.inbox.add(new ServerRequest<>(player, message));
        }
    }

    // ---------------------------------------------------------------- events

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        long perf = Perf.start();
        try {
            serverTick(event);
        } catch (Exception e) {
            Log.LOGGER.warn("Team map tick failed", e);
        } finally {
            Perf.end(Perf.Part.TEAM_MAP, perf);
        }
    }

    private void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        tick++;
        long now = System.currentTimeMillis();
        if (now - budgetReset >= 1000) {
            // By the clock: on a lagging server 20 ticks take longer, and clients would lose chunks to the limit.
            budgetReset = now;
            uploadBudget.clear();
        }
        if (isActive() && tick % 12000 == 0) waypoints.checkOwners();
        if (isActive() && tick % 100 == 0) {
            checkTeams();
        }
        if (isActive() && tick % 10 == 0) {
            sendTeammates();
        }
        ServerRequest<EntityPlayerMP, IMessage> entry;
        while ((entry = inbox.poll()) != null) {
            EntityPlayerMP player = entry.sender;
            if (!isOnline(player)) {
                // Came after the player left (or from the world before a restart): handled, it would add them back
                // as online, keeping the old player and its world.
                continue;
            }
            try {
                if (entry.message instanceof ShareNetwork.Hello) {
                    onHello(player, (ShareNetwork.Hello) entry.message);
                } else if (entry.message instanceof MapTransfer) {
                    onTransfer(player, (MapTransfer) entry.message);
                } else if (entry.message instanceof ShareNetwork.Waypoints) {
                    String team = knownTeams.get(player.getUniqueID());
                    if (team != null && !team.isEmpty() && waypointCapable.contains(player.getUniqueID())) {
                        waypoints.receive(player, team, (ShareNetwork.Waypoints) entry.message);
                    }
                } else if (entry.message instanceof ShareNetwork.Chunks) {
                    onUpload(player, (ShareNetwork.Chunks) entry.message);
                }
            } catch (Exception e) {
                Log.LOGGER.warn("Team map: could not handle a message from " + player.getCommandSenderName(), e);
            }
        }
        if (merge != null) {
            try {
                if (merge.step()) merge = null;
            } catch (RuntimeException e) {
                Log.LOGGER.warn("Team map merge paused until next restart", e);
                merge = null;
            }
        }
        for (Sync sync : new ArrayList<>(syncs.values())) {
            try {
                sync.step();
            } catch (Exception e) {
                Log.LOGGER.warn("Team map: sync failed for " + sync.id, e);
                syncs.remove(sync.id);
            }
        }
        if (now - lastSave >= SAVE_INTERVAL_MS) {
            lastSave = now;
            for (TeamStore store : teams.values()) {
                store.save(false);
                store.unloadIdle(now);
            }
            waypoints.save();
        }
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.player instanceof EntityPlayerMP)) {
            return;
        }
        UUID id = event.player.getUniqueID();
        finishSync(id);
        modern.remove(id);
        maps.remove(id);
        offsets.remove(id);
        lastUpload.remove(id);
        capable.remove(id);
        waypointCapable.remove(id);
        uploadBudget.remove(id);
        knownTeams.remove(id);
        toldAlone.remove(id);
    }

    /** Saves everything and forgets the world (server stopping). */
    public void stop() {
        RequestLimits.clear();
        merge = null;
        for (Sync sync : new ArrayList<>(syncs.values())) {
            finishSync(sync.id);
        }
        for (TeamStore store : teams.values()) {
            store.save(true);
        }
        // Wait for the writes, so the files are complete even if the server exits right after.
        Future<?> done = WRITER.submit(() -> {});
        try {
            done.get(60, TimeUnit.SECONDS);
        } catch (Exception e) {
            Log.LOGGER.warn("Team map: saving took too long", e);
        }
        waypoints.stop();
        teams.clear();
        syncs.clear();
        worldId = null;
        modern.clear();
        maps.clear();
        offsets.clear();
        lastUpload.clear();
        capable.clear();
        waypointCapable.clear();
        knownTeams.clear();
        uploadBudget.clear();
        toldAlone.clear();
        inbox.clear();
        root = null;
    }

    /** Whether this very player object is one of the server's online players now. */
    static boolean isOnline(EntityPlayerMP player) {
        MinecraftServer server = MinecraftServer.getServer();
        return player != null && server != null
            && server.getConfigurationManager() != null
            && server.getConfigurationManager().playerEntityList.contains(player);
    }

    /** The online player with the id, null if none. */
    private static EntityPlayerMP online(UUID id) {
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null || server.getConfigurationManager() == null) {
            return null;
        }
        for (Object o : server.getConfigurationManager().playerEntityList) {
            EntityPlayerMP player = (EntityPlayerMP) o;
            if (player.getUniqueID()
                .equals(id)) {
                return player;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- messages

    private void onHello(EntityPlayerMP player, ShareNetwork.Hello hello) {
        if (hello.protocol >= ShareNetwork.MAP_SYNC_PROTOCOL) {
            if (worldId == null) {
                worldId = WorldIdentity
                    .readOrCreate(new File(DimensionManager.getCurrentSaveRootDirectory(), "wayfarmap/world-id.txt"));
            }
            if (worldId != null) modern.add(player.getUniqueID());
        }
        if (!isActive()) {
            respond(player, null, null);
            return;
        }
        capable.add(player.getUniqueID());
        if (hello.protocol >= ShareNetwork.WAYPOINTS_PROTOCOL) {
            waypointCapable.add(player.getUniqueID());
        }
        String team = SuTeams.teamId(player);
        knownTeams.put(player.getUniqueID(), team == null ? "" : team);
        // The client learns its team (for waypoints) and the map it shares: with one it starts uploading the map it
        // already has.
        respond(player, team, mapGroup(player));
        startSync(player);
        sendWaypoints(player, team);
    }

    private void respond(EntityPlayerMP player, String team, String group) {
        ShareNetwork.Hello reply = new ShareNetwork.Hello(team, group);
        if (modern.contains(player.getUniqueID())) {
            reply.worldId = worldId;
            reply.clock = System.currentTimeMillis();
            reply.dailyLimit = Config.dailyBackfillChunks.get();
            reply.radiusLimit = Config.maxChunkloadRadius.get();
        } else {
            reply.protocol = Math.min(5, ShareNetwork.PROTOCOL);
        }
        ShareNetwork.sendTo(reply, player);
    }

    boolean modern(UUID id) {
        return modern.contains(id);
    }

    private void sendWaypoints(EntityPlayerMP player, String team) {
        if (team != null && waypointCapable.contains(player.getUniqueID())) {
            waypoints.sendAll(player, team);
        }
    }

    /** To the online members of a team whose client knows team waypoints, but for one of them. */
    void sendToTeam(String teamId, UUID except, IMessage message) {
        for (Object o : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            EntityPlayerMP player = (EntityPlayerMP) o;
            UUID id = player.getUniqueID();
            if (!id.equals(except) && waypointCapable.contains(id) && teamId.equals(knownTeams.get(id))) {
                ShareNetwork.sendTo(message, player);
            }
        }
    }

    File teamDirectory(String teamId) {
        if (root == null) {
            root = new File(DimensionManager.getCurrentSaveRootDirectory(), "wayfarmap/teams");
        }
        return new File(root, teamId);
    }

    /** Players last told they have no teammates online, so the empty list isn't sent again and again. */
    private final Set<UUID> toldAlone = new HashSet<>();

    /** Tells every player with the mod where their online teammates are, in any dimension. */
    private void sendTeammates() {
        for (Object o : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            EntityPlayerMP player = (EntityPlayerMP) o;
            UUID id = player.getUniqueID();
            if (!capable.contains(id)) {
                continue;
            }
            ShareNetwork.Teammates message = new ShareNetwork.Teammates();
            for (EntityPlayerMP mate : SuTeams.onlineTeammates(player)) {
                if (mate == player) {
                    continue;
                }
                ShareNetwork.Teammates.Mate entry = new ShareNetwork.Teammates.Mate();
                entry.id = mate.getUniqueID();
                entry.name = mate.getCommandSenderName();
                entry.dimension = mate.dimension;
                entry.x = mate.posX;
                entry.y = mate.posY;
                entry.z = mate.posZ;
                entry.yaw = mate.rotationYaw;
                message.mates.add(entry);
            }
            if (message.mates.isEmpty()) {
                if (!toldAlone.add(id)) {
                    continue;
                }
            } else {
                toldAlone.remove(id);
            }
            ShareNetwork.sendTo(message, player);
        }
    }

    /** A player who created, joined or left a team gets the new team's map, and uploads theirs to it. */
    private void checkTeams() {
        for (Object o : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            EntityPlayerMP player = (EntityPlayerMP) o;
            UUID id = player.getUniqueID();
            if (!capable.contains(id)) {
                continue;
            }
            String team = SuTeams.teamId(player);
            String current = team == null ? "" : team;
            String old = knownTeams.get(id);
            if (!current.equals(old)) {
                knownTeams.put(id, current);
                lastUpload.remove(id);
                finishSync(id);
                if (old != null && !old.isEmpty()) {
                    // What the player shared stays with the player, not with the team left.
                    waypoints.removeOwner(old, id);
                }
                respond(player, team, mapGroup(player));
                startSync(player);
                sendWaypoints(player, team);
            }
        }
    }

    /** The map everyone shares when the server says so ({@link Config#shareMapWithEveryone}). */
    static final String EVERYONE = "everyone";

    /** Whose map the player's goes into: the team's, or everyone's; null to none (no team). Not for waypoints. */
    private static String mapGroup(EntityPlayerMP player) {
        return Config.shareMapWithEveryone.get() ? EVERYONE : SuTeams.teamId(player);
    }

    /** The online players who share the player's map (the player too): the team, or everyone. */
    private static List<EntityPlayerMP> mapSharers(EntityPlayerMP player) {
        if (!Config.shareMapWithEveryone.get()) {
            return SuTeams.onlineTeammates(player);
        }
        List<EntityPlayerMP> all = new ArrayList<>();
        for (Object o : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            all.add((EntityPlayerMP) o);
        }
        return all;
    }

    private void uploadResult(EntityPlayerMP player, ShareNetwork.Chunks message, int accepted, long retry) {
        if (!message.extended || !message.backfill) return;
        MapTransfer result = new MapTransfer(
            MapTransfer.UPLOAD_RESULT,
            message.dimension,
            message.serial,
            retry,
            accepted);
        if (accepted > 0) lastUpload.put(player.getUniqueID(), result);
        ShareNetwork.sendTo(result, player);
    }

    private void onUpload(EntityPlayerMP player, ShareNetwork.Chunks message) {
        UUID id = player.getUniqueID();
        if (!capable.contains(id) || !isActive() || message.extended != modern.contains(id)) return;
        if (message.extended && !maps.containsKey(id)) return;
        String teamId = mapGroup(player);
        // Chunks just mapped must be in the player's dimension; the map a player already had can be anywhere.
        if (teamId == null || !message.backfill && message.dimension != player.dimension) {
            return;
        }
        if (message.backfill && !net.minecraftforge.common.DimensionManager.isDimensionRegistered(message.dimension)) {
            uploadResult(player, message, 0, -1);
            return;
        }
        int[] budget = uploadBudget.computeIfAbsent(id, k -> new int[1]);
        RequestLimits limits = RequestLimits.forConnection(player.playerNetServerHandler);
        if (!limits.allowUpload(message.packedSize())) {
            uploadResult(player, message, 0, 1000);
            return;
        }
        MapTransfer previous = lastUpload.get(id);
        if (message.backfill && previous != null
            && previous.serial == message.serial
            && previous.dimension == message.dimension) {
            ShareNetwork.sendTo(previous, player);
            return;
        }
        if (!message.unpack()) {
            if (limits.badUpload()) {
                Log.LOGGER.warn("Ignoring malformed team map uploads from {} until reconnect", id);
            }
            return;
        }
        int playerChunkX = (int) Math.floor(player.posX) >> 4, playerChunkZ = (int) Math.floor(player.posZ) >> 4;
        long now = System.currentTimeMillis();
        int size = message.records.size();
        if (size > ShareNetwork.MAX_UPLOAD_RECORDS) return;
        if (size > MAX_UPLOADS_PER_SECOND - budget[0]) {
            uploadResult(player, message, 0, 1000);
            return;
        }
        budget[0] += size;
        for (ChunkRecord record : message.records) {
            if (!RequestLimits.withinBorder(record.chunkX, record.chunkZ)) {
                uploadResult(player, message, 0, -1);
                return;
            }
        }
        if (message.backfill && !RequestLimits.backfill(id, Config.dailyBackfillChunks.get(), now, size)) {
            uploadResult(player, message, 0, 60000);
            return;
        }
        TeamStore store = store(teamId);
        if (message.backfill && message.extended) {
            for (ChunkRecord record : message.records) {
                if (!store.canStore(message.dimension, record)) {
                    uploadResult(player, message, 0, -1);
                    return;
                }
            }
        }
        List<ChunkRecord> accepted = new ArrayList<>();
        for (ChunkRecord record : message.records) {
            if (!message.backfill && (Math.abs(record.chunkX - playerChunkX) > MAX_UPLOAD_DISTANCE
                || Math.abs(record.chunkZ - playerChunkZ) > MAX_UPLOAD_DISTANCE)) {
                continue;
            }
            // The client's time of mapping it (clocks may differ a little; never in the future).
            record.translate(offsets.getOrDefault(id, 0L), now);
            if (store.put(message.dimension, record, id)) {
                accepted.add(record);
            }
        }
        uploadResult(player, message, size, 0);
        if (accepted.isEmpty()) {
            return;
        }
        // Teammates get it right away, wherever they are: their client files it under its dimension. The messages
        // are made once for all of them (each is compressed only once).
        ShareNetwork.Chunks legacy = null, extended = null;
        for (EntityPlayerMP mate : mapSharers(player)) {
            if (mate == player || !capable.contains(mate.getUniqueID())) continue;
            if (modern.contains(mate.getUniqueID())) {
                if (!maps.containsKey(mate.getUniqueID())) continue;
                if (extended == null) extended = new ShareNetwork.Chunks(message.dimension, accepted).transfer(0, 0, 0);
                ShareNetwork.sendTo(extended, mate);
            } else {
                if (legacy == null) legacy = new ShareNetwork.Chunks(message.dimension, accepted);
                ShareNetwork.sendTo(legacy, mate);
            }
        }
    }

    // ---------------------------------------------------------------- catching up

    private void onTransfer(EntityPlayerMP player, MapTransfer message) {
        UUID id = player.getUniqueID();
        if (!modern.contains(id) || !capable.contains(id)) return;
        if (message.kind == MapTransfer.READY) {
            if (maps.containsKey(id) && !maps.get(id)
                .equals(message.mapId)) return;
            offsets.put(id, ChunkRecord.clockOffset(System.currentTimeMillis(), message.stamp));
            maps.put(id, message.mapId);
            ShareNetwork.sendTo(MapTransfer.ready(message.mapId), player);
            startSync(player);
        } else if (message.kind == MapTransfer.STORED) {
            Sync sync = syncs.get(id);
            if (sync != null && sync.waiting
                && sync.round == message.serial
                && sync.dimension == message.dimension
                && sync.started == message.stamp
                && sync.parts == message.count) {
                sync.store.setLastSync(sync.progressId, sync.dimension, sync.started);
                sync.nextDimension();
            }
        }
    }

    private void startSync(EntityPlayerMP player) {
        UUID id = player.getUniqueID();
        if (modern.contains(id) && !maps.containsKey(id)) return;
        String teamId = mapGroup(player);
        if (teamId == null) {
            return;
        }
        syncs.put(player.getUniqueID(), new Sync(player, store(teamId)));
    }

    /**
     * Remembers how far the player got, so next time only newer chunks are sent. Dimensions caught up on were kept
     * current by live updates until now; the others keep what they had.
     */
    private void finishSync(UUID id) {
        Sync sync = syncs.remove(id);
        if (sync != null && !sync.confirm) {
            long now = System.currentTimeMillis();
            for (int dimension : sync.completed) {
                sync.store.setLastSync(id, dimension, now);
            }
        }
    }

    /**
     * Sends a player everything the team got since the player's last sync, in every dimension the team mapped: the
     * player's own dimension first (nearest regions first), then the others, so they can be looked at on the world
     * map without going there.
     */
    private final class Sync {

        final UUID id, progressId;
        final boolean confirm;
        boolean waiting;
        int parts;
        long round, sentAt;
        /**
         * The player now: looked up again each step, since dying or changing dimension makes a new one (the old one
         * kept its world loaded in memory as long as the player stayed). Null once caught up.
         */
        EntityPlayerMP player;
        final TeamStore store;
        final ArrayDeque<Integer> dimensions = new ArrayDeque<>();
        final List<Integer> completed = new ArrayList<>();
        final ArrayDeque<RegionKey> regions = new ArrayDeque<>();
        final ArrayDeque<ChunkRecord> pending = new ArrayDeque<>();
        int dimension;
        long since, started;
        boolean done, incomplete, initialized;
        CompletableFuture<SafeFile.Loaded<StoredRegion>> loading;

        Sync(EntityPlayerMP player, TeamStore store) {
            this.id = player.getUniqueID();
            confirm = modern.contains(id);
            progressId = confirm
                ? UUID.nameUUIDFromBytes((id + "/" + maps.get(id)).getBytes(java.nio.charset.StandardCharsets.US_ASCII))
                : id;
            this.player = player;
            this.store = store;
        }

        private void initialize() {
            initialized = true;
            dimensions.add(player.dimension);
            for (int other : store.dimensions()) {
                if (other != player.dimension) {
                    dimensions.add(other);
                }
            }
            nextDimension();
        }

        private void nextDimension() {
            if (dimensions.isEmpty()) {
                done = true;
                player = null;
                return;
            }
            dimension = dimensions.poll();
            incomplete = false;
            waiting = false;
            parts = 0;
            round = ++serial;
            since = store.lastSync(progressId, dimension);
            started = confirm ? store.stamp() : System.currentTimeMillis();
            List<RegionKey> keys = store.regionsNewerThan(dimension, since);
            final int rx = (int) Math.floor(player.posX) >> (4 + REGION_SHIFT);
            final int rz = (int) Math.floor(player.posZ) >> (4 + REGION_SHIFT);
            // Nearest first, the surface before the caves.
            Collections.sort(
                keys,
                (a, b) -> Integer.compare(
                    Math.max(Math.abs(a.rx - rx), Math.abs(a.rz - rz)) * 2 + (a.layer < 0 ? 0 : 1),
                    Math.max(Math.abs(b.rx - rx), Math.abs(b.rz - rz)) * 2 + (b.layer < 0 ? 0 : 1)));
            regions.addAll(keys);
        }

        void step() {
            if (done) {
                return;
            }
            player = online(id);
            if (player == null || player.playerNetServerHandler == null) {
                syncs.remove(id);
                player = null;
                return;
            }
            if (merge != null && merge.shared == store) return;
            if (!initialized) initialize();
            if (waiting) {
                if (System.currentTimeMillis() - sentAt > 120_000L) {
                    dimensions.addFirst(dimension);
                    nextDimension();
                }
                return;
            }
            if (!regions.isEmpty()) {
                RegionKey key = regions.peek();
                StoredRegion region = store.loaded.get(key);
                if (region == null && loading == null) {
                    File file = store.file(key);
                    loading = CompletableFuture.supplyAsync(() -> TeamStore.read(file), WRITER);
                }
                boolean ready = region != null || loading.isDone();
                if (ready && pending.size() < ShareNetwork.MAX_RECORDS * SYNC_MESSAGES_PER_TICK) {
                    regions.poll();
                    if (region == null) {
                        SafeFile.Loaded<StoredRegion> result = loading.join();
                        if (result.state != SafeFile.State.OK) incomplete = true;
                        region = result.value;
                        if (region != null && region.dirty) store.loaded.put(key, region);
                    }
                    loading = null;
                    if (region != null) {
                        for (StoredChunk chunk : region.chunks.values()) {
                            if (chunk.received > since && (confirm || !id.equals(chunk.author)))
                                pending.add(chunk.record);
                        }
                    }
                }
            }
            for (int i = 0; i < SYNC_MESSAGES_PER_TICK && !pending.isEmpty(); i++) {
                List<ChunkRecord> part = new ArrayList<>();
                while (part.size() < (confirm ? ChunkCodec.EXTENDED_RECORDS : ShareNetwork.MAX_RECORDS)
                    && !pending.isEmpty()) {
                    part.add(pending.poll());
                }
                ShareNetwork.Chunks message = new ShareNetwork.Chunks(dimension, part);
                if (confirm) message.transfer(round, parts++, started);
                ShareNetwork.sendTo(message, player);
            }
            if (regions.isEmpty() && pending.isEmpty()) {
                if (confirm && !incomplete && parts > 0) {
                    waiting = true;
                    sentAt = System.currentTimeMillis();
                    ShareNetwork
                        .sendTo(new MapTransfer(MapTransfer.CHECKPOINT, dimension, round, started, parts), player);
                    return;
                }
                if (!confirm && !incomplete) {
                    store.setLastSync(player.getUniqueID(), dimension, started);
                    completed.add(dimension);
                }
                nextDimension();
            }
        }
    }

    // ---------------------------------------------------------------- storage

    private TeamStore store(String teamId) {
        TeamStore store = teams.get(teamId);
        if (store == null) {
            store = new TeamStore(teamDirectory(teamId));
            teams.put(teamId, store);
            if (EVERYONE.equals(teamId) && Config.mergeTeamMapsIntoShared.get()) {
                merge = new Merge(store);
            }
        }
        return store;
    }

    /** One source and one destination at a time. Only the server tick touches the live store. */
    private static final class Merge {

        final TeamStore shared;
        TeamMerge cursor;
        TeamMerge.Entry entry;
        RegionKey key;
        StoredRegion source, destination;
        CompletableFuture<Boolean> loading;
        CompletableFuture<Void> saving;

        Merge(TeamStore shared) {
            this.shared = shared;
            loading = CompletableFuture.supplyAsync(this::load, WRITER);
        }

        private boolean load() {
            try {
                if (cursor == null) cursor = new TeamMerge(shared.dir);
                entry = cursor.next();
                if (entry == null) return false;
                key = new RegionKey(entry.dimension, entry.layer, entry.x, entry.z);
                SafeFile.Loaded<StoredRegion> from = TeamStore.read(entry.file, false);
                if (from.state != SafeFile.State.OK) throw new IOException("Cannot merge " + entry.file);
                source = from.value;
                File file = shared.file(key);
                SafeFile.Loaded<StoredRegion> to = TeamStore.read(file, false);
                if (to.state != SafeFile.State.OK && to.state != SafeFile.State.MISSING) {
                    throw new IOException("Cannot update " + file);
                }
                destination = to.value == null ? new StoredRegion() : to.value;
                return true;
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        }

        boolean step() {
            if (saving != null) {
                if (!saving.isDone()) return false;
                saving.join();
                if (!destination.dirty && !destination.failed && destination.writing.get() == 0) {
                    shared.loaded.remove(key, destination);
                }
                source = destination = null;
                saving = null;
                loading = CompletableFuture.supplyAsync(this::load, WRITER);
                return false;
            }
            if (!loading.isDone()) return false;
            if (!loading.join()) return true;
            StoredRegion current = shared.loaded.putIfAbsent(key, destination);
            if (current != null) destination = current;
            if (destination.noSave) throw new IllegalStateException("Read-only shared region");
            for (Map.Entry<Integer, StoredChunk> item : source.chunks.entrySet()) {
                long now = shared.stamp();
                StoredChunk mine = destination.chunks.get(item.getKey());
                StoredChunk theirs = item.getValue();
                if (mine == null || mine.record.time < theirs.record.time) {
                    if (mine != null) theirs.record.fillGaps(mine.record);
                    destination.chunks.put(item.getKey(), new StoredChunk(theirs.record, theirs.author, now));
                    destination.newest = Math.max(destination.newest, now);
                }
            }
            Map<RegionKey, Long> index = shared.index.get(key.dimension);
            if (index != null) index.put(key, destination.newest);
            List<StoredChunk> snapshot = new ArrayList<>(destination.chunks.values());
            long newest = destination.newest;
            File file = shared.file(key);
            destination.dirty = false;
            destination.writing.incrementAndGet();
            saving = CompletableFuture.runAsync(() -> {
                try {
                    TeamStore.write(file, newest, snapshot);
                    cursor.commit(entry);
                } catch (IOException | RuntimeException e) {
                    destination.failed = true;
                    throw new java.util.concurrent.CompletionException(e);
                } finally {
                    destination.writing.decrementAndGet();
                }
            }, WRITER);
            return false;
        }
    }

    private static final class RegionKey {

        final int dimension, layer, rx, rz;

        RegionKey(int dimension, int layer, int rx, int rz) {
            this.dimension = dimension;
            this.layer = layer;
            this.rx = rx;
            this.rz = rz;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof RegionKey)) {
                return false;
            }
            RegionKey k = (RegionKey) o;
            return k.dimension == dimension && k.layer == layer && k.rx == rx && k.rz == rz;
        }

        @Override
        public int hashCode() {
            return ((dimension * 31 + layer) * 31 + rx) * 31 + rz;
        }

        String layerFolder() {
            return layer < 0 ? "surface" : "cave" + layer;
        }
    }

    private static final class StoredChunk {

        final ChunkRecord record;
        final UUID author;
        /**
         * When the server got it. Catching up goes by this, not by when it was mapped: an old map uploaded today
         * is news for a player who synced yesterday.
         */
        final long received;

        StoredChunk(ChunkRecord record, UUID author, long received) {
            this.record = record;
            this.author = author;
            this.received = received;
        }
    }

    private static final class StoredRegion {

        final Map<Integer, StoredChunk> chunks = new HashMap<>();
        long newest;
        boolean noSave;
        boolean dirty;
        long lastUse;
        /** Writes queued or running (changed by the writer thread too), and whether the last one failed. */
        final AtomicInteger writing = new AtomicInteger();
        volatile boolean failed;
    }

    /** One team's map on disk, with its regions loaded on demand. */
    private static final class TeamStore {

        final File dir;
        final Map<RegionKey, StoredRegion> loaded = new HashMap<>();
        /** Newest chunk time of every region file, per dimension, read when first needed. */
        final Map<Integer, Map<RegionKey, Long>> index = new HashMap<>();
        NBTTagCompound lastSyncs;
        boolean lastSyncsDirty;

        TeamStore(File dir) {
            this.dir = dir;
        }

        File file(RegionKey key) {
            return new File(
                new File(new File(dir, "dim" + key.dimension), key.layerFolder()),
                "r." + key.rx + "." + key.rz + ".bin");
        }

        boolean canStore(int dimension, ChunkRecord record) {
            return !region(
                new RegionKey(dimension, record.layer, record.chunkX >> REGION_SHIFT, record.chunkZ >> REGION_SHIFT),
                true).noSave;
        }

        /** Keeps the chunk if it is newer than the team's version; returns whether it did. */
        boolean put(int dimension, ChunkRecord record, UUID author) {
            RegionKey key = new RegionKey(
                dimension,
                record.layer,
                record.chunkX >> REGION_SHIFT,
                record.chunkZ >> REGION_SHIFT);
            StoredRegion region = region(key, true);
            if (region.noSave) return false;
            int index = (record.chunkX & 31) | (record.chunkZ & 31) << REGION_SHIFT;
            StoredChunk existing = region.chunks.get(index);
            if (existing != null && existing.record.time >= record.time) {
                return false;
            }
            if (existing != null) record.fillGaps(existing.record);
            long received = stamp();
            region.chunks.put(index, new StoredChunk(record, author, received));
            region.newest = Math.max(region.newest, received);
            region.dirty = true;
            index(dimension).put(key, region.newest);
            return true;
        }

        StoredRegion region(RegionKey key, boolean create) {
            StoredRegion region = loaded.get(key);
            if (region == null) {
                SafeFile.Loaded<StoredRegion> result = read(file(key));
                region = result.value;
                if (!result.writable()) {
                    if (!create) return null;
                    region = new StoredRegion();
                    region.noSave = true;
                    return region;
                }
                if (region == null) {
                    if (!create) {
                        return null;
                    }
                    region = new StoredRegion();
                }
                loaded.put(key, region);
            }
            region.lastUse = System.currentTimeMillis();
            return region;
        }

        Map<RegionKey, Long> index(int dimension) {
            Map<RegionKey, Long> regions = index.get(dimension);
            if (regions == null) {
                regions = new HashMap<>();
                File[] layers = new File(dir, "dim" + dimension).listFiles();
                if (layers != null) {
                    for (File layerDir : layers) {
                        String name = layerDir.getName();
                        int layer;
                        if (name.equals("surface")) {
                            layer = -1;
                        } else if (name.startsWith("cave")) {
                            try {
                                layer = Integer.parseInt(name.substring(4));
                            } catch (NumberFormatException e) {
                                continue;
                            }
                        } else {
                            continue;
                        }
                        File[] files = layerDir.listFiles();
                        if (files == null) {
                            continue;
                        }
                        for (File file : files) {
                            String[] parts = file.getName()
                                .split("\\.");
                            if (parts.length != 4 || !parts[0].equals("r") || !parts[3].equals("bin")) {
                                continue;
                            }
                            try {
                                RegionKey key = new RegionKey(
                                    dimension,
                                    layer,
                                    Integer.parseInt(parts[1]),
                                    Integer.parseInt(parts[2]));
                                try {
                                    regions.put(key, readNewest(file));
                                } catch (IOException e) {
                                    // Request a guarded read instead of silently advancing the sync past this region.
                                    regions.put(key, Long.MAX_VALUE);
                                    Log.LOGGER.warn("Team map: could not read header " + file, e);
                                }
                            } catch (NumberFormatException e) {
                                // Not a region file.
                            }
                        }
                    }
                }
                index.put(dimension, regions);
            }
            return regions;
        }

        /** Every dimension the team has a map of. */
        List<Integer> dimensions() {
            List<Integer> result = new ArrayList<>(index.keySet());
            File[] dirs = dir.listFiles(
                file -> file.isDirectory() && file.getName()
                    .matches("dim-?\\d+"));
            if (dirs != null) {
                for (File dimensionDir : dirs) {
                    int id = Integer.parseInt(
                        dimensionDir.getName()
                            .substring(3));
                    if (!result.contains(id)) {
                        result.add(id);
                    }
                }
            }
            return result;
        }

        List<RegionKey> regionsNewerThan(int dimension, long since) {
            List<RegionKey> keys = new ArrayList<>();
            for (Map.Entry<RegionKey, Long> entry : index(dimension).entrySet()) {
                if (entry.getValue() > since) {
                    keys.add(entry.getKey());
                }
            }
            return keys;
        }

        long stamp() {
            NBTTagCompound syncs = lastSyncs();
            long next = Math.max(System.currentTimeMillis(), syncs.getLong("stamp") + 1);
            syncs.setLong("stamp", next);
            lastSyncsDirty = true;
            return next;
        }

        long lastSync(UUID player, int dimension) {
            NBTTagCompound players = lastSyncs();
            return players.getCompoundTag(player.toString())
                .getLong("dim" + dimension);
        }

        void setLastSync(UUID player, int dimension, long time) {
            NBTTagCompound players = lastSyncs();
            NBTTagCompound tag = players.getCompoundTag(player.toString());
            tag.setLong("dim" + dimension, time);
            players.setTag(player.toString(), tag);
            lastSyncsDirty = true;
        }

        NBTTagCompound lastSyncs() {
            if (lastSyncs == null) {
                File file = new File(dir, "players.dat");
                try {
                    lastSyncs = file.isFile() ? CompressedStreamTools.read(file) : null;
                } catch (IOException e) {
                    Log.LOGGER.warn("Team map: could not read " + file, e);
                }
                if (lastSyncs == null) {
                    lastSyncs = new NBTTagCompound();
                }
            }
            return lastSyncs;
        }

        void save(boolean all) {
            for (Map.Entry<RegionKey, StoredRegion> entry : loaded.entrySet()) {
                StoredRegion region = entry.getValue();
                if (!region.noSave && (region.dirty || region.failed)) {
                    // The chunks are never changed once stored, so a copy of the map is enough.
                    List<StoredChunk> chunks = new ArrayList<>(region.chunks.values());
                    long newest = region.newest;
                    File file = file(entry.getKey());
                    region.dirty = false;
                    region.failed = false;
                    region.writing.incrementAndGet();
                    WRITER.execute(() -> {
                        try {
                            write(file, newest, chunks);
                        } catch (IOException e) {
                            Log.LOGGER.warn("Team map: could not save " + file, e);
                            region.failed = true;
                        } finally {
                            region.writing.decrementAndGet();
                        }
                    });
                }
            }
            if (lastSyncsDirty && lastSyncs != null) {
                try {
                    dir.mkdirs();
                    SafeFile.replace(
                        new File(dir, "players.dat"),
                        out -> CompressedStreamTools.write(lastSyncs, new DataOutputStream(out)));
                    lastSyncsDirty = false;
                } catch (IOException e) {
                    Log.LOGGER.warn("Team map: could not save " + dir, e);
                }
            }
        }

        void unloadIdle(long now) {
            Iterator<StoredRegion> it = loaded.values()
                .iterator();
            while (it.hasNext()) {
                StoredRegion region = it.next();
                // Not while its file is being written: it would be read back half written or outdated.
                boolean saved = !region.dirty && !region.failed && region.writing.get() == 0;
                if (saved && now - region.lastUse > IDLE_UNLOAD_MS) {
                    it.remove();
                }
            }
        }

        /** Writer thread. */
        private static void write(File file, long newest, List<StoredChunk> chunks) throws IOException {
            SafeFile.replace(file, stream -> {
                try (DataOutputStream out = new DataOutputStream(
                    new BufferedOutputStream(new GZIPOutputStream(stream), 65536))) {
                    out.writeInt(FILE_MAGIC);
                    out.writeInt(FILE_VERSION);
                    out.writeLong(newest);
                    out.writeInt(chunks.size());
                    for (StoredChunk chunk : chunks) {
                        out.writeLong(chunk.author.getMostSignificantBits());
                        out.writeLong(chunk.author.getLeastSignificantBits());
                        out.writeLong(chunk.received);
                        chunk.record.write(out, true);
                    }
                }
            });
        }

        private static SafeFile.Loaded<StoredRegion> read(File file) {
            return read(file, true);
        }

        private static SafeFile.Loaded<StoredRegion> read(File file, boolean recover) {
            StoredRegion region = new StoredRegion();
            SafeFile.Reader<StoredRegion> reader = stream -> {
                try (DataInputStream in = new DataInputStream(
                    new BufferedInputStream(new GZIPInputStream(stream), 65536))) {
                    if (in.readInt() != FILE_MAGIC) throw new SafeFile.Damaged("Invalid team map header");
                    int version = in.readInt();
                    if (version > FILE_VERSION) throw new SafeFile.Newer(version);
                    if (version < 1) throw new SafeFile.Damaged("Invalid team map version");
                    region.newest = in.readLong();
                    int count = in.readInt();
                    if (count < 0 || count > 1024) throw new SafeFile.Damaged("Invalid team chunk count");
                    for (int i = 0; i < count; i++) {
                        UUID author = new UUID(in.readLong(), in.readLong());
                        long received = version >= 2 ? in.readLong() : 0;
                        ChunkRecord record = ChunkRecord.read(in, version >= 3);
                        long now = System.currentTimeMillis();
                        if (record.time > now + 300000L) record.time = now;
                        region.chunks.put(
                            (record.chunkX & 31) | (record.chunkZ & 31) << REGION_SHIFT,
                            new StoredChunk(record, author, version >= 2 ? received : record.time));
                    }
                    if (in.read() != -1) throw new SafeFile.Damaged("Trailing team map data");
                    return region;
                }
            };
            SafeFile.Loaded<StoredRegion> result = recover ? SafeFile.load(file, reader)
                : SafeFile.inspect(file, reader);
            if (result.state != SafeFile.State.DAMAGED || !recover) return result;
            region.dirty = !region.chunks.isEmpty();
            return new SafeFile.Loaded<>(result.state, region);
        }

        private static long readNewest(File file) throws IOException {
            try (DataInputStream in = new DataInputStream(new GZIPInputStream(new FileInputStream(file)))) {
                int version;
                if (in.readInt() != FILE_MAGIC || (version = in.readInt()) < 1 || version > FILE_VERSION) {
                    throw new IOException("Not a team map region");
                }
                return in.readLong();
            }
        }
    }
}
