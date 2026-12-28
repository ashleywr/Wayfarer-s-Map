package WayFarMap.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One reproducible observation in the control region. Zoom is an index in the appropriate map's zoom table. */
final class MapScenario {

    enum View {
        SQUARE,
        ROUND,
        DIORAMA,
        FLAT,
        BARE,
        BIOMES,
        TOPO,
        CHUNKS,
        ISO
    }

    private static final String[] LIGHTS = { "dark", "torch", "lava" };
    private static final int[] SIZES = { 64, 104, 160 };
    private static final int[] HUD_ZOOM = { 1, 3, 5 };
    private static final int[] MAP_ZOOM = { 2, 3, 5, 7 };
    private static final int[] ISO_ZOOM = { 4, 6, 7 };

    final View view;
    final boolean cave, night;
    final int light, size, zoom;
    final String id;

    private MapScenario(View view, boolean cave, boolean night, int light, int size, int zoom) {
        this.view = view;
        this.cave = cave;
        this.night = night;
        this.light = light;
        this.size = size;
        this.zoom = zoom;
        id = view.name()
            .toLowerCase(Locale.ROOT) + (cave ? "-cave" : "-surface")
            + (night ? "-night-" : "-day-")
            + LIGHTS[light]
            + (size > 0 ? "-s" + size : "")
            + "-z"
            + zoom;
    }

    boolean hud() {
        return size > 0;
    }

    boolean column() {
        return view == View.BIOMES || view == View.TOPO || view == View.CHUNKS;
    }

    int x() {
        return TestRegion.x(light);
    }

    int y() {
        return TestRegion.feet(cave, light);
    }

    int z() {
        return TestRegion.z(light);
    }

    int yaw() {
        return zoom == 6 ? 135 : 45;
    }

    int pitch() {
        return zoom == 4 ? 30 : zoom == 6 ? 60 : 90;
    }

    String layer() {
        if (column()) return "columns";
        if (!cave) return "surface";
        return view == View.ISO ? "cut-" + TestRegion.CUT : "cave-" + (y() >> 4);
    }

    String image() {
        return "map-" + id + ".png";
    }

    /** Group work by place and time, so one teleport and one lighting update serve many measurements. */
    static List<MapScenario> plan() {
        List<View> views = new ArrayList<>();
        if (TestSettings.miniSquare) views.add(View.SQUARE);
        if (TestSettings.miniRound) views.add(View.ROUND);
        if (TestSettings.mini3d) views.add(View.DIORAMA);
        if (TestSettings.world2d) {
            views.add(View.FLAT);
            views.add(View.BARE);
            views.add(View.BIOMES);
            views.add(View.TOPO);
            views.add(View.CHUNKS);
        }
        if (TestSettings.world3d) views.add(View.ISO);
        List<MapScenario> result = new ArrayList<>();
        for (boolean cave : new boolean[] { false, true }) {
            for (boolean night : new boolean[] { false, true }) {
                if (TestSettings.time != TestSettings.Time.BOTH
                    && night != (TestSettings.time == TestSettings.Time.NIGHT)) continue;
                for (int light = 0; light < LIGHTS.length; light++) {
                    for (View view : views) {
                        if (view == View.SQUARE || view == View.ROUND || view == View.DIORAMA) {
                            for (int size : SIZES) {
                                for (int zoom : HUD_ZOOM)
                                    result.add(new MapScenario(view, cave, night, light, size, zoom));
                            }
                        } else {
                            for (int zoom : view == View.ISO ? ISO_ZOOM : MAP_ZOOM) {
                                result.add(new MapScenario(view, cave, night, light, 0, zoom));
                            }
                        }
                    }
                }
            }
        }
        return result;
    }
}
