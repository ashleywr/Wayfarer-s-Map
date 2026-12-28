package WayFarMap;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import net.minecraftforge.common.config.Configuration;

/** Typed Forge settings with validation and reset support. */
public final class Options {

    private Options() {}

    private static void setIfChanged(net.minecraftforge.common.config.Property property, Object value) {
        String text = String.valueOf(value);
        if (!text.equals(property.getString())) property.set(text);
    }

    /** A setting owns its current value, default and location in the configuration file. */
    public abstract static class Option {

        public final String category;
        public final String key;
        public final String comment;
        /** Section of the settings screen it is shown under ({@code wayfarmap.settings.group.<group>}). */
        public String group = "";
        /** Tab of the settings screen it is shown on: its category, or a part of it. */
        public String tab;
        /** The switch it depends on: shown under it, dimmed while it is off; null if none. */
        public BoolOption parent;
        /**
         * When it means anything with the other options as they are set (the color of the trail only when it has one
         * color); null for always. The settings screen hides it otherwise.
         */
        public BooleanSupplier condition;
        /** Shown on the settings screen; off for what the world map switches itself ({@link #hideFromSettings}). */
        public boolean inSettings = true;

        Option(String category, String key, String comment) {
            this.category = category;
            this.key = key;
            this.comment = comment;
            this.tab = category;
        }

        /** Translation key of the name; {@code + ".desc"} is the description. */
        public String langKey() {
            return "wayfarmap.option." + category + "." + key;
        }

        abstract void load(Configuration configuration);

        abstract void save(Configuration configuration);

        public abstract void reset();

        /** Whether it is still set to its default value. */
        public abstract boolean isDefault();

        /** Whether it is used with the other options as they are set now (see {@link #condition}). */
        public boolean applies() {
            return condition == null || condition.getAsBoolean();
        }
    }

    public static class BoolOption extends Option {

        public final boolean defaultValue;
        private boolean value;
        private BoolOption exclusive;
        private BoolOption own, minimapValue;
        private final Runnable onToggle;
        private List<BoolOption> members;

        void onMinimap(BoolOption own, BoolOption minimapValue) {
            this.own = own;
            this.minimapValue = minimapValue;
            if (own.members == null) own.members = new ArrayList<>();
            own.members.add(this);
        }

        boolean forMap(boolean minimap) {
            return minimap && own.get() ? minimapValue.get() : get();
        }

        void exclude(BoolOption other) {
            exclusive = other;
            other.exclusive = this;
        }

        BoolOption(String category, String key, String comment, boolean defaultValue, Runnable onToggle) {
            super(category, key, comment);
            this.onToggle = onToggle;
            this.defaultValue = defaultValue;
            this.value = defaultValue;
        }

        public boolean get() {
            return value;
        }

        /** On the first independent change, copy the group's current world map settings. */
        public boolean toggleMinimap() {
            if (own == null) throw new IllegalStateException(key + " has no minimap setting");
            if (!own.get()) {
                for (BoolOption world : own.members) world.minimapValue.set(world.get());
                own.set(true);
            }
            minimapValue.toggle();
            return minimapValue.get();
        }

        public void toggle() {
            set(!value);
            onToggle.run();
        }

        public void set(boolean value) {
            if (value && exclusive != null) exclusive.set(false);
            this.value = value;
        }

        @Override
        void load(Configuration configuration) {
            set(configuration.getBoolean(key, category, defaultValue, comment));
        }

        @Override
        void save(Configuration configuration) {
            setIfChanged(configuration.get(category, key, defaultValue, comment), get());
        }

        @Override
        public void reset() {
            set(defaultValue);
        }

        @Override
        public boolean isDefault() {
            return get() == defaultValue;
        }
    }

    public static class IntOption extends Option {

        public final int defaultValue, min, step;
        /** The highest value; the theme list's grows with the themes added. */
        public int max;
        private int value;

        IntOption(String category, String key, String comment, int defaultValue, int min, int max, int step) {
            super(category, key, comment);
            this.defaultValue = defaultValue;
            this.value = defaultValue;
            this.min = min;
            this.max = max;
            this.step = step;
        }

        public int get() {
            return value;
        }

        public void set(int value) {
            this.value = Math.max(min, Math.min(max, value));
        }

        @Override
        void load(Configuration configuration) {
            set(configuration.getInt(key, category, defaultValue, min, max, comment));
        }

        @Override
        void save(Configuration configuration) {
            setIfChanged(configuration.get(category, key, defaultValue, comment, min, max), get());
        }

        @Override
        public void reset() {
            set(defaultValue);
        }

        @Override
        public boolean isDefault() {
            return get() == defaultValue;
        }
    }

    /** An int setting shown as a list of named values. */
    public static class ChoiceOption extends IntOption {

        /** Suffixes of the value translation keys: {@code langKey() + "." + values[i]}. */
        public String[] values;

        ChoiceOption(String category, String key, String comment, int defaultValue, String[] values) {
            super(category, key, comment, defaultValue, 0, values.length - 1, 1);
            this.values = values;
        }
    }

    public static class DoubleOption extends Option {

        public final double defaultValue, min, max, step;
        private double value;

        DoubleOption(String category, String key, String comment, double defaultValue, double min, double max,
            double step) {
            super(category, key, comment);
            this.defaultValue = defaultValue;
            this.value = defaultValue;
            this.min = min;
            this.max = max;
            this.step = step;
        }

        public double get() {
            return value;
        }

        public void set(double value) {
            double snapped = Math.round(value / step) * step;
            this.value = Math.max(min, Math.min(max, snapped));
        }

        @Override
        void load(Configuration configuration) {
            set(
                configuration.get(category, key, defaultValue, comment, min, max)
                    .getDouble(defaultValue));
        }

        @Override
        void save(Configuration configuration) {
            setIfChanged(configuration.get(category, key, defaultValue, comment, min, max), get());
        }

        @Override
        public void reset() {
            set(defaultValue);
        }

        @Override
        public boolean isDefault() {
            // Values are snapped to the step, the default may not be.
            return Math.abs(get() - defaultValue) < step / 2;
        }
    }

    /** An RGB color, saved as {@code #RRGGBB}. */
    public static class ColorOption extends Option {

        public final int defaultValue;
        private int value;

        ColorOption(String category, String key, String comment, int defaultValue) {
            super(category, key, comment);
            this.defaultValue = defaultValue;
            this.value = defaultValue;
        }

        public int get() {
            return value;
        }

        public void set(int rgb) {
            this.value = rgb & 0xFFFFFF;
        }

        /** 0x2A313B -> #2A313B. */
        public static String hex(int rgb) {
            return String.format("#%06X", rgb & 0xFFFFFF);
        }

        @Override
        void load(Configuration configuration) {
            String value = configuration.getString(key, category, hex(defaultValue), comment)
                .trim();
            try {
                set(Integer.parseInt(value.startsWith("#") ? value.substring(1) : value, 16));
            } catch (NumberFormatException e) {
                set(defaultValue);
            }
        }

        @Override
        void save(Configuration configuration) {
            setIfChanged(configuration.get(category, key, hex(defaultValue), comment), hex(get()));
        }

        @Override
        public void reset() {
            set(defaultValue);
        }

        @Override
        public boolean isDefault() {
            return get() == (defaultValue & 0xFFFFFF);
        }
    }

    /** A line of text; not on the settings screen. */
    public static class StringOption extends Option {

        public final String defaultValue;
        private String value;

        StringOption(String category, String key, String comment, String defaultValue) {
            super(category, key, comment);
            this.defaultValue = defaultValue;
            this.value = defaultValue;
        }

        public String get() {
            return value;
        }

        public void set(String value) {
            this.value = value;
        }

        @Override
        void load(Configuration configuration) {
            set(
                configuration.getString(key, category, defaultValue, comment)
                    .trim());
        }

        @Override
        void save(Configuration configuration) {
            setIfChanged(configuration.get(category, key, defaultValue, comment), get());
        }

        @Override
        public void reset() {
            set(defaultValue);
        }

        @Override
        public boolean isDefault() {
            return defaultValue.equals(get());
        }
    }

    /**
     * Where the minimap is on screen in fractions of the available space, saved as {@code <key>X} and
     * {@code <key>Y}; the settings screen opens a screen to drag it around.
     */
    public static class PositionOption extends Option {

        public final double defaultX, defaultY;
        private double x, y;

        public double x() {
            return x;
        }

        public double y() {
            return y;
        }

        PositionOption(String category, String key, double defaultX, double defaultY) {
            super(category, key, "Minimap position: 0 = left (top) edge of the screen, 1 = right (bottom) edge.");
            this.defaultX = defaultX;
            this.defaultY = defaultY;
            reset();
        }

        public void set(double x, double y) {
            this.x = Math.max(0, Math.min(1, x));
            this.y = Math.max(0, Math.min(1, y));
        }

        @Override
        void load(Configuration configuration) {
            set(
                configuration.get(category, key + "X", defaultX, comment, 0, 1)
                    .getDouble(defaultX),
                configuration.get(category, key + "Y", defaultY, comment, 0, 1)
                    .getDouble(defaultY));
        }

        @Override
        void save(Configuration configuration) {
            setIfChanged(configuration.get(category, key + "X", defaultX, comment, 0, 1), this.x);
            setIfChanged(configuration.get(category, key + "Y", defaultY, comment, 0, 1), this.y);
        }

        @Override
        public void reset() {
            set(defaultX, defaultY);
        }

        @Override
        public boolean isDefault() {
            return Math.abs(this.x - defaultX) < 1e-4 && Math.abs(this.y - defaultY) < 1e-4;
        }
    }
}
