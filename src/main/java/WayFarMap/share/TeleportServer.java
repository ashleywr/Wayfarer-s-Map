package WayFarMap.share;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.Teleporter;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.DimensionManager;

import WayFarMap.Log;
import WayFarMap.Perf;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Teleporting from the world map into another dimension, on servers that have this mod: the client asks, and the
 * server moves the player there if they are an operator (the same check as loading chunks from the map, the level
 * vanilla's {@code /tp} needs). Without a known height the player is put on the highest free spot of the column.
 */
public final class TeleportServer {

    public static final TeleportServer INSTANCE = new TeleportServer();

    /** Requests from the network thread, handled on the server's tick. */
    private final Queue<ServerRequest<EntityPlayerMP, ShareNetwork.TeleportRequest>> inbox = new ConcurrentLinkedQueue<>();

    private TeleportServer() {}

    /** Forgets the requests not handled yet (server stopping): they hold their players and so their worlds. */
    public void stop() {
        inbox.clear();
    }

    /** From the network thread. */
    void receive(EntityPlayerMP player, ShareNetwork.TeleportRequest message) {
        inbox.add(new ServerRequest<>(player, message));
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        long started = Perf.start();
        try {
            serverTick();
        } finally {
            Perf.end(Perf.Part.TELEPORT, started);
        }
    }

    private void serverTick() {
        ServerRequest<EntityPlayerMP, ShareNetwork.TeleportRequest> next;
        while ((next = inbox.poll()) != null) {
            if (!TeamMapServer.isOnline(next.sender)) {
                // Left since, or asked before a restart: the old player (and its world) isn't kept.
                continue;
            }
            try {
                teleport(next.sender, next.message);
            } catch (RuntimeException e) {
                Log.LOGGER.warn("Teleport from the map failed", e);
            }
        }
    }

    private void teleport(EntityPlayerMP player, ShareNetwork.TeleportRequest request) {
        if (player.playerNetServerHandler == null) return;
        if (player.isDead || !ChunkLoadServer.canUseTeleport(player)) {
            player.addChatMessage(new ChatComponentTranslation("wayfarmap.tp.denied"));
            return;
        }
        int x = request.x, z = request.z;
        if (!DimensionManager.isDimensionRegistered(request.dimension) || Math.abs((long) x) >= 30000000
            || Math.abs((long) z) >= 30000000) {
            player.addChatMessage(new ChatComponentTranslation("wayfarmap.tp.invalid"));
            return;
        }
        MinecraftServer server = MinecraftServer.getServer();
        WorldServer world = server.worldServerForDimension(request.dimension);
        if (world == null || world.provider.dimensionId != request.dimension) {
            player.addChatMessage(new ChatComponentTranslation("wayfarmap.tp.invalid"));
            return;
        }
        int y = safeY(world, x, z, request.y);
        if (y < 0) {
            player.addChatMessage(new ChatComponentTranslation("wayfarmap.tp.unsafe"));
            return;
        }
        if (player.ridingEntity != null) {
            player.mountEntity(null);
        }
        int from = player.dimension;
        if (from != request.dimension) {
            server.getConfigurationManager()
                .transferPlayerToDimension(player, request.dimension, new NoPortal(world));
        }
        player.playerNetServerHandler.setPlayerLocation(x + 0.5, y, z + 0.5, player.rotationYaw, player.rotationPitch);
        if (from == 1 && from != request.dimension && !world.playerEntities.contains(player)) {
            world.spawnEntityInWorld(player);
            world.updateEntityWithOptionalForce(player, false);
        }
        player.fallDistance = 0;
    }

    /** Prefer the requested floor, then the highest dry floor. Water is a last resort. */
    private static int safeY(World world, int x, int z, int requested) {
        world.getChunkFromBlockCoords(x, z);
        int top = world.provider.isHellWorld ? Math.min(world.getHeight(), 128) - 3 : world.getHeight() - 2;
        if (requested > 0 && requested <= top && safe(world, x, requested, z, false)) return requested;
        int wet = -1;
        for (int y = top; y > 0; y--) {
            if (safe(world, x, y, z, false)) return y;
            if (wet < 0 && safe(world, x, y, z, true)) wet = y;
        }
        return wet;
    }

    private static boolean safe(World world, int x, int y, int z, boolean water) {
        Material ground = world.getBlock(x, y - 1, z)
            .getMaterial();
        if (!ground.blocksMovement() || ground == Material.cactus) return false;
        for (int dy = 0; dy <= 1; dy++) {
            Material m = world.getBlock(x, y + dy, z)
                .getMaterial();
            if (m.blocksMovement() || m == Material.lava
                || m == Material.fire
                || (m.isLiquid() && !(water && m == Material.water))) return false;
        }
        return true;
    }

    /** Moves the player into the other dimension without looking for or building a portal. */
    private static final class NoPortal extends Teleporter {

        NoPortal(WorldServer world) {
            super(world);
        }

        @Override
        public void placeInPortal(Entity entity, double x, double y, double z, float yaw) {}

        @Override
        public boolean placeInExistingPortal(Entity entity, double x, double y, double z, float yaw) {
            return true;
        }

        @Override
        public boolean makePortal(Entity entity) {
            return true;
        }

        @Override
        public void removeStalePortalLocations(long time) {}
    }
}
