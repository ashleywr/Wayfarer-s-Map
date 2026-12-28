package WayFarMap.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.world.World;

import WayFarMap.Config;
import WayFarMap.client.gui.GuiItemPicker;
import WayFarMap.client.gui.GuiWorldMap;
import WayFarMap.client.integration.ClaimsLayer;
import WayFarMap.client.integration.Mods;
import WayFarMap.client.integration.OpisLayer;
import WayFarMap.client.integration.ProspectingLayer;
import WayFarMap.client.map.ChunkLoadClient;
import WayFarMap.client.map.ChunkLoadView;
import WayFarMap.client.map.MapManager;
import WayFarMap.client.map.TeamMapClient;
import WayFarMap.client.map.export.MapExport;
import WayFarMap.client.waypoint.ItemSprites;
import WayFarMap.client.waypoint.WaypointManager;
import WayFarMap.io.SafeFile;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Lets go of what was kept for a world once it is left, so the old world (its chunks and entities) and the textures
 * made for it don't stay in memory until something happens to be drawn in the next one: on every change of world
 * (another dimension is another world on the client), and more when the server is left.
 */
public final class WorldSession {

    public static final WorldSession INSTANCE = new WorldSession();

    private final WorldEvents events = new WorldEvents();
    private boolean cleanedExports;

    private WorldSession() {}

    /** Register once at client startup. A new connection can replace the old one between two ticks. */
    void register() {
        events.onDimensionEnd(MobIcons::reset);
        events.onDimensionEnd(DioramaRenderer::resetFailures);
        events.onDimensionEnd(ItemSprites::reset);
        events.onDimensionEnd(ItemRadar::reset);
        events.onDimensionEnd(MobPreview::release);
        events.onDimensionEnd(ChunkLoadView::forgetRegionStates);
        events.onDimensionEnd(MapExport::cancel);
        events.onDimensionEnd(PlayerTrail.INSTANCE::clear);

        // Listeners run in reverse order. Stop the consumers before releasing their stores.
        events.onLeave(SafeFile::endSession);
        events.onLeave(Config::flush);
        events.onLeave(WaypointManager.INSTANCE::unload);
        events.onLeave(MapManager.INSTANCE::leave);
        events.onLeave(TeamMapClient.INSTANCE::leave);
        events.onLeave(ChunkLoadView::reset);
        events.onLeave(ChunkLoadClient.INSTANCE::leave);
        events.onLeave(ProspectingLayer::reset);
        events.onLeave(() -> { if (Mods.isClaimsAvailable()) ClaimsLayer.reset(); });
        events.onLeave(() -> { if (Mods.isOpisAvailable()) OpisLayer.reset(); });
        events.onLeave(GuiItemPicker::resetItems);
        events.onLeave(GuiWorldMap::leaveWorld);
    }

    public void onLeave(Runnable reset) {
        events.onLeave(reset);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Config.tickSave();
        Minecraft mc = Minecraft.getMinecraft();
        World world = mc.theWorld;
        NetHandlerPlayClient handler = mc.getNetHandler();
        boolean entered = events.update(world, handler == null ? null : handler.getNetworkManager());
        if (world != null && mc.thePlayer != null) {
            String target = DesktopLinks.pollFailure();
            if (target != null) mc.thePlayer.addChatMessage(Lang.chat("wayfarmap.gui.open_failed", target));
            Mods.Addon addon = Mods.pollFailure();
            if (addon != null) mc.thePlayer.addChatMessage(Lang.chat("wayfarmap.layer.failed", addon.name()));
            SafeFile.Notice notice = SafeFile.pollNotice();
            if (notice != null) {
                String key = notice.state == SafeFile.State.DAMAGED ? "damaged"
                    : notice.state == SafeFile.State.NEWER ? "newer" : "unavailable";
                mc.thePlayer.addChatMessage(Lang.chat("wayfarmap.files." + key, notice.name));
            }
        }
        if (entered) {
            if (!cleanedExports) {
                cleanedExports = true;
                MapExport.cleanOldExports();
            }
            // Asks the new server for the rights, so they are known by the time the map is opened.
            Mods.isOpisAllowed();
        }
    }
}
