package WayFarMap.client.integration;

import java.util.List;
import java.util.function.Supplier;

import WayFarMap.Config;
import WayFarMap.Log;
import WayFarMap.client.Lang;
import WayFarMap.client.integration.Mods.Addon;

/** Overlay order is shared by the minimap and world map. */
public final class MapLayers {

    private static final MapLayer[] ORDER = {
        new MapLayer(
            "claims",
            Addon.CLAIMS,
            v -> v.local && Config.claims(v.minimap) && Mods.isClaimsAvailable(),
            v -> ClaimsLayer
                .draw(v.dimension, v.centerX, v.centerZ, v.scale, 0, 0, v.width, v.height, v.claims, v.action)),
        new MapLayer(
            "pollution",
            Addon.POLLUTION,
            v -> Config.pollution(v.minimap) && Mods.isPollutionAvailable(),
            v -> PollutionLayer.draw(v.dimension, v.centerX, v.centerZ, v.scale, 0, 0, v.width, v.height)),
        new MapLayer(
            "opis",
            Addon.OPIS,
            v -> (Config.opisTimes(v.minimap) || Config.opisLoaded(v.minimap)) && Mods.isOpisAllowed(),
            v -> OpisLayer.draw(
                v.dimension,
                Config.opisTimes(v.minimap),
                Config.opisLoaded(v.minimap),
                v.centerX,
                v.centerZ,
                v.scale,
                0,
                0,
                v.width,
                v.height)),
        new MapLayer(
            "undergroundFluids",
            Addon.VISUAL_PROSPECTING,
            v -> Config.undergroundFluids(v.minimap) && Mods.isVisualProspectingLoaded(),
            v -> ProspectingLayer
                .drawFluids(v.dimension, v.centerX, v.centerZ, v.scale, 0, 0, v.width, v.height, v.minimap)),
        new MapLayer(
            "oreVeins",
            Addon.VISUAL_PROSPECTING,
            v -> Config.oreVeins(v.minimap) && Mods.isVisualProspectingLoaded(),
            v -> ProspectingLayer.drawOreVeins(
                v.dimension,
                v.centerX,
                v.centerZ,
                v.scale,
                0,
                0,
                v.width,
                v.height,
                v.minimap,
                v.mouseX,
                v.mouseY)),
        new MapLayer(
            "thaumcraftNodes",
            Addon.THAUMCRAFT_NODES,
            v -> Config.thaumcraftNodes(v.minimap) && Mods.isThaumcraftNodesAvailable(),
            v -> ThaumcraftNodes.draw(
                v.dimension,
                v.centerX,
                v.centerZ,
                v.scale,
                0,
                0,
                v.width,
                v.height,
                v.minimap,
                v.mouseX,
                v.mouseY)),
        new MapLayer(
            "flight",
            Addon.FLIGHT,
            v -> Config.flight(v.minimap) && Mods.isFlightAvailable(),
            v -> FlightLayer.draw(
                v.dimension,
                v.centerX,
                v.centerZ,
                v.scale,
                0,
                0,
                v.width,
                v.height,
                v.minimap,
                v.mouseX,
                v.mouseY)),
        new MapLayer(
            "guards",
            Addon.GUARDS,
            v -> Config.guards(v.minimap) && Mods.isGuardsAvailable(),
            v -> GuardsLayer.draw(
                v.dimension,
                v.centerX,
                v.centerZ,
                v.scale,
                0,
                0,
                v.width,
                v.height,
                v.minimap,
                v.mouseX,
                v.mouseY)),
        new MapLayer(
            "drones",
            Addon.DRONES,
            v -> Config.drones(v.minimap) && Mods.isDronesAvailable(),
            v -> DronesLayer.draw(
                v.dimension,
                v.centerX,
                v.centerZ,
                v.scale,
                0,
                0,
                v.width,
                v.height,
                v.minimap,
                v.mouseX,
                v.mouseY)),
        new MapLayer(
            "chargers",
            Addon.CHARGERS,
            v -> Config.chargers(v.minimap) && Mods.isChargersAvailable(),
            v -> ChargersLayer.draw(
                v.dimension,
                v.centerX,
                v.centerZ,
                v.scale,
                0,
                0,
                v.width,
                v.height,
                v.minimap,
                v.mouseX,
                v.mouseY)),
        new MapLayer(
            "wireless",
            Addon.AE2_WIRELESS,
            v -> Config.wireless(v.minimap) && Mods.isAe2Loaded(),
            v -> WirelessLayer.draw(
                v.dimension,
                v.centerX,
                v.centerZ,
                v.scale,
                0,
                0,
                v.width,
                v.height,
                v.minimap,
                v.mouseX,
                v.mouseY)),
        new MapLayer(
            "powerfails",
            Addon.POWERFAILS,
            v -> Config.powerfails(v.minimap) && Mods.isPowerfailsAvailable(),
            v -> PowerfailLayer.draw(
                v.dimension,
                v.centerX,
                v.centerZ,
                v.scale,
                0,
                0,
                v.width,
                v.height,
                v.minimap,
                v.mouseX,
                v.mouseY)) };

    private MapLayers() {}

    public static void drawAll(MapViewport view) {
        for (MapLayer layer : ORDER) {
            if (query(layer.addon, () -> layer.visible.test(view), false)) {
                Mods.draw(layer.addon, () -> layer.draw.accept(view));
            }
        }
        CoverageDrawer.flush();
    }

    public static <T> T query(Addon addon, Supplier<T> action, T fallback) {
        if (Mods.failed(addon)) return fallback;
        try {
            return action.get();
        } catch (Throwable t) {
            Mods.fail(addon, t);
            return fallback;
        }
    }

    public static void run(Addon addon, Runnable action) {
        query(addon, () -> {
            action.run();
            return true;
        }, false);
    }

    public static void applyClaims(int action, List<Long> chunks) {
        try {
            ClaimsLayer.apply(action, chunks);
        } catch (Throwable t) {
            Log.LOGGER.warn("Could not apply chunk claims", t);
            net.minecraft.client.Minecraft.getMinecraft().thePlayer
                .addChatMessage(Lang.chat("wayfarmap.layer.claim_failed"));
        }
    }

    /** Test markers before coverage areas, with the topmost marker first. */
    public static List<String> tooltip(int dimension, int chunkX, int chunkZ, boolean local) {
        List<String> tip = null;
        if (Config.showPowerfails.get() && Mods.isPowerfailsAvailable()) {
            tip = query(Addon.POWERFAILS, () -> PowerfailLayer.getHoveredTooltip(), null);
        }
        if (tip == null && Config.showThaumcraftNodes.get() && Mods.isThaumcraftNodesAvailable()) {
            tip = query(Addon.THAUMCRAFT_NODES, () -> ThaumcraftNodes.getHoveredTooltip(), null);
        }
        for (boolean area : new boolean[] { false, true }) {
            if (tip == null && Config.showWireless.get() && Mods.isAe2Loaded()) {
                tip = query(Addon.AE2_WIRELESS, () -> WirelessLayer.getHoveredTooltip(area), null);
            }
            if (tip == null && Config.showChargers.get() && Mods.isChargersAvailable()) {
                tip = query(Addon.CHARGERS, () -> ChargersLayer.getHoveredTooltip(area), null);
            }
            if (tip == null && Config.showDrones.get() && Mods.isDronesAvailable()) {
                tip = query(Addon.DRONES, () -> DronesLayer.getHoveredTooltip(area), null);
            }
            if (tip == null && Config.showGuards.get() && Mods.isGuardsAvailable()) {
                tip = query(Addon.GUARDS, () -> GuardsLayer.getHoveredTooltip(area), null);
            }
            if (tip == null && Config.showFlight.get() && Mods.isFlightAvailable()) {
                tip = query(Addon.FLIGHT, () -> FlightLayer.getHoveredTooltip(area), null);
            }
        }
        if (tip == null && Config.showOreVeins.get() && Mods.isVisualProspectingLoaded()) {
            tip = query(Addon.VISUAL_PROSPECTING, () -> ProspectingLayer.getHoveredTooltip(), null);
        }
        if (tip == null && Config.showPollution.get() && Mods.isPollutionAvailable()) {
            tip = query(Addon.POLLUTION, () -> PollutionLayer.tooltip(dimension, chunkX, chunkZ), null);
        }
        if (tip != null) return tip;
        if ((Config.showOpisTimes.get() || Config.showOpisLoaded.get()) && Mods.isOpisAllowed()) {
            tip = query(
                Addon.OPIS,
                () -> OpisLayer
                    .tooltip(dimension, chunkX, chunkZ, Config.showOpisTimes.get(), Config.showOpisLoaded.get()),
                null);
        }
        if (local && Config.showClaims.get() && Mods.isClaimsAvailable()) {
            List<String> claims = query(Addon.CLAIMS, () -> ClaimsLayer.tooltip(chunkX, chunkZ, dimension), null);
            if (tip == null) return claims;
            if (claims != null) {
                tip = new java.util.ArrayList<>(tip);
                tip.addAll(claims);
            }
        }
        return tip;
    }
}
