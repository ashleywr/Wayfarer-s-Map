package WayFarMap.client;

import WayFarMap.Config;
import WayFarMap.Options;

/** The options temporarily owned by a run. Even a config flush mid-run must write the player's values. */
final class TestMapOptions {

    private static final Options.BoolOption[] FLAGS = { Config.record3d, Config.isoWholeChunks, Config.isoPlayerModel,
        Config.log2d, Config.log3d, Config.logView3d, Config.isometric, Config.showPlants, Config.minimapEnabled,
        Config.minimapOwnView, Config.minimapRotate };
    private static final Options.IntOption[] NUMBERS = { Config.isoCaptureMs, Config.mapDisplayMode, Config.caveMode,
        Config.mapLightMode, Config.minimapShape, Config.minimapSize, Config.minimapZoom, Config.layerFadeMs };

    private final boolean[] flags = new boolean[FLAGS.length];
    private final int[] numbers = new int[NUMBERS.length];

    TestMapOptions() {
        for (int i = 0; i < flags.length; ++i) flags[i] = FLAGS[i].get();
        for (int i = 0; i < numbers.length; ++i) numbers[i] = NUMBERS[i].get();
    }

    void restore() {
        for (int i = 0; i < flags.length; ++i) FLAGS[i].set(flags[i]);
        for (int i = 0; i < numbers.length; ++i) NUMBERS[i].set(numbers[i]);
    }

    void saveAsPlayer(Runnable write) {
        TestMapOptions active = new TestMapOptions();
        restore();
        try {
            write.run();
        } finally {
            active.restore();
        }
    }

    static void select(MapScenario scenario) {
        Config.caveMode.set(scenario.cave ? Config.CAVES_ON : Config.CAVES_OFF);
        Config.mapLightMode.set(Config.LIGHT_AUTO);
        Config.layerFadeMs.set(0);
        Config.isometric.set(scenario.view == MapScenario.View.ISO);
        Config.mapDisplayMode.set(
            scenario.view == MapScenario.View.BIOMES ? Config.DISPLAY_BIOMES
                : scenario.view == MapScenario.View.TOPO ? Config.DISPLAY_TOPO : Config.DISPLAY_BLOCKS);
        Config.showPlants.set(scenario.view != MapScenario.View.BARE);
        Config.minimapEnabled.set(scenario.hud());
        if (scenario.hud()) {
            Config.minimapOwnView.set(false);
            Config.minimapRotate.set(false);
            Config.minimapSize.set(scenario.size);
            Config.minimapZoom.set(scenario.zoom);
            Config.minimapShape.set(shape(scenario));
        }
    }

    static int shape(MapScenario scenario) {
        return scenario.view == MapScenario.View.ROUND ? Config.SHAPE_ROUND
            : scenario.view == MapScenario.View.DIORAMA ? Config.SHAPE_DIORAMA : Config.SHAPE_SQUARE;
    }
}
