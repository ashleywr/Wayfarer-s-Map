package WayFarMap.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;

import WayFarMap.CommonProxy;
import WayFarMap.Config;
import WayFarMap.Development;
import WayFarMap.client.gui.GuiItemPicker;
import WayFarMap.client.gui.ui.Theme;
import WayFarMap.client.integration.ChargersLayer;
import WayFarMap.client.integration.ClaimsLayer;
import WayFarMap.client.integration.DronesLayer;
import WayFarMap.client.integration.FlightLayer;
import WayFarMap.client.integration.GuardsLayer;
import WayFarMap.client.integration.MachineScanner;
import WayFarMap.client.integration.Mods;
import WayFarMap.client.integration.OpisLayer;
import WayFarMap.client.integration.PollutionLayer;
import WayFarMap.client.integration.WirelessLayer;
import WayFarMap.client.map.ChunkLoadClient;
import WayFarMap.client.map.MapManager;
import WayFarMap.client.map.TeamMapClient;
import WayFarMap.client.map.iso.FreeShots;
import WayFarMap.client.waypoint.DeathMarker;
import WayFarMap.client.waypoint.WaypointRenderer;
import WayFarMap.client.waypoint.WaypointShare;
import WayFarMap.io.FileQueue;
import WayFarMap.io.WorldWrites;
import WayFarMap.share.ShareNetwork;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.network.simpleimpl.IMessage;

public class ClientProxy extends CommonProxy {

    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
        Runtime.getRuntime()
            .addShutdownHook(new Thread(Config::flush, "WayFarMap settings"));

        Runtime.getRuntime()
            .addShutdownHook(new Thread(WorldWrites::shutdown, "WayFarMap final saves"));
        Runtime.getRuntime()
            .addShutdownHook(new Thread(() -> FileQueue.LAYERS.finish(15000), "WayFarMap layer saves"));

        KeyHandler keyHandler = new KeyHandler();
        keyHandler.register();
        AllBlocksTest.register();
        Development.TOOLS.client();
        FreeShots.register();
        FMLCommonHandler.instance()
            .bus()
            .register(keyHandler);

        WorldSession.INSTANCE.register();
        FMLCommonHandler.instance()
            .bus()
            .register(WorldSession.INSTANCE);

        MapManager manager = MapManager.INSTANCE;
        FMLCommonHandler.instance()
            .bus()
            .register(manager);
        MinecraftForge.EVENT_BUS.register(manager);
        IResourceManager resourceManager = Minecraft.getMinecraft()
            .getResourceManager();
        if (resourceManager instanceof IReloadableResourceManager) {
            // Texture packs change block colors.
            ((IReloadableResourceManager) resourceManager).registerReloadListener(manager);
            ((IReloadableResourceManager) resourceManager)
                .registerReloadListener(reloaded -> MinimapRenderer.onResourcesReloaded());
            // Resource packs can change the mod's translations.
            ((IReloadableResourceManager) resourceManager).registerReloadListener(reloaded -> Lang.reload());
            ((IReloadableResourceManager) resourceManager)
                .registerReloadListener(reloaded -> GuiItemPicker.resetItems());
            // Resource packs can add themes and change the built-in ones (their colors and pictures); the
            // CustomThemes folder is read with them.
            ((IReloadableResourceManager) resourceManager).registerReloadListener(reloaded -> Theme.reload());
            ((IReloadableResourceManager) resourceManager).registerReloadListener(reloaded -> MobMapIcons.reload());
        }

        FMLCommonHandler.instance()
            .bus()
            .register(Teleport.INSTANCE);

        if (Mods.isClaimsAvailable()) {
            ClaimsLayer.register();
        }

        if (Mods.isAe2Loaded()) {
            FMLCommonHandler.instance()
                .bus()
                .register(WirelessLayer.INSTANCE);
            WorldSession.INSTANCE.onLeave(WirelessLayer.INSTANCE::leave);
        }
        if (Mods.isChargersAvailable()) {
            FMLCommonHandler.instance()
                .bus()
                .register(ChargersLayer.INSTANCE);
            WorldSession.INSTANCE.onLeave(ChargersLayer.INSTANCE::leave);
            // Right clicks and the chat: a GregTech charger's answer tells its mode.
            MinecraftForge.EVENT_BUS.register(ChargersLayer.INSTANCE);
        }
        if (Mods.isDronesAvailable()) {
            FMLCommonHandler.instance()
                .bus()
                .register(DronesLayer.INSTANCE);
            WorldSession.INSTANCE.onLeave(DronesLayer.INSTANCE::leave);
        }
        if (Mods.isGuardsAvailable()) {
            FMLCommonHandler.instance()
                .bus()
                .register(GuardsLayer.INSTANCE);
            WorldSession.INSTANCE.onLeave(GuardsLayer.INSTANCE::leave);
        }
        if (Mods.isOpisAvailable()) {
            OpisLayer.register();
        }
        if (Loader.isModLoaded("gregtech")) {
            FMLCommonHandler.instance()
                .bus()
                .register(PollutionLayer.INSTANCE);
            WorldSession.INSTANCE.onLeave(PollutionLayer.INSTANCE::leave);
        }
        if (Mods.isFlightAvailable()) {
            FMLCommonHandler.instance()
                .bus()
                .register(FlightLayer.INSTANCE);
            WorldSession.INSTANCE.onLeave(FlightLayer.INSTANCE::leave);
        }
        MachineScanner.register();

        FMLCommonHandler.instance()
            .bus()
            .register(TeamMapClient.INSTANCE);
        FMLCommonHandler.instance()
            .bus()
            .register(ChunkLoadClient.INSTANCE);
        FMLCommonHandler.instance()
            .bus()
            .register(DeathMarker.INSTANCE);
        FMLCommonHandler.instance()
            .bus()
            .register(PlayerTrail.INSTANCE);
        // On joining a world: whether a new version of the mod is out on GitHub.
        FMLCommonHandler.instance()
            .bus()
            .register(UpdateChecker.INSTANCE);
        // Times frames and ticks for the 3D log, to tell what costs frames per second and ticks per second.
        FMLCommonHandler.instance()
            .bus()
            .register(PerfTicks.INSTANCE);

        // Waypoints shared in the chat: shown with an [Add] button that runs a client-side command.
        MinecraftForge.EVENT_BUS.register(WaypointShare.INSTANCE);
        MinecraftForge.EVENT_BUS.register(Lang.ChatTranslator.INSTANCE);
        ClientCommandHandler.instance.registerCommand(new WaypointShare.AddCommand());

        MinecraftForge.EVENT_BUS.register(new MapModelRenderer.NameTags());
        MinecraftForge.EVENT_BUS.register(new MinimapRenderer());
        MinecraftForge.EVENT_BUS.register(new WaypointRenderer());
    }

    @Override
    public void receiveTeamMap(IMessage message) {
        TeamMapClient.INSTANCE.receive(message);
    }

    @Override
    public void receiveChunkLoad(IMessage message) {
        ChunkLoadClient.INSTANCE.receive(message);
    }

    @Override
    public void receiveMachines(IMessage message) {
        if (message instanceof ShareNetwork.PollutionData) {
            PollutionLayer.INSTANCE.receive(message);
            return;
        }
        ShareNetwork.MachineList list = (ShareNetwork.MachineList) message;
        if (list.layer == ShareNetwork.MachineList.POLLUTION) {
            PollutionLayer.INSTANCE.receive(list);
            return;
        }
        if (list.layer == ShareNetwork.MachineList.CHARGERS && Mods.isChargersAvailable()) {
            ChargersLayer.INSTANCE.receive(list);
        } else if (list.layer == ShareNetwork.MachineList.DRONES && Mods.isDronesAvailable()) {
            DronesLayer.INSTANCE.receive(list);
        } else if (list.layer == ShareNetwork.MachineList.GUARDS && Mods.isGuardsAvailable()) {
            GuardsLayer.INSTANCE.receive(list);
        } else if (list.layer == ShareNetwork.MachineList.FLIGHT && Mods.isFlightAvailable()) {
            FlightLayer.INSTANCE.receive(list);
        }
    }

    @Override
    public void receiveWireless(IMessage message) {
        if (Mods.isAe2Loaded()) {
            WirelessLayer.INSTANCE.receive((ShareNetwork.Wireless) message);
        }
    }
}
