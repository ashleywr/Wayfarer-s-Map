package WayFarMap.client;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.world.EnumSkyBlock;

import org.lwjgl.opengl.GL11;

import WayFarMap.Config;
import WayFarMap.client.gui.GuiWorldMap;
import WayFarMap.client.map.ChunkLoadView;
import WayFarMap.client.map.MapDimension;
import WayFarMap.client.map.MapManager;
import WayFarMap.client.map.iso.FreeView;
import WayFarMap.client.map.iso.IsoMap;

/** Client-side driver. Only the server task queue moves the player or changes the clock. */
final class MapTestRun {

    private static final long WARMUP_NS = 350_000_000L;
    private static final long SAMPLE_NS = 1_500_000_000L;
    private static final long TIMEOUT_NS = 30_000_000_000L;
    private final AllBlocksTest owner;
    private final TestMetrics metrics;
    private final File directory;
    private final PrintWriter results;
    private final List<MapScenario> plan = MapScenario.plan();
    private int index, passed, skipped, failed;
    private MapScenario current;
    private GuiWorldMap map;
    private long started, ready, measuring, previousDraw;
    private String waiting;
    private int blockLight, skyLight, layer;
    private int points, holes;
    private boolean positioned, checkRequested;

    MapTestRun(AllBlocksTest owner, TestMetrics metrics, File dir) throws IOException {
        this.owner = owner;
        this.metrics = metrics;
        directory = dir;
        TestRegion.writeLayout(dir);
        try (PrintWriter manifest = new PrintWriter(new File(dir, "scenarios.tsv"), "UTF-8")) {
            manifest.println(
                "scenario\tview\tx\ty\tz\tlayer\ttime\tblock_light\tsize_gui\tzoom_index\tpixels_per_block\tdiorama_blocks\tyaw\tpitch\timage");
            for (MapScenario s : plan) {
                boolean diorama = s.view == MapScenario.View.DIORAMA;
                boolean iso = s.view == MapScenario.View.ISO;
                manifest.println(
                    s.id + "\t"
                        + s.view
                        + "\t"
                        + s.x()
                        + "\t"
                        + s.y()
                        + "\t"
                        + s.z()
                        + "\t"
                        + s.layer()
                        + "\t"
                        + (s.night ? 18000 : 6000)
                        + "\t"
                        + TestRegion.expectedLight(s.light)
                        + "\t"
                        + (s.hud() ? s.size : "window")
                        + "\t"
                        + s.zoom
                        + "\t"
                        + (diorama ? "-" : String.valueOf((s.hud() ? Config.MINIMAP_ZOOMS : Config.MAP_ZOOMS)[s.zoom]))
                        + "\t"
                        + (diorama ? DioramaRenderer.WIDTHS[s.zoom] : "-")
                        + "\t"
                        + (iso ? s.yaw() : "-")
                        + "\t"
                        + (iso ? s.pitch() : "-")
                        + "\tscreenshots/"
                        + s.image());
            }
            if (manifest.checkError()) throw new IOException("Cannot write scenarios.tsv");
        }
        results = new PrintWriter(new File(dir, "results.tsv"), "UTF-8");
        results.println(
            "scenario\tstatus\telapsed_ms\tplayer_x\tfeet_y\tplayer_z\tworld_time\tblock_light\tsky_light\tactive_cave_layer\tview\tpoints\tholes\timage\tdetail");
    }

    String progress() {
        return Math.min(plan.size(), index + 1) + "/" + plan.size() + (current == null ? "" : " " + current.id);
    }

    double fraction() {
        return index / (double) plan.size();
    }

    boolean showHud() {
        return current != null && current.hud();
    }

    boolean tick(Minecraft mc) throws IOException {
        if (index >= plan.size()) return true;
        if (current == null) {
            select(mc);
            if (current == null) return false;
        }
        if (System.nanoTime() - started > TIMEOUT_NS) {
            finish(mc, "TIMEOUT", waiting, positioned);
            return false;
        }
        if (!positioned && atTarget(mc)) {
            positioned = true;
            if (!current.hud()) {
                map = mc.currentScreen instanceof GuiWorldMap ? (GuiWorldMap) mc.currentScreen : new GuiWorldMap();
                if (mc.currentScreen != map) mc.displayGuiScreen(map);
                map.setScenarioView(
                    current.zoom,
                    current.view == MapScenario.View.CHUNKS,
                    current.x() + .5,
                    current.y(),
                    current.z() + .5,
                    current.yaw(),
                    current.pitch(),
                    cut());
            }
            previousDraw = draws();
        }
        return false;
    }

    private void select(Minecraft mc) throws IOException {
        MapScenario last = index == 0 ? null : plan.get(index - 1);
        current = plan.get(index);
        started = System.nanoTime();
        ready = measuring = 0;
        layer = skyLight = blockLight = points = holes = -1;
        positioned = checkRequested = false;
        map = null;
        waiting = "waiting for player, light and clock";
        if (current.view == MapScenario.View.CHUNKS && !ChunkLoadView.isAllowed()) {
            finish(mc, "SKIP", "chunk view not allowed by server", false);
            return;
        }
        metrics.begin(current.id);
        boolean move = last == null || last.cave != current.cave || last.light != current.light;
        if ((move || current.hud()) && mc.currentScreen != null) mc.displayGuiScreen(null);
        mc.gameSettings.hideGUI = !current.hud();
        mc.gameSettings.showDebugInfo = false;
        MapManager.INSTANCE.setCaveLayerOverride(-1);
        TestMapOptions.select(current);
        owner.setNight(current.night);
        if (move || !nearTarget(mc)) {
            owner.teleport(current.x() + .5, current.y(), current.z() + .5, -90, 30);
        }
    }

    private int cut() {
        return current.view == MapScenario.View.ISO && current.cave ? TestRegion.CUT : FreeView.NO_CUT;
    }

    private boolean nearTarget(Minecraft mc) {
        return mc.thePlayer != null && Math.abs(mc.thePlayer.posX - current.x() - .5) < .75
            && Math.abs(mc.thePlayer.posZ - current.z() - .5) < .75
            && Math.abs(mc.thePlayer.boundingBox.minY - current.y()) < .75;
    }

    private boolean atTarget(Minecraft mc) {
        if (mc.theWorld == null || !nearTarget(mc)) return false;
        int x = current.x(), y = current.y(), z = current.z();
        if (!mc.theWorld.getChunkProvider()
            .chunkExists(x >> 4, z >> 4)) return false;
        blockLight = mc.theWorld.getSavedLightValue(EnumSkyBlock.Block, x, y, z);
        skyLight = mc.theWorld.getSavedLightValue(EnumSkyBlock.Sky, x, y, z);
        layer = MapManager.INSTANCE.getActiveCaveLayer();
        return mc.theWorld.getWorldTime() % 24000L == (current.night ? 18000 : 6000)
            && layer == (current.cave ? y >> 4 : -1)
            && !mc.theWorld.isAirBlock(x, y - 1, z);
    }

    private long draws() {
        return current.hud() ? MinimapRenderer.hudFrames() : map.testFrames();
    }

    private String observedMode() {
        if (map != null) return map.testMode();
        if (!showHud()) return "-";
        switch (Config.minimapShape.get()) {
            case Config.SHAPE_ROUND:
                return "round";
            case Config.SHAPE_DIORAMA:
                return "diorama";
            default:
                return "square";
        }
    }

    /** Require an actual draw after the switch, with the appropriate data around the player. */
    private String pending(Minecraft mc) {
        if (!atTarget(mc)) return "player, clock or layer changed";
        if (mc.currentScreen != map) return "unexpected screen";
        long drawn = draws();
        if (drawn == previousDraw) return "missing render";
        previousDraw = drawn;
        if (current.hud()) {
            if (mc.gameSettings.hideGUI || Config.minimapSize.get() != current.size
                || Config.minimapShape.get() != TestMapOptions.shape(current)
                || Config.minimapZoom.get() != current.zoom
                || !MinimapRenderer.zoomSettled()) return "HUD size, shape or zoom";
        } else {
            String mode = current.view == MapScenario.View.CHUNKS ? "chunkload"
                : current.view.name()
                    .toLowerCase(Locale.ROOT);
            if (!mode.equals(observedMode())
                || !map.testCameraMatches(current.zoom, current.yaw(), current.pitch(), cut()))
                return "map mode or camera";
        }
        int x = current.x(), z = current.z();
        if (current.view == MapScenario.View.ISO) {
            int cx = x >> 4, cz = z >> 4;
            if (!IsoMap.INSTANCE.recorded(mc.theWorld, cx - 1, cz - 1, cx + 1, cz + 1)) return "3D chunks not recorded";
            if (FreeView.INSTANCE.backlog() > 0 || FreeView.INSTANCE.stats.pending) return "3D meshes pending";
        } else {
            MapDimension data = current.view == MapScenario.View.DIORAMA ? MapManager.INSTANCE.getSurfaceMap()
                : current.hud() ? MapManager.INSTANCE.getDimension(true) : MapManager.INSTANCE.getViewMap();
            if (data == null || data.peekPixel(x, z) == 0) return "missing center pixel";
        }
        return null;
    }

    /** Called after rendering, before the test progress bar is drawn. */
    void frame(Minecraft mc) throws IOException {
        if (current == null || !positioned) return;
        long now = System.nanoTime();
        String reason = pending(mc);
        if (reason != null) {
            waiting = reason;
            if (measuring != 0) {
                metrics.end("INTERRUPTED");
                metrics.issue(current.id, reason);
                metrics.begin(current.id);
            }
            ready = measuring = 0;
            checkRequested = false;
            points = holes = -1;
            return;
        }
        if (ready == 0) ready = now;
        waiting = "warmup";
        if (now - ready < WARMUP_NS) return;
        if (measuring == 0) {
            // The first window includes switching, loading and zoom animation. Keep those stalls separate.
            metrics.end("WARMUP");
            metrics.begin(current.id);
            measuring = System.nanoTime();
            return;
        }
        waiting = "sampling";
        if (now - measuring < SAMPLE_NS) return;
        if (current.view == MapScenario.View.DIORAMA && !DioramaRenderer.initialScanComplete()) {
            waiting = "initial diorama scan";
            return;
        }
        if (current.view == MapScenario.View.ISO) {
            if (!checkRequested) {
                metrics.end("MEASURED");
                FreeView.INSTANCE.lastCheck = null;
                FreeView.INSTANCE.askCheck();
                checkRequested = true;
                return;
            }
            waiting = "3D depth check";
            int[] check = FreeView.INSTANCE.lastCheck;
            if (check == null) return;
            if (points == -1) {
                points = check[0];
                holes = check[1];
                return;
            }
        }
        String problem = diagnose();
        finish(mc, problem.isEmpty() ? "OK" : "WARN", problem, true);
    }

    private String diagnose() {
        StringBuilder problem = new StringBuilder();
        if (blockLight != TestRegion.expectedLight(current.light)) problem.append("unexpected block light ");
        if (current.cave ? skyLight != 0 : skyLight == 0) problem.append("unexpected skylight ");
        if (current.view == MapScenario.View.ROUND && !OpenGlHelper.isFramebufferEnabled())
            problem.append("round mask unavailable ");
        if (points == 0 || holes > 0) problem.append("3D holes or missing depth samples ");
        int error = GL11.glGetError();
        if (error != GL11.GL_NO_ERROR) problem.append("OpenGL ")
            .append(error);
        return problem.toString()
            .trim();
    }

    private void finish(Minecraft mc, String status, String reason, boolean capture) throws IOException {
        metrics.end(status);
        if (!reason.isEmpty()) metrics.issue(current.id, status + " " + reason);
        if (capture && current.hud() && (current.size != 104 || current.zoom != 3) && !"TIMEOUT".equals(status)) {
            ShotSaver.saveHud(directory, current.image(), mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
        } else if (capture) {
            ShotSaver.save(directory, current.image(), mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
        }
        String player = mc.thePlayer == null ? "-\t-\t-"
            : String.format(
                Locale.ROOT,
                "%.2f\t%.2f\t%.2f",
                mc.thePlayer.posX,
                mc.thePlayer.boundingBox.minY,
                mc.thePlayer.posZ);
        results.println(
            current.id + "\t"
                + status
                + "\t"
                + (System.nanoTime() - started) / 1_000_000L
                + "\t"
                + player
                + "\t"
                + (mc.theWorld == null ? -1 : mc.theWorld.getWorldTime())
                + "\t"
                + blockLight
                + "\t"
                + skyLight
                + "\t"
                + layer
                + "\t"
                + observedMode()
                + "\t"
                + points
                + "\t"
                + holes
                + "\t"
                + (capture ? "screenshots/" + current.image() : "-")
                + "\t"
                + reason);
        if (results.checkError()) throw new IOException("Cannot write results.tsv");
        if ("OK".equals(status)) passed++;
        else if ("SKIP".equals(status)) skipped++;
        else failed++;
        current = null;
        index++;
    }

    String close() {
        results.close();
        return "scenarios=" + plan.size()
            + " ok="
            + passed
            + " warnings_or_timeouts="
            + failed
            + " skipped="
            + skipped
            + " incomplete="
            + (plan.size() - index);
    }

    int total() {
        return plan.size();
    }

    int passed() {
        return passed;
    }

    int skipped() {
        return skipped;
    }

    boolean outputError() {
        return results.checkError();
    }

    boolean incomplete() {
        return failed > 0 || skipped > 0 || index < plan.size() || outputError();
    }
}
