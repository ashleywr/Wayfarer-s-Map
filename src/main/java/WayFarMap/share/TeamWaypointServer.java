package WayFarMap.share;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import net.minecraft.entity.player.EntityPlayerMP;

import WayFarMap.Log;
import WayFarMap.io.SafeFile;

/**
 * Waypoints the members of a team share with it, kept on the server so teammates who join later get them too. A
 * waypoint belongs to the player who shared it: that player's client is where it lives and is edited, and after
 * joining it tells which ones it shares, so the server only stores them and passes the changes on. The others can't
 * change it.
 * <p>
 * Stored in {@code <world>/wayfarmap/teams/<team>/waypoints.bin}. Server thread only; driven by
 * {@link TeamMapServer}.
 */
final class TeamWaypointServer {

    private static final int FILE_MAGIC = 0x57465750;
    private static final int MAX_PER_PLAYER = 512;

    private static final class Store {

        final File file;
        final Map<UUID, SharedWaypoint> waypoints = new LinkedHashMap<>();
        boolean dirty, readOnly;

        Store(File file) {
            this.file = file;
        }
    }

    private final TeamMapServer server;
    private final Map<String, Store> stores = new HashMap<>();

    TeamWaypointServer(TeamMapServer server) {
        this.server = server;
    }

    /** Everything the teammates share, for a player who joined the server or the team. */
    void sendAll(EntityPlayerMP player, String teamId) {
        UUID id = player.getUniqueID();
        ShareNetwork.Waypoints first = new ShareNetwork.Waypoints();
        first.full = true;
        List<SharedWaypoint> theirs = new ArrayList<>(), mine = new ArrayList<>();
        Store store = store(teamId);
        if (store.readOnly) return;
        for (SharedWaypoint waypoint : store.waypoints.values()) {
            if (!id.equals(waypoint.owner)) {
                first.ids.add(waypoint.id);
                theirs.add(waypoint);
            } else if (server.modern(id)) {
                mine.add(waypoint);
            }
        }
        for (ShareNetwork.Waypoints part : first.split(server.modern(id))) ShareNetwork.sendTo(part, player);
        for (ShareNetwork.Waypoints part : parts(new ArrayList<>(), mine)) {
            part.part = 0;
            part.own = true;
            part.last = true;
            ShareNetwork.sendTo(part, player);
        }
        for (ShareNetwork.Waypoints part : parts(new ArrayList<>(), theirs)) {
            ShareNetwork.sendTo(part, player);
        }
    }

    /** A player's own shared waypoints changed. */
    void receive(EntityPlayerMP player, String teamId, ShareNetwork.Waypoints message) {
        UUID owner = player.getUniqueID();
        Store store = store(teamId);
        if (store.readOnly) return;
        List<UUID> removed = new ArrayList<>();
        List<SharedWaypoint> changed = new ArrayList<>();
        // A joining client may have no local file. Only explicit deletions are authoritative.
        if (!message.full) {
            for (UUID id : message.ids) {
                SharedWaypoint waypoint = store.waypoints.get(id);
                if (waypoint != null && owner.equals(waypoint.owner)) {
                    store.waypoints.remove(id);
                    removed.add(id);
                }
            }
        }
        int owned = 0;
        for (SharedWaypoint waypoint : store.waypoints.values()) {
            if (owner.equals(waypoint.owner)) {
                owned++;
            }
        }
        boolean warned = false;
        for (SharedWaypoint put : message.puts) {
            SharedWaypoint existing = store.waypoints.get(put.id);
            if (existing != null && !owner.equals(existing.owner)) continue;
            if (existing == null && owned >= MAX_PER_PLAYER) {
                if (!warned) {
                    player.addChatMessage(
                        new net.minecraft.util.ChatComponentTranslation("wayfarmap.waypoint.limit", MAX_PER_PLAYER));
                    warned = true;
                }
                continue;
            }
            put.owner = owner;
            put.ownerName = player.getCommandSenderName();
            if (existing != null && existing.sameAs(put)) {
                continue;
            }
            if (existing == null) {
                owned++;
            }
            store.waypoints.put(put.id, put);
            changed.add(put);
        }
        // A retry after the periodic save confirms the deletion. A failed write keeps dirty set.
        if (server.modern(owner) && !store.dirty
            && !message.full
            && !message.ids.isEmpty()
            && removed.isEmpty()
            && changed.isEmpty()) {
            ShareNetwork.Waypoints receipt = new ShareNetwork.Waypoints();
            receipt.confirmed = true;
            for (UUID id : message.ids) if (!store.waypoints.containsKey(id)) receipt.ids.add(id);
            if (!receipt.ids.isEmpty()) {
                for (ShareNetwork.Waypoints part : receipt.split(true)) ShareNetwork.sendTo(part, player);
            }
        }
        if (removed.isEmpty() && changed.isEmpty()) {
            return;
        }
        store.dirty = true;
        for (ShareNetwork.Waypoints part : parts(removed, changed)) {
            server.sendToTeam(teamId, owner, part);
        }
    }

    /** The player is no longer in the team: what they shared with it is gone for the others. */
    void removeOwner(String teamId, UUID owner) {
        Store store = store(teamId);
        if (store.readOnly) return;
        List<UUID> removed = new ArrayList<>();
        Iterator<SharedWaypoint> it = store.waypoints.values()
            .iterator();
        while (it.hasNext()) {
            SharedWaypoint waypoint = it.next();
            if (owner.equals(waypoint.owner)) {
                it.remove();
                removed.add(waypoint.id);
            }
        }
        if (removed.isEmpty()) {
            return;
        }
        store.dirty = true;
        for (ShareNetwork.Waypoints part : parts(removed, new ArrayList<>())) {
            server.sendToTeam(teamId, owner, part);
        }
    }

    private static List<ShareNetwork.Waypoints> parts(List<UUID> removed, List<SharedWaypoint> changed) {
        List<ShareNetwork.Waypoints> parts = new ArrayList<>();
        if (!removed.isEmpty()) {
            ShareNetwork.Waypoints part = new ShareNetwork.Waypoints();
            part.ids.addAll(removed);
            parts.add(part);
        }
        for (int i = 0; i < changed.size(); i += ShareNetwork.Waypoints.MAX_PUTS) {
            ShareNetwork.Waypoints part = new ShareNetwork.Waypoints();
            part.puts.addAll(changed.subList(i, Math.min(changed.size(), i + ShareNetwork.Waypoints.MAX_PUTS)));
            parts.add(part);
        }
        return parts;
    }

    void save() {
        for (Store store : stores.values()) {
            if (store.dirty && !store.readOnly) {
                store.dirty = false;
                write(store);
            }
        }
    }

    void stop() {
        save();
        stores.clear();
    }

    private Store store(String teamId) {
        Store store = stores.get(teamId);
        if (store == null) {
            store = new Store(new File(server.teamDirectory(teamId), "waypoints.bin"));
            read(store);
            stores.put(teamId, store);
            checkOwners(teamId, store);
        }
        return store;
    }

    void checkOwners() {
        stores.forEach(this::checkOwners);
    }

    private void checkOwners(String teamId, Store store) {
        if (store.readOnly || store.waypoints.isEmpty()) return;
        Set<UUID> members = SuTeams.members(teamId);
        if (members.isEmpty()) return;
        Set<UUID> former = new HashSet<>();
        for (SharedWaypoint waypoint : store.waypoints.values()) {
            if (!members.contains(waypoint.owner)) former.add(waypoint.owner);
        }
        for (UUID owner : former) removeOwner(teamId, owner);
    }

    private static void read(Store store) {
        SafeFile.Loaded<Boolean> result = SafeFile.load(store.file, stream -> {
            try (DataInputStream in = new DataInputStream(new GZIPInputStream(stream))) {
                if (in.readInt() != FILE_MAGIC) throw new SafeFile.Damaged("Bad waypoint header");
                int version = in.readInt();
                if (version != 1) throw new SafeFile.Newer(version);
                int count = in.readInt();
                if (count < 0) throw new SafeFile.Damaged("Invalid waypoint count");
                for (int i = 0; i < count; i++) {
                    SharedWaypoint waypoint = SharedWaypoint.read(in);
                    if (waypoint.owner != null) store.waypoints.put(waypoint.id, waypoint);
                }
                if (in.read() != -1) throw new SafeFile.Damaged("Trailing waypoint data");
                return true;
            }
        });
        store.readOnly = !result.writable();
        if (store.readOnly) store.waypoints.clear();
    }

    private static void write(Store store) {
        try {
            SafeFile.replace(store.file, stream -> {
                try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(stream))) {
                    out.writeInt(FILE_MAGIC);
                    out.writeInt(1);
                    out.writeInt(store.waypoints.size());
                    for (SharedWaypoint waypoint : store.waypoints.values()) {
                        waypoint.write(out);
                    }
                }
            });
        } catch (IOException e) {
            Log.LOGGER.warn("Team waypoints: could not save " + store.file, e);
            store.dirty = true;
        }
    }
}
