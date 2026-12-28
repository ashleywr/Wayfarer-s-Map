package WayFarMap.client.integration;

import java.util.function.Consumer;
import java.util.function.Predicate;

import WayFarMap.client.integration.Mods.Addon;

/** Optional classes are resolved only inside the guarded callbacks. */
final class MapLayer {

    final String id;
    final Addon addon;
    final Predicate<MapViewport> visible;
    final Consumer<MapViewport> draw;

    MapLayer(String id, Addon addon, Predicate<MapViewport> visible, Consumer<MapViewport> draw) {
        this.id = id;
        this.addon = addon;
        this.visible = visible;
        this.draw = draw;
    }
}
