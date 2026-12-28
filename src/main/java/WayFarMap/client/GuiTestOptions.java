package WayFarMap.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;

import org.lwjgl.input.Keyboard;

/** Options opened from the test menu. The draft survives visits to the multiblock picker and window resizes. */
final class GuiTestOptions extends GuiScreen {

    private static final int SAVE = 0, CANCEL = 1, TIME = 2, AUTO = 3, MULTI = 4, MULTI_MODS = 5, SWITCH = 6;
    private static final int ROW = 22;
    private static final String[] MAPS = { "miniSquare", "miniRound", "mini3d", "world2d", "world3d" };
    private static final String[] GRID = { "nature", "bench", "game" };

    private final GuiScreen parent;
    private final Properties draft = TestSettings.snapshot();
    private TestSettings.Time time = TestSettings.time;
    private TestSettings.Multi multiblocks = TestSettings.multiblocks;
    private final Set<String> multiMods = new TreeSet<>(TestSettings.multiMods);
    private boolean saveFailed;
    private int top, column;

    GuiTestOptions(GuiScreen parent) {
        this.parent = parent;
    }

    @Override
    public void initGui() {
        buttonList.clear();
        // Five rows in two columns, followed by two shared options and the action row. Fits 320 x 240.
        top = height / 2 - 76;
        column = Math.min(196, width / 2 - 10);
        int x = width / 2 - column - 3, right = width / 2 + 3;
        for (int i = 0; i < MAPS.length; i++) {
            buttonList.add(new GuiButton(SWITCH + i, x, top + i * ROW, column, 20, ""));
        }
        for (int i = 0; i < GRID.length; i++) {
            buttonList.add(new GuiButton(SWITCH + MAPS.length + i, right, top + i * ROW, column, 20, ""));
        }
        buttonList.add(new GuiButton(MULTI, right, top + 3 * ROW, column, 20, ""));
        buttonList.add(new GuiButton(MULTI_MODS, right, top + 4 * ROW, column, 20, ""));
        buttonList.add(new GuiButton(TIME, x, top + 5 * ROW + 3, 2 * column + 6, 20, ""));
        buttonList.add(new GuiButton(AUTO, x, top + 6 * ROW + 3, 2 * column + 6, 20, ""));
        int footer = top + 7 * ROW + 8;
        buttonList.add(new GuiButton(CANCEL, x, footer, column, 20, I18n.format("gui.cancel")));
        buttonList.add(new GuiButton(SAVE, right, footer, column, 20, I18n.format("wayfarmap.test.save")));
        labels();
    }

    static String mapSummary() {
        List<String> names = new ArrayList<>();
        Properties selected = TestSettings.snapshot();
        for (String key : MAPS) {
            if (Boolean.parseBoolean(selected.getProperty(key))) {
                names.add(I18n.format("wayfarmap.test." + key));
            }
        }
        return names.size() == MAPS.length ? I18n.format("wayfarmap.test.maps.all") : String.join(", ", names);
    }

    private static String option(int id) {
        int i = id - SWITCH;
        return i < MAPS.length ? MAPS[i] : GRID[i - MAPS.length];
    }

    private boolean active(String key) {
        return Boolean.parseBoolean(draft.getProperty(key));
    }

    private static String onOff(boolean on) {
        return I18n.format(on ? "options.on" : "options.off");
    }

    private void labels() {
        for (Object o : buttonList) {
            GuiButton b = (GuiButton) o;
            if (b.id >= SWITCH) {
                String key = option(b.id);
                b.displayString = I18n.format("wayfarmap.test." + key) + " " + onOff(active(key));
                continue;
            }
            switch (b.id) {
                case MULTI:
                    b.displayString = I18n.format(
                        "wayfarmap.test.multiblocks",
                        multiblocks == TestSettings.Multi.OFF ? onOff(false)
                            : I18n.format(
                                "wayfarmap.test.multiblocks." + multiblocks.name()
                                    .toLowerCase(Locale.ROOT)));
                    break;
                case MULTI_MODS:
                    b.displayString = I18n.format("wayfarmap.test.multimods", multiMods.size());
                    b.enabled = multiblocks == TestSettings.Multi.MODS;
                    break;
                case TIME:
                    b.displayString = I18n.format(
                        "wayfarmap.test.time",
                        I18n.format(
                            "wayfarmap.test.time." + time.name()
                                .toLowerCase(Locale.ROOT)));
                    break;
                case AUTO:
                    b.displayString = I18n
                        .format(active("auto") ? "wayfarmap.test.auto.on" : "wayfarmap.test.auto.off");
                    break;
                default:
                    break;
            }
        }
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        switch (b.id) {
            case SAVE:
                draft.setProperty("time", time.name());
                draft.setProperty("multiblocks", multiblocks.name());
                draft.setProperty("multiMods", String.join(",", multiMods));
                saveFailed = !TestSettings.save(AllBlocksTest.out(), draft);
                if (!saveFailed) mc.displayGuiScreen(parent);
                return;
            case CANCEL:
                mc.displayGuiScreen(parent);
                return;
            case MULTI:
                multiblocks = multiblocks.next();
                break;
            case MULTI_MODS:
                mc.displayGuiScreen(new GuiMultiMods(this, multiMods));
                return;
            case TIME:
                time = time.next();
                break;
            default:
                String key = b.id == AUTO ? "auto" : option(b.id);
                draft.setProperty(key, String.valueOf(!active(key)));
                break;
        }
        labels();
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (key == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partial) {
        drawDefaultBackground();
        int center = width / 2;
        drawCenteredString(fontRendererObj, I18n.format("wayfarmap.test.options.title"), center, top - 34, 0xFFFFFF);
        drawCenteredString(
            fontRendererObj,
            I18n.format("wayfarmap.test.maps"),
            center - 3 - column / 2,
            top - 14,
            0xFFFFAA);
        drawCenteredString(
            fontRendererObj,
            I18n.format("wayfarmap.test.grid"),
            center + 3 + column / 2,
            top - 14,
            0xFFFFAA);
        if (saveFailed) {
            drawCenteredString(
                fontRendererObj,
                I18n.format("wayfarmap.test.save.failed"),
                center,
                top + 8 * ROW + 9,
                0xFF6060);
        }
        super.drawScreen(mouseX, mouseY, partial);
    }
}
