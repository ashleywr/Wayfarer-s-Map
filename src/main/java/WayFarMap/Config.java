package WayFarMap;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

import net.minecraftforge.common.config.Configuration;

import cpw.mods.fml.common.FMLCommonHandler;

/**
 * Mod settings. Every setting is declared once as an {@link Option}; the list drives loading, saving and the in-game
 * settings screen.
 */
public class Config {

    public static final String CATEGORY_MINIMAP = "minimap";
    public static final String CATEGORY_MAP = "map";
    public static final String CATEGORY_ENTITIES = "entities";
    public static final String CATEGORY_WAYPOINTS = "waypoints";
    public static final String CATEGORY_LOGS = "logs";
    public static final String CATEGORY_PLAYER_MARKER = "playerMarker";
    public static final String CATEGORY_COMMANDS = "commands";
    /** Settings only the server uses (on a dedicated server, its own config); not on the settings screen. */
    public static final String CATEGORY_SERVER = "server";
    /**
     * Tabs of the settings screen splitting the world map's options (still saved under {@link #CATEGORY_MAP}, so
     * nothing set before is lost).
     */
    public static final String TAB_MAP = CATEGORY_MAP, TAB_MAP_2D = "map2d", TAB_MAP_3D = "map3d";
    /** Tab of the mobs' options (saved under {@link #CATEGORY_ENTITIES}, where they were before). */
    public static final String TAB_MOBS = "mobs";
    /** Tab of the options of other mods' layers, from every map (each still saved under its own category). */
    public static final String TAB_MOD_LAYERS = "modLayers";
    /** Categories in the order the settings screen shows them. */
    public static final List<String> CATEGORIES = Collections.unmodifiableList(
        Arrays.asList(
            CATEGORY_MINIMAP,
            TAB_MAP,
            TAB_MAP_2D,
            TAB_MAP_3D,
            TAB_MOD_LAYERS,
            CATEGORY_PLAYER_MARKER,
            TAB_MOBS,
            CATEGORY_WAYPOINTS,
            CATEGORY_COMMANDS,
            CATEGORY_LOGS));

    /** Minimap zoom levels, in GUI pixels per block. */
    public static final double[] MINIMAP_ZOOMS = { 0.125, 0.25, 0.5, 1.0, 2.0, 4.0 };
    /** Fullscreen map zoom levels, in GUI pixels per block. */
    public static final double[] MAP_ZOOMS = { 0.125, 0.25, 0.5, 1.0, 2.0, 4.0, 8.0, 16.0, 32.0, 64.0 };

    /**
     * Buttons of the world map that can be hidden (lang {@code wayfarmap.option.map.button_<name>}); the settings
     * button and the dimension title always stay.
     */
    public static final String[] MAP_BUTTONS = { "waypoints", "stats", "export", "addons", "follow", "light", "caves",
        "modes", "grid", "mobs", "team", "help", "about" };
    private static final BoolOption[] mapButtonShown = new BoolOption[MAP_BUTTONS.length];
    /**
     * Where the world map's buttons are: modern (the dimension's name on the left, view switches in the middle,
     * screens on the right, a bar of mod layers on the left of the map) or classic (screens and a mod layers menu on
     * the left, the name in the middle, view switches on the right).
     */
    public static final int MAP_LAYOUT_MODERN = 0, MAP_LAYOUT_CLASSIC = 1;
    public static final ChoiceOption mapButtonLayout;
    /**
     * The look of the mod's screens: one of the themes of {@code Theme} (0 = graphite, the default), built in or
     * added by a resource pack or the {@code wayfarmap/CustomThemes} folder.
     */
    public static final ChoiceOption uiTheme;
    /**
     * The chosen theme's name ({@link #uiTheme} is its place in the list, which changes as themes are added):
     * "graphite", "nether", or a theme's folder name in {@code CustomThemes}. Empty in a settings file from before.
     */
    public static final StringOption uiThemeName;

    public static final int LIGHT_AUTO = 0, LIGHT_DAY = 1, LIGHT_NIGHT = 2;
    public static final int CAVES_AUTO = 0, CAVES_OFF = 1, CAVES_ON = 2;
    /** How a column solid all through a cave layer is drawn: left empty, a cut in its block's colors, a gray cut. */
    public static final int CAVE_SOLID_BLACK = 0, CAVE_SOLID_CUT = 1, CAVE_SOLID_GRAY = 2;
    public static final int DISPLAY_BLOCKS = 0, DISPLAY_BIOMES = 1, DISPLAY_TOPO = 2;

    public static final BoolOption minimapEnabled;
    public static final IntOption minimapSize;
    /**
     * Where the minimap is: 0 puts it at the left (top) edge of the screen, 1 at the right (bottom) one, in between
     * anywhere on the way. Kept as a share of the free room, so it stays on screen at any window size.
     */
    public static final PositionOption minimapPosition;
    public static final ChoiceOption minimapZoom;
    public static final BoolOption minimapShowCoordinates;
    public static final BoolOption minimapShowBiome;
    public static final int SHAPE_SQUARE = 0, SHAPE_ROUND = 1, SHAPE_DIORAMA = 2;
    public static final ChoiceOption minimapShape;
    /** Resolution limit of the HUD cutout only. Level 1 = 16 pixels per block. */
    public static final IntOption minimapDioramaQuality;
    /** Model size for mobs on the 3D minimap, in percent. Players have their own scale. */
    public static final IntOption minimapDioramaMobScale;
    /** Turn the minimap with the player, so the view direction is always up. */
    public static final BoolOption minimapRotate;
    /** N, E, S and W on the edge of the minimap. */
    public static final BoolOption minimapCompass;
    /** Size of the compass letters, of the text under the minimap (1 = the game's font), and its room from the map. */
    public static final DoubleOption minimapCompassScale, minimapTextScale;
    /** Names of other players and teammates under their heads on the minimap. */
    public static final BoolOption minimapPlayerNames;
    public static final IntOption minimapTextGap;
    /** Frame around the minimap, and the color of its line (RGB). */
    public static final BoolOption minimapFrame;
    public static final int MINIMAP_FRAME_COLOR = 0x2A313B;
    public static final ColorOption minimapFrameColor;
    /** How opaque the minimap's frame is, in percent, and how thick its colored line is, in pixels. */
    public static final IntOption minimapFrameOpacity, minimapFrameWidth;
    /** The minimap's own settings; each group is used only while its switch is on, else the world map's are. */
    public static final BoolOption minimapOwnView, minimapOwnLayers, minimapOwnGrid, minimapOwnMobs;
    public static final int MINIMAP_VIEW_FLAT = 0, MINIMAP_VIEW_BARE = 1, MINIMAP_VIEW_TOPO = 2,
        MINIMAP_VIEW_BIOMES = 3;
    public static final ChoiceOption minimapView, minimapLightMode;
    public static final BoolOption minimapOreVeins, minimapUndergroundFluids, minimapClaims, minimapPowerfails,
        minimapThaumcraftNodes, minimapWireless, minimapChargers, minimapDrones, minimapGuards, minimapOpisTimes,
        minimapOpisLoaded, minimapFlight, minimapPollution;
    public static final BoolOption minimapChunkGrid;
    public static final BoolOption minimapPlayers, minimapHostileMobs, minimapPassiveMobs, minimapAmbientMobs,
        minimapOtherEntities, minimapPets;
    /** Items lying on the ground on the minimap (with its own players and mobs). */
    public static final BoolOption minimapItems;
    /** The player's marker on the world map and the minimap: its look, size (percent), color and outline. */
    public static final int MARKER_ARROW = 0, MARKER_TRIANGLE = 1, MARKER_CHEVRON = 2, MARKER_KITE = 3,
        MARKER_CIRCLE = 4, MARKER_DOT = 5;
    /** The player is marked on the maps at all. */
    public static final BoolOption playerMarkerShown;
    public static final ChoiceOption playerMarkerStyle;
    public static final IntOption playerMarkerScale;
    public static final int PLAYER_MARKER_COLOR = 0xFFFFFF;
    public static final ColorOption playerMarkerColor;
    /** A dark line around the marker, so it shows on light ground too. */
    public static final BoolOption playerMarkerOutline;
    public static final int PLAYER_MARKER_OUTLINE_COLOR = 0x000000;
    public static final ColorOption playerMarkerOutlineColor;
    /** Scale of the mod's screens (screen pixels per GUI pixel), independent of Minecraft's; 0 = auto. */
    public static final ChoiceOption uiScale;
    /** A right click on a text field of the mod's screens clears its text. */
    public static final BoolOption rightClickClearsText;
    /** Language of the mod's texts, whatever the game's is: an index into {@code Lang.CODES} (0 = English). */
    public static final ChoiceOption modLanguage;

    /** Map lighting: {@link #LIGHT_AUTO} follows the day/night cycle. */
    public static final ChoiceOption mapLightMode;
    /** Cave view: {@link #CAVES_AUTO} switches to it while underground. */
    public static final ChoiceOption caveMode;
    /** How solid rock (and blocks filling a whole cave layer) is drawn in cave view: {@link #CAVE_SOLID_BLACK}... */
    public static final ChoiceOption caveSolid;
    /** Surface drawn with block colors, biome colors or colored by height (topography). */
    public static final ChoiceOption mapDisplayMode;
    /** Contour lines on the topography, every so many blocks of height. */
    public static final BoolOption topoContours;
    public static final IntOption topoContourInterval;
    public static final BoolOption chunkGrid;
    /** Lines of the grid: chunk and region borders, or region borders only. */
    public static final int GRID_DEFAULT = 0, GRID_REGIONS = 1, GRID_CHUNKS = 2;
    public static final ChoiceOption gridStyle;
    /** What the unexplored part of the 2D map is drawn with: nothing, diagonal lines or dots. */
    public static final int UNEXPLORED_NONE = 0, UNEXPLORED_LINES = 1, UNEXPLORED_DOTS = 2;
    public static final ChoiceOption unexploredPattern;
    /** A soft shadow on the explored land along its edge, with a faint glow on the unexplored side. */
    public static final BoolOption edgeShadow;
    /** How long the 2D map and the minimap fade from one cave layer (or the surface) to the next, in ms. */
    public static final IntOption layerFadeMs;
    /** A fading line on the maps along the way the player came, this many blocks long. */
    public static final BoolOption playerTrail;
    public static final IntOption playerTrailLength;
    /** How the trail is colored: one color, a rainbow, by speed, by height, or like fire. */
    public static final int TRAIL_SINGLE = 0, TRAIL_RAINBOW = 1, TRAIL_SPEED = 2, TRAIL_HEIGHT = 3, TRAIL_FIRE = 4;
    public static final ChoiceOption playerTrailColorMode;
    public static final int TRAIL_COLOR = 0x4C9AFF;
    public static final ColorOption playerTrailColor;
    /** The trail as a line, a dashed line or dots. */
    public static final int TRAIL_LINE = 0, TRAIL_DASHED = 1, TRAIL_DOTS = 2;
    public static final ChoiceOption playerTrailStyle;
    /** Thickness of the trail, 1 to 4. */
    public static final IntOption playerTrailWidth;
    /** The trail fades out toward its old end. */
    public static final BoolOption playerTrailFade;
    /** Dashes and dots run toward the player and the rainbow shimmers along the trail. */
    public static final BoolOption playerTrailAnimated;
    /** Thickness of the grid's lines in screen pixels, and their colors (RGB; chunk and region borders). */
    public static final IntOption gridLineWidth;
    public static final int GRID_CHUNK_COLOR = 0xFFFFFF, GRID_REGION_COLOR = 0xFFFFFF;
    public static final ColorOption gridChunkColor;
    public static final ColorOption gridRegionColor;
    /** How opaque the grid's lines are, in percent. */
    public static final IntOption gridChunkOpacity, gridRegionOpacity;
    /** The world map always opens at the player instead of where it was closed. */
    public static final BoolOption mapFollowPlayer;
    /** Centering the world map on the player or a teammate glides there instead of jumping. */
    public static final BoolOption mapSmoothCamera;
    /** World map drawn in 3D, as an isometric view like Dynmap's, instead of from above. */
    public static final BoolOption isometric;
    /** On the 3D map the player is drawn as its 3D model instead of the arrow. */
    public static final BoolOption isoPlayerModel;
    /** Side the 3D view looks from: 0 = south-east, 1 = north-east, 2 = north-west, 3 = south-west. */
    public static final int ISO_QUALITY_MAX = 3;
    public static final ChoiceOption isoRotation;
    /** Milliseconds per game tick spent copying chunks' blocks for the 3D map. */
    public static final IntOption isoCaptureMs;
    /** Threads building the 3D map's drawings; 0: all cores but two. */
    public static final IntOption isoWorkers;
    /** Regions (32x32 chunks) of the 3D map unpacked in memory at once at most; 0: 24. */
    public static final IntOption isoRegionsMax;
    /** Memory for the 3D map's unpacked regions, in MB; 0: a sixth of the game's memory (256 MB to 2 GB). */
    public static final IntOption isoRegionMemoryMb;
    /** Keep the blocks of explored chunks, which the 3D map is drawn from. */
    public static final BoolOption record3d;
    /** Keep every block of a chunk down to the bottom of the world, so the 3D map's cut shows caves and ores. */
    public static final BoolOption isoWholeChunks;
    /**
     * Write a detailed log of how chunks get onto the 3D map ({@code .minecraft/wayfarmap/logs/3d-*.log}), for finding
     * why some take long.
     */
    public static final BoolOption log3d;
    /**
     * Write a log of the 3D map while it is open ({@code .minecraft/wayfarmap/logs/view3d-*.log}): views, what is
     * drawn, renderers that failed, holes, colors from afar, OpenGL errors; for catching what it draws wrong.
     */
    public static final BoolOption logView3d;
    /**
     * Write a detailed log of the flat map ({@code .minecraft/wayfarmap/logs/2d-*.log}): chunks scanned, regions read,
     * saved and drawn, for finding what is slow or wrong.
     */
    public static final BoolOption log2d;
    /** {@code /wf chunkload}: server milliseconds per tick for loading and generating chunks. */
    public static final IntOption chunkloadServerMs;
    /** Server: every player's map goes into one shared map, whatever their team. Waypoints stay per team. */
    public static final BoolOption shareMapWithEveryone;
    public static final IntOption maxChunkloadRadius;
    public static final IntOption dailyBackfillChunks;
    /** Server: when the shared map is first used, the maps teams gathered before are copied into it. */
    public static final BoolOption mergeTeamMapsIntoShared;
    /** {@code /wf chunkload}: chunks per side of a batch (a new command takes it). */
    public static final IntOption chunkloadBatch;
    /**
     * The world map's area loading view: the chunks picked (and loading all saved ones, deleting) are for the 3D map
     * too, whatever {@link #record3d} is.
     */
    public static final BoolOption chunkload3d;
    /** The world map's area loading view: the mouse keys are shown under the toolbar's legend. */
    public static final BoolOption chunkloadHints;
    /** {@code /wf chunkload}: client milliseconds per tick for mapping a batch's chunks. */
    public static final IntOption chunkloadClientMs;
    /** VisualProspecting layers (only used when it is installed). */
    public static final BoolOption showOreVeins;
    /** Ore vein names on the world map: always (those that don't overlap), or only the one under the mouse. */
    public static final ChoiceOption oreLabels;
    /** Longest ore vein name on the world map, in pixels; longer ones end with '...'. */
    public static final IntOption oreLabelMaxWidth;
    public static final BoolOption showUndergroundFluids;
    /** ServerUtilities claims layer on the world map (only used when it is installed). */
    public static final BoolOption showClaims;
    public static final BoolOption showPowerfails;
    public static final BoolOption showThaumcraftNodes;
    /** AE2 wireless access point coverage (only used when AE2 is installed). */
    public static final BoolOption showWireless;
    /** The thin ring of the full range around the coverage circles, besides the slice at the player's height. */
    public static final BoolOption wirelessFullRange;
    /** GregTech and EnderIO wireless chargers (only used when either is installed), and their full range ring. */
    public static final BoolOption showChargers, chargersFullRange;
    /** GregTech's drone centres (only used when GregTech has them), and their full range ring. */
    public static final BoolOption showDrones, dronesFullRange;
    /** Monster Repellators and Magnum Torches (only used when either is installed), and their full range ring. */
    public static final BoolOption showGuards, guardsFullRange;
    /** GregTech pollution of each chunk, as the server tells, on the maps. */
    public static final BoolOption showPollution;
    /** How often the server is asked for the pollution around the player while it is shown, in seconds. */
    public static final IntOption pollutionRefresh;
    /** Pollution drawn as squares of chunks, or as a smooth cloud blending the chunks into each other. */
    public static final int POLLUTION_CHUNKS = 0, POLLUTION_SMOOTH = 1;
    public static final ChoiceOption pollutionStyle;
    /** Opis' chunk update times and loaded chunks (only used when Opis is installed). */
    public static final BoolOption showOpisTimes, showOpisLoaded;
    /** How often the server is asked for them while shown, in seconds. */
    public static final IntOption opisRefresh;
    /** MagLev Pylons and Thaumostatic Spires (only used when either is installed), and their full range outline. */
    public static final BoolOption showFlight, flightFullRange;
    /** Share the explored map with the ServerUtilities team (where the server has the mod). */
    public static final BoolOption shareMapWithTeam;
    public static final BoolOption useTextureColors;
    /** Clear glass shows what is under it, lightly tinted with the glass color. */
    public static final BoolOption seeThroughGlass;
    /**
     * Saturation and contrast of biome-tinted colors on the 2D map (grass, leaves, water): 1 = the game's own, below 1
     * more muted, above 1 more vivid.
     */
    public static final DoubleOption biomeColorSaturation;
    /** Grass and flowers drawn on the flat map (off: the block under them shows, the "2D map without plants"). */
    public static final BoolOption showPlants;
    public static final IntOption chunksScannedPerTick;
    public static final IntOption autosaveIntervalSeconds;

    public static final BoolOption showOtherPlayers;
    /** Hostile mobs (red). */
    public static final BoolOption showHostileMobs;
    /** Neutral mobs: animals and the like (grey). */
    public static final BoolOption showPassiveMobs;
    /** Ambient mobs: bats and the like (purple). */
    public static final BoolOption showAmbientMobs;
    /** Friendly mobs: villagers, traders, golems (green). */
    public static final BoolOption showOtherEntities;
    /** Tamed mobs (blue). */
    public static final BoolOption showPets;
    /** Width of the colored outline along mob icons, in screen pixels. */
    public static final IntOption mobFrameWidth;
    /** Outline opacity and icon size, in percent. */
    public static final IntOption mobFrameOpacity, mobIconScale;
    /** A small arrow at the mob's icon pointing where it looks. */
    public static final BoolOption mobFacing;
    /** Names of pets (given with a name tag) under their icon. */
    public static final BoolOption petNames;
    /** Names given with a name tag under the icons of hostile, neutral, ambient and friendly mobs. */
    public static final BoolOption hostileNames, neutralNames, ambientNames, friendlyNames;

    /**
     * The item radar: items lying on the ground near the player (what was dropped clearing out an ore vein), off by
     * default.
     */
    public static final BoolOption showItems;
    /** On joining a world, tell in the chat whether a new version is out: 0 = never, 1 = only then, 2 = always. */
    public static final ChoiceOption updateCheck;
    /** Experience orbs too, as green dots. */
    public static final BoolOption itemXpOrbs;
    /** Items of the same kind lying together are one icon with their count. */
    public static final BoolOption itemGroup;
    /** Icons blink when their item is about to vanish. */
    public static final BoolOption itemDespawnBlink;
    /** The items of {@link #itemJunk} are left out. */
    public static final BoolOption itemHideJunk;
    /** How far from the player items are shown, in blocks. */
    public static final IntOption itemRange;
    /** Items are shown once they have been on the ground this many ticks (not those one just threw). */
    public static final IntOption itemMinAge;
    /** Size of item icons, in percent of the usual size. */
    public static final IntOption itemIconScale;
    public static final String DEFAULT_ITEM_JUNK = "minecraft:cobblestone, minecraft:stone, minecraft:dirt, "
        + "minecraft:gravel, minecraft:sand, minecraft:netherrack, minecraft:end_stone, minecraft:flint, "
        + "minecraft:rotten_flesh, minecraft:bone, minecraft:string, minecraft:arrow, minecraft:spider_eye, "
        + "minecraft:sapling, gregtech:gt.blockgranites, gregtech:gt.blockstones";
    /** Items the radar leaves out: registry names, optionally with :meta, separated by commas. */
    public static final StringOption itemJunk;

    public static final BoolOption entityIcons;
    public static final IntOption entityIconLimit;
    public static final IntOption entityVerticalRange;

    public static final BoolOption waypointsInWorld;
    public static final BoolOption waypointsOnMinimap;
    /** Size of waypoint markers on the minimap, in GUI pixels. */
    public static final IntOption minimapWaypointSize;
    /** When waypoint names show: always, or only for the one under the mouse (in the world: looked at). */
    public static final int LABELS_ALWAYS = 0, LABELS_HOVER = 1;
    /** Waypoint names on the world map (2D and 3D): always, or only the one under the mouse. */
    public static final ChoiceOption waypointMapLabels;
    /** Waypoint names in the world: always, or only for the one the crosshair is on (the icon alone before). */
    public static final ChoiceOption waypointWorldLabels;
    /** How far off a waypoint's icon the crosshair may be for its name to show, in degrees. */
    public static final IntOption waypointLookZone;
    public static final IntOption waypointMaxDistance;
    public static final DoubleOption waypointScale;
    public static final DoubleOption waypointMinScale;
    /** In-world waypoints fade out when the player comes near: in full from fadeStart blocks, gone at fadeEnd. */
    public static final BoolOption waypointFadeNear;
    public static final IntOption waypointFadeStart, waypointFadeEnd;
    public static final IntOption waypointLabelMaxWidth;
    /** In the world, the distance is written right of the waypoint's name instead of on a line under it. */
    public static final BoolOption waypointDistanceInline;
    public static final BoolOption deathWaypoints;
    public static final IntOption deathWaypointsKeep;
    /** With OpenBlocks: the death waypoint is removed once the player's grave there is gone (emptied or broken). */
    public static final BoolOption deathWaypointsGrave;
    /** How a tracked ore vein or Thaumcraft node shows in the world: its marker, or the marker and a beam. */
    public static final int TRACKED_MARKER = 0, TRACKED_BEAM = 1;
    public static final ChoiceOption trackedStyle;
    /** Waypoints teammates share are shown as they come; a waypoint group can say otherwise for itself. */
    public static final BoolOption teamWaypointsShown;

    public static final List<Option> OPTIONS = new ArrayList<>();

    /** Section of the settings screen the options declared next are shown under. */
    private static String currentGroup = "";
    /** Switch the options declared next depend on (shown under it), or null. */
    private static BoolOption currentParent;
    /** Tab the options declared next are shown on, or null for their category's (see {@link #tab}). */
    private static String currentTab;
    /** When the options declared next mean anything (see {@link #when}), or null for always. */
    private static BooleanSupplier currentCondition;

    static {
        String c = CATEGORY_MINIMAP;
        group("general");
        parent(null);
        minimapEnabled = bool(c, "enabled", "Show the minimap on the HUD.", true);
        parent(minimapEnabled);
        minimapPosition = add(new PositionOption(c, "position", 1.0, 0.0));
        minimapSize = integer(c, "size", "Minimap size in GUI pixels.", 100, 48, 256, 4);
        group("mapView");
        parent(minimapEnabled);
        minimapShape = choice(
            c,
            "shape",
            "Minimap shape: 0 = square, 1 = round, 2 = local 3D diorama.",
            SHAPE_SQUARE,
            new String[] { "square", "round", "diorama" });
        minimapDioramaQuality = integer(
            c,
            "dioramaQuality",
            "Diorama rendering detail: 0 = 8, 1 = 16, 2 = 32, 3 = 64 pixels per block at most.",
            1,
            0,
            ISO_QUALITY_MAX,
            1);
        minimapDioramaMobScale = integer(
            c,
            "dioramaMobScale",
            "Size of mob models in the 3D minimap, as a percentage of their original size.",
            65,
            30,
            150,
            5);
        minimapZoom = choice(
            c,
            "zoomLevel",
            "Minimap zoom level index (0 = farthest: 1 pixel for 8 blocks).",
            3,
            new String[] { "z8", "z4", "z0", "z1", "z2", "z3" });
        minimapRotate = bool(
            c,
            "rotate",
            "Turn the minimap with the player so the view direction is always up.",
            false);
        group("compass");
        parent(minimapEnabled);
        minimapCompass = bool(c, "compass", "Show N, E, S and W on the edge of the minimap.", true);
        parent(minimapCompass);
        minimapCompassScale = decimal(
            c,
            "compassScale",
            "Size of the N, E, S and W letters: 1.0 = the game's font.",
            1.0,
            0.5,
            3.0,
            0.1);
        group("frame");
        parent(minimapEnabled);
        minimapFrame = bool(c, "frame", "Draw a frame around the minimap.", true);
        parent(minimapFrame);
        minimapFrameColor = color(c, "frameColor", "Color of the minimap frame, as #RRGGBB.", MINIMAP_FRAME_COLOR);
        minimapFrameOpacity = integer(
            c,
            "frameOpacity",
            "How opaque the minimap frame is, in percent: lower lets the world show through it.",
            100,
            0,
            100,
            5);
        minimapFrameWidth = integer(
            c,
            "frameWidth",
            "Thickness of the minimap frame's colored line, in pixels.",
            1,
            1,
            3,
            1);
        group("info");
        parent(minimapEnabled);
        minimapShowCoordinates = bool(c, "showCoordinates", "Show coordinates under the minimap.", true);
        minimapShowBiome = bool(c, "showBiome", "Show the current biome under the minimap.", true);
        minimapPlayerNames = bool(
            c,
            "playerNames",
            "Names of other players and teammates under their heads on the minimap.",
            true);
        // Only while there is text under the minimap.
        when(() -> minimapShowCoordinates.get() || minimapShowBiome.get());
        minimapTextScale = decimal(
            c,
            "textScale",
            "Size of the coordinates and the biome under the minimap: 1.0 = the game's font.",
            1.0,
            0.5,
            2.0,
            0.25);
        minimapTextGap = integer(
            c,
            "textGap",
            "Room between the minimap and the text under it, in pixels.",
            3,
            0,
            16,
            1);

        group("ownView");
        parent(minimapEnabled);
        minimapOwnView = bool(c, "ownView", "The minimap has its own map view instead of the world map's.", false);
        parent(minimapOwnView);
        minimapView = choice(
            c,
            "view",
            "Minimap view: 0 = 2D, 1 = 2D without plants (also hides diorama plants), 2 = topography, 3 = biomes.",
            MINIMAP_VIEW_FLAT,
            new String[] { "flat", "bare", "topo", "biomes" });
        minimapLightMode = choice(
            c,
            "light",
            "Minimap lighting: 0 = follow the day/night cycle, 1 = always day, 2 = always night.",
            LIGHT_AUTO,
            new String[] { "auto", "day", "night" });
        tab(TAB_MOD_LAYERS);
        group("ownLayers");
        parent(minimapEnabled);
        minimapOwnLayers = bool(
            c,
            "ownLayers",
            "The minimap has its own choice of mod layers instead of the world map's.",
            false);
        parent(minimapOwnLayers);
        minimapOreVeins = bool(c, "layerOreVeins", "Ore veins on the minimap.", true);
        minimapUndergroundFluids = bool(c, "layerUndergroundFluids", "Underground fluids on the minimap.", false);
        minimapUndergroundFluids.exclude(minimapOreVeins);
        minimapClaims = bool(c, "layerClaims", "Chunk claims on the minimap.", false);
        minimapPowerfails = bool(c, "layerPowerfails", "GregTech power failures on the minimap.", true);
        minimapThaumcraftNodes = bool(c, "layerThaumcraftNodes", "Thaumcraft nodes on the minimap.", true);
        minimapWireless = bool(c, "layerWireless", "AE2 wireless access point coverage on the minimap.", true);
        minimapChargers = bool(c, "layerChargers", "GregTech and EnderIO wireless chargers on the minimap.", true);
        minimapDrones = bool(c, "layerDrones", "GregTech drone centres on the minimap.", true);
        minimapGuards = bool(
            c,
            "layerGuards",
            "Monster Repellators, Magnum Torches and Chandeliers on the minimap.",
            true);
        minimapPollution = bool(c, "layerPollution", "GregTech pollution of the chunks on the minimap.", false);
        minimapOpisTimes = bool(c, "layerOpisTimes", "Opis chunk update times on the minimap.", false);
        minimapOpisLoaded = bool(c, "layerOpisLoaded", "Opis loaded chunks on the minimap.", false);
        minimapFlight = bool(c, "layerFlight", "MagLev Pylons and Thaumostatic Spires on the minimap.", true);
        tab(null);
        group("ownGrid");
        parent(minimapEnabled);
        minimapOwnGrid = bool(
            c,
            "ownGrid",
            "The minimap has its own chunk grid switch instead of the world map's.",
            false);
        parent(minimapOwnGrid);
        minimapChunkGrid = bool(c, "grid", "Chunk borders on the minimap.", false);
        group("ownMobs");
        parent(minimapEnabled);
        minimapOwnMobs = bool(
            c,
            "ownMobs",
            "The minimap has its own choice of players and mobs instead of the world map's.",
            false);
        parent(minimapOwnMobs);
        minimapPlayers = bool(c, "mobsPlayers", "Other players on the minimap.", true);
        minimapHostileMobs = bool(c, "mobsHostile", "Hostile mobs on the minimap.", true);
        minimapPassiveMobs = bool(c, "mobsPassive", "Neutral mobs on the minimap.", true);
        minimapAmbientMobs = bool(c, "mobsAmbient", "Ambient mobs on the minimap.", true);
        minimapOtherEntities = bool(c, "mobsFriendly", "Friendly mobs on the minimap.", true);
        minimapPets = bool(c, "mobsPets", "Tamed mobs on the minimap.", true);
        minimapItems = bool(c, "mobsItems", "Items lying on the ground on the minimap.", false);
        c = CATEGORY_MAP;
        tab(TAB_MAP);
        group("language");
        parent(null);
        modLanguage = choice(
            c,
            "language",
            "Language of the mod's texts, whatever Minecraft's is: 0 = English, 1 = Russian, 2 = Ukrainian, "
                + "3 = Chinese.",
            0,
            new String[] { "en_US", "ru_RU", "uk_UA", "zh_CN" });
        group("theme");
        parent(null);
        uiTheme = choice(
            c,
            "theme",
            "Look of the mod's screens: 0 = graphite, 1 = forest, 2 = nether, 3 = ocean, 4 = end, 5 = desert, "
                + "6 = snow (light), 7 = vanilla (like Minecraft's own); higher numbers are the themes added by "
                + "resource packs and the wayfarmap/CustomThemes folder. The theme is kept by its name (themeName).",
            0,
            new String[] { "graphite", "forest", "nether", "ocean", "end", "desert", "snow", "vanilla" });
        uiThemeName = add(
            new StringOption(
                c,
                "themeName",
                "Name of the chosen theme: a built-in one (graphite, forest, nether, ocean, end, desert, snow, "
                    + "vanilla) or the folder of a theme in .minecraft/wayfarmap/CustomThemes.",
                ""));
        OPTIONS.get(OPTIONS.size() - 1).inSettings = false;
        group("general");
        parent(null);
        uiScale = choice(
            c,
            "uiScale",
            "Scale of the map and the mod's screens, independent of Minecraft's GUI scale: "
                + "0 = auto (fits the window), 1-6 = fixed.",
            0,
            new String[] { "auto", "s1", "s2", "s3", "s4", "s5", "s6" });
        rightClickClearsText = bool(
            c,
            "rightClickClearsText",
            "Clear a text field of the mod's screens (a search, a name) by right-clicking it.",
            true);
        updateCheck = choice(
            c,
            "updateCheck",
            "On joining a world, tell in the chat whether a new version of the mod is out on GitHub: 0 = never, "
                + "1 = only when a new one is out, 2 = always (also that this one is the latest).",
            2,
            new String[] { "off", "new", "always" });
        group("navigation");
        parent(null);
        mapFollowPlayer = bool(
            c,
            "followPlayer",
            "The world map always opens at the player. If false, it opens where it was closed.",
            false);
        mapSmoothCamera = bool(
            c,
            "smoothCamera",
            "Centering the map on the player or a teammate glides there instead of jumping.",
            true);
        group("buttons");
        mapButtonLayout = choice(
            c,
            "buttonLayout",
            "Where the world map's buttons are: 0 = modern (name on the left, view switches in the middle, mod layers "
                + "as a bar on the left of the map), 1 = classic (screens and a mod layers menu on the left, name "
                + "in the middle, view switches on the right).",
            MAP_LAYOUT_CLASSIC,
            new String[] { "modern", "classic" });
        for (int i = 0; i < MAP_BUTTONS.length; i++) {
            mapButtonShown[i] = bool(
                c,
                "button_" + MAP_BUTTONS[i],
                "Show the " + MAP_BUTTONS[i] + " button on the world map.",
                true);
        }
        tab(TAB_MAP_2D);
        group("view");
        parent(null);
        mapDisplayMode = choice(
            c,
            "displayMode",
            "Surface map colors: 0 = blocks, 1 = biomes, 2 = topography (colored by height).",
            DISPLAY_BLOCKS,
            new String[] { "blocks", "biomes", "topo" });
        // Contour lines are only drawn on the topography.
        when(() -> mapDisplayMode.get() == DISPLAY_TOPO);
        topoContours = bool(c, "topoContours", "Contour lines on the topography.", true);
        parent(topoContours);
        topoContourInterval = integer(
            c,
            "topoContourInterval",
            "Blocks of height between two contour lines of the topography.",
            4,
            2,
            32,
            2);
        parent(null);
        when(null);
        mapLightMode = choice(
            c,
            "lightMode",
            "Map lighting: 0 = follow the day/night cycle, 1 = always day, 2 = always night.",
            LIGHT_AUTO,
            new String[] { "auto", "day", "night" });
        caveMode = choice(
            c,
            "caveMode",
            "Cave view: 0 = automatic while underground, 1 = off, 2 = always.",
            CAVES_AUTO,
            new String[] { "auto", "off", "on" });
        caveSolid = choice(
            c,
            "caveSolid",
            "Cave view, where the cave layer is solid all through (rock, a machine standing on the floor of a base): "
                + "0 = black (nothing drawn), 1 = a cut at the top of the layer in the blocks' colors, darker, "
                + "2 = the same cut in gray. Applies as chunks are rescanned.",
            CAVE_SOLID_BLACK,
            new String[] { "black", "cut", "gray" });
        layerFadeMs = integer(
            c,
            "layerFadeMs",
            "Fade between cave layers and the surface on the 2D map and the minimap, in ms; 0 = at once.",
            300,
            0,
            1000,
            50);
        group("colors");
        parent(null);
        useTextureColors = bool(
            c,
            "useTextureColors",
            "Color the map with the average color of block textures. If false, vanilla map colors are used.",
            true);
        biomeColorSaturation = decimal(
            c,
            "biomeColorSaturation",
            "Saturation and contrast of biome-tinted colors (grass, leaves, water) on the 2D map: 1.0 = the game's "
                + "own colors, lower is more muted, higher more vivid. Transitions between biomes stay smooth. "
                + "Applies as chunks are rescanned.",
            1.0,
            0.5,
            2.0,
            0.05);
        seeThroughGlass = bool(
            c,
            "seeThroughGlass",
            "Show what is under glass, lightly tinted with the glass color. Applies as chunks are rescanned.",
            true);
        showPlants = bool(
            c,
            "showPlants",
            "Draw grass and flowers on the 2D map and on the surface of the 3D minimap when it follows the map view. "
                + "Older 2D areas may keep plants until mapped again.",
            true);
        group("explored");
        parent(null);
        unexploredPattern = choice(
            c,
            "unexploredPattern",
            "Unexplored land on the 2D map and the minimap: 0 = plain, 1 = diagonal lines, 2 = dots.",
            UNEXPLORED_NONE,
            new String[] { "none", "lines", "dots" });
        edgeShadow = bool(
            c,
            "edgeShadow",
            "A soft shadow along the edge of the explored land on the 2D map and the minimap.",
            false);
        group("grid");
        parent(null);
        chunkGrid = bool(c, "chunkGrid", "Draw chunk borders on the world map and the minimap.", false);
        parent(chunkGrid);
        gridStyle = choice(
            c,
            "gridStyle",
            "Lines of the grid: 0 = chunk and region borders, 1 = region borders (every 512 blocks) only,"
                + " 2 = chunk borders only, at any zoom.",
            GRID_DEFAULT,
            new String[] { "default", "regions", "chunks" });
        gridLineWidth = integer(c, "gridLineWidth", "Thickness of the grid's lines in screen pixels.", 1, 1, 8, 1);
        gridChunkColor = color(
            c,
            "gridChunkColor",
            "Color of the chunk borders of the grid, as #RRGGBB.",
            GRID_CHUNK_COLOR);
        gridChunkOpacity = integer(
            c,
            "gridChunkOpacity",
            "Opacity of the chunk borders of the grid, in percent.",
            20,
            5,
            100,
            5);
        gridRegionColor = color(
            c,
            "gridRegionColor",
            "Color of the region borders (every 512 blocks) of the grid, as #RRGGBB.",
            GRID_REGION_COLOR);
        gridRegionOpacity = integer(
            c,
            "gridRegionOpacity",
            "Opacity of the region borders of the grid, in percent.",
            45,
            5,
            100,
            5);
        group("trail");
        parent(null);
        playerTrail = bool(
            c,
            "playerTrail",
            "A fading line on the 2D map and the minimap along the way the player came.",
            false);
        parent(playerTrail);
        playerTrailLength = integer(
            c,
            "playerTrailLength",
            "Length of the player's trail, in blocks.",
            400,
            100,
            2000,
            100);
        playerTrailColorMode = choice(
            c,
            "playerTrailColorMode",
            "Colors of the trail: 0 = one color, 1 = rainbow, 2 = by speed, 3 = by height, 4 = fire.",
            TRAIL_SINGLE,
            new String[] { "single", "rainbow", "speed", "height", "fire" });
        when(() -> playerTrailColorMode.get() == TRAIL_SINGLE);
        playerTrailColor = color(
            c,
            "playerTrailColor",
            "Color of the trail when it has one color, as #RRGGBB.",
            TRAIL_COLOR);
        when(null);
        playerTrailStyle = choice(
            c,
            "playerTrailStyle",
            "Look of the trail: 0 = line, 1 = dashed line, 2 = dots.",
            TRAIL_LINE,
            new String[] { "line", "dashed", "dots" });
        playerTrailWidth = integer(c, "playerTrailWidth", "Thickness of the trail, 1 to 4.", 2, 1, 4, 1);
        playerTrailFade = bool(c, "playerTrailFade", "The trail fades out toward its old end.", true);
        playerTrailAnimated = bool(
            c,
            "playerTrailAnimated",
            "Dashes and dots run toward the player, and the rainbow shimmers along the trail.",
            true);
        tab(TAB_MAP_3D);
        group("iso");
        parent(null);
        isometric = bool(
            c,
            "isometric",
            "Show the world map in 3D (isometric, like Dynmap) instead of from above.",
            false);
        parent(isometric);
        isoRotation = choice(
            c,
            "isoRotation",
            "Side the 3D world map is looked at from: 0 = south-east, 1 = north-east, 2 = north-west, "
                + "3 = south-west.",
            0,
            new String[] { "se", "ne", "nw", "sw" });
        parent(null);
        isoPlayerModel = bool(
            c,
            "isoPlayerModel",
            "Show the player as its 3D model (skin, armor, walking) on the 3D map instead of the arrow.",
            true);
        group("record");
        parent(null);
        record3d = bool(
            c,
            "record3d",
            "Keep the blocks of explored chunks for the 3D world map (dim<id>/blocks, a few MB per region).",
            false);
        parent(record3d);
        isoWholeChunks = bool(
            c,
            "isoWholeChunks",
            "Keep every block of a chunk down to the bottom of the world (caves, ores), so the 3D map can be cut open "
                + "anywhere. Takes more room on disk.",
            true);
        isoCaptureMs = integer(
            c,
            "isoCaptureMs",
            "Milliseconds per game tick spent copying the blocks of chunks for the 3D map. More puts new chunks on "
                + "the 3D map sooner but may cost frames while flying over new land.",
            5,
            1,
            20,
            1);
        isoWorkers = integer(
            c,
            "isoWorkers",
            "Threads building the 3D map's drawings from the unpacked blocks; 0 = all processor cores but two. "
                + "Takes effect when the map is next opened in a world.",
            0,
            0,
            32,
            1);
        isoRegionsMax = integer(
            c,
            "isoRegionsMax",
            "Regions (32x32 chunks) of the 3D map kept unpacked in memory at once at most; 0 = 24. At least 4.",
            0,
            0,
            256,
            1);
        isoRegionMemoryMb = integer(
            c,
            "isoRegionMemoryMb",
            "Memory for the 3D map's unpacked regions, in MB; 0 = a sixth of the game's memory (256 MB to 2 GB). "
                + "A region kept whole down to bedrock can take up to 256 MB.",
            0,
            0,
            8192,
            64);
        tab(TAB_MOD_LAYERS);
        group("oreVeins");
        parent(null);
        showOreVeins = bool(c, "oreVeins", "Show ore veins prospected with VisualProspecting (if installed).", true);
        parent(showOreVeins);
        oreLabels = choice(
            c,
            "oreLabels",
            "Ore vein names on the world map: always (those that would overlap others are left out), or only for the "
                + "vein under the mouse.",
            0,
            new String[] { "always", "hover" });
        oreLabelMaxWidth = integer(
            c,
            "oreLabelMaxWidth",
            "Maximum width of ore vein names on the world map, in pixels; longer names end with '...'.",
            100,
            30,
            300,
            10);
        parent(null);
        showUndergroundFluids = bool(
            c,
            "undergroundFluids",
            "Show underground fluids prospected with VisualProspecting (if installed).",
            false);
        showUndergroundFluids.exclude(showOreVeins);
        showClaims = bool(c, "claims", "Show ServerUtilities chunk claims on the world map (if installed).", false);
        showPowerfails = bool(
            c,
            "powerfails",
            "Show GregTech power failures on the world map and the minimap (if GregTech has them).",
            true);
        showThaumcraftNodes = bool(
            c,
            "thaumcraftNodes",
            "Show the Thaumcraft aura nodes found with TCNodeTracker on the maps (if installed).",
            true);
        group("wireless");
        parent(null);
        showWireless = bool(
            c,
            "wireless",
            "Show the coverage of AE2 wireless access points on the maps (if installed).",
            true);
        parent(showWireless);
        wirelessFullRange = bool(
            c,
            "wirelessFullRange",
            "A thin ring of the full range around the coverage circles, besides the filled slice at the player's "
                + "height.",
            true);
        group("chargers");
        parent(null);
        showChargers = bool(
            c,
            "chargers",
            "Show where GregTech and EnderIO wireless chargers charge your items, on the maps (if installed).",
            true);
        parent(showChargers);
        chargersFullRange = bool(
            c,
            "chargersFullRange",
            "A thin ring of the full range around the chargers' circles, besides the filled slice at the player's "
                + "height.",
            true);
        group("drones");
        parent(null);
        showDrones = bool(
            c,
            "drones",
            "Show where GregTech drone centres reach the drone downlink modules, on the maps (if GregTech has them).",
            true);
        parent(showDrones);
        dronesFullRange = bool(
            c,
            "dronesFullRange",
            "A thin ring of the full range around the drone centres' circles, besides the filled slice at the "
                + "player's height.",
            true);
        parent(null);
        group("guards");
        showGuards = bool(
            c,
            "guards",
            "Show where GregTech Monster Repellators and Extra Utilities Magnum Torches and Chandeliers keep monsters "
                + "from spawning, on the maps (if either is installed).",
            true);
        parent(showGuards);
        guardsFullRange = bool(
            c,
            "guardsFullRange",
            "A thin ring of the full range around the circles of mob protection, besides the filled slice at the "
                + "player's height.",
            true);
        parent(null);
        group("pollution");
        showPollution = bool(
            c,
            "pollution",
            "Show GregTech pollution on the maps: each chunk tinted by what it does, at GregTech's own limits "
                + "(the server must have the mod; it tells the loaded chunks around the player).",
            false);
        parent(showPollution);
        pollutionRefresh = integer(
            c,
            "pollutionRefresh",
            "How often the server is asked for the pollution around the player while it is shown, in seconds.",
            5,
            2,
            60,
            1);
        pollutionStyle = choice(
            c,
            "pollutionStyle",
            "How pollution looks: 0 = a square for each chunk, 1 = a smooth cloud blending the chunks into each other.",
            POLLUTION_CHUNKS,
            new String[] { "chunks", "smooth" });
        parent(null);
        group("opis");
        showOpisTimes = bool(
            c,
            "opisTimes",
            "Show the slowest chunks of the last Opis run on the maps (if installed; the server answers only players "
                + "with Opis rights).",
            false);
        showOpisLoaded = bool(
            c,
            "opisLoaded",
            "Show the chunks the server has loaded, as Opis knows them, on the maps (if installed; the server answers "
                + "only players with Opis rights).",
            false);
        opisRefresh = integer(
            c,
            "opisRefresh",
            "How often the server is asked for Opis' chunks while they are shown, in seconds. Each time it goes "
                + "through everything it has loaded or timed, so less often is easier on the server.",
            10,
            2,
            300,
            1);
        group("flight");
        showFlight = bool(
            c,
            "flight",
            "Show where GregTech MagLev Pylons let players fly and Automagy Thaumostatic Spires refuel thaumostatic "
                + "harnesses, on the maps (if either is installed).",
            true);
        parent(showFlight);
        flightFullRange = bool(
            c,
            "flightFullRange",
            "A thin outline of a MagLev Pylon's whole square where your height is out of its reach.",
            true);
        parent(null);
        tab(TAB_MAP_2D);
        group("data");
        parent(null);
        chunksScannedPerTick = integer(
            c,
            "chunksScannedPerTick",
            "How many loaded chunks may be scanned into the map per client tick.",
            16,
            1,
            64,
            1);
        autosaveIntervalSeconds = integer(
            c,
            "autosaveIntervalSeconds",
            "How often explored map data is written to disk.",
            60,
            10,
            600,
            10);
        shareMapWithTeam = bool(
            c,
            "shareWithTeam",
            "Share the explored map with your ServerUtilities team, on servers that have this mod too.",
            true);

        tab(null);
        c = CATEGORY_PLAYER_MARKER;
        group("look");
        parent(null);
        playerMarkerShown = bool(
            c,
            "shown",
            "Show the player on the maps. Off: no marker, arrow or 3D model of the player at all.",
            true);
        parent(playerMarkerShown);
        playerMarkerStyle = choice(
            c,
            "style",
            "Look of the player on the maps: 0 = arrow, 1 = triangle, 2 = chevron, 3 = kite, 4 = circle with a nose, "
                + "5 = dot.",
            MARKER_ARROW,
            new String[] { "arrow", "triangle", "chevron", "kite", "circle", "dot" });
        playerMarkerScale = integer(
            c,
            "scale",
            "Size of the player marker, in percent of the usual size.",
            100,
            50,
            300,
            10);
        playerMarkerColor = color(c, "color", "Color of the player marker, as #RRGGBB.", PLAYER_MARKER_COLOR);
        playerMarkerOutline = bool(
            c,
            "outline",
            "Dark outline around the player marker, so it shows on light ground too.",
            true);
        parent(playerMarkerOutline);
        playerMarkerOutlineColor = color(
            c,
            "outlineColor",
            "Color of the player marker's outline, as #RRGGBB.",
            PLAYER_MARKER_OUTLINE_COLOR);

        c = CATEGORY_ENTITIES;
        group("shown");
        parent(null);
        showOtherPlayers = bool(c, "showOtherPlayers", "Show other players on the maps.", true);
        // The mobs' own tab; still saved under the entities, where they were before.
        tab(TAB_MOBS);
        group("shown");
        showHostileMobs = bool(c, "showHostileMobs", "Show hostile mobs on the maps (red frame).", true);
        showPassiveMobs = bool(
            c,
            "showPassiveMobs",
            "Show neutral mobs: cows, sheep and other animals (grey frame).",
            true);
        showAmbientMobs = bool(c, "showAmbientMobs", "Show ambient mobs: bats and the like (purple frame).", true);
        showOtherEntities = bool(
            c,
            "showOtherEntities",
            "Show friendly mobs: villagers, traders, golems (green frame).",
            true);
        showPets = bool(c, "showPets", "Show tamed mobs (blue frame).", true);
        entityVerticalRange = integer(
            c,
            "verticalRange",
            "Only show mobs at most this many blocks above or below you; those below fade out the lower they are.",
            32,
            4,
            256,
            4);
        group("icons");
        parent(null);
        entityIcons = bool(c, "icons", "Draw mobs as a small icon of their face instead of dots.", true);
        parent(entityIcons);
        entityIconLimit = integer(
            c,
            "iconLimit",
            "Only the nearest this many mobs get an icon, the rest are dots.",
            128,
            4,
            256,
            4);
        mobFrameWidth = integer(
            c,
            "frameWidth",
            "Width of the colored outline along mob icons, in screen pixels. 0 turns the outline off.",
            1,
            0,
            3,
            1);
        // Only with a visible outline.
        when(() -> mobFrameWidth.get() > 0);
        mobFrameOpacity = integer(
            c,
            "frameOpacity",
            "How opaque the colored outline along mob icons is, in percent.",
            100,
            10,
            100,
            5);
        when(null);
        mobIconScale = integer(c, "iconScale", "Size of mob icons, in percent of the usual size.", 100, 50, 250, 10);
        mobFacing = bool(c, "facing", "A small arrow at each mob's icon pointing where it looks.", true);
        // Names given with a name tag, each kind of mob on its own.
        group("names");
        parent(null);
        hostileNames = bool(c, "hostileNames", "Names of hostile mobs (given with a name tag) under their icon.", true);
        neutralNames = bool(c, "neutralNames", "Names of neutral mobs (given with a name tag) under their icon.", true);
        ambientNames = bool(c, "ambientNames", "Names of ambient mobs (given with a name tag) under their icon.", true);
        friendlyNames = bool(
            c,
            "friendlyNames",
            "Names of friendly mobs (given with a name tag) under their icon.",
            true);
        petNames = bool(c, "petNames", "Names of pets (given with a name tag) under their icon.", true);
        // The item radar: items lying on the ground, off by default.
        group("items");
        parent(null);
        showItems = bool(c, "showItems", "Show items lying on the ground near you on the maps (an item radar).", false);
        parent(showItems);
        itemRange = integer(
            c,
            "itemRange",
            "Only show items at most this many blocks from you (the client only knows the items near it).",
            48,
            8,
            128,
            8);
        itemMinAge = integer(
            c,
            "itemMinAge",
            "Only show items that have been on the ground at least this many ticks (20 ticks = 1 second).",
            10,
            0,
            100,
            5);
        itemGroup = bool(
            c,
            "itemGroup",
            "Items of the same kind lying together are drawn as one icon with their count.",
            true);
        itemDespawnBlink = bool(c, "itemDespawnBlink", "Item icons blink when the item is about to vanish.", true);
        itemXpOrbs = bool(c, "itemXpOrbs", "Experience orbs too.", true);
        itemIconScale = integer(
            c,
            "itemIconScale",
            "Size of item icons, in percent of the usual size.",
            100,
            50,
            250,
            10);
        itemHideJunk = bool(
            c,
            "itemHideJunk",
            "Leave out the items of itemJunk (cobblestone, dirt and the like).",
            true);
        itemJunk = add(
            new StringOption(
                c,
                "itemJunk",
                "Items the item radar leaves out while itemHideJunk is on: registry names (modid:name), optionally "
                    + "with :meta, separated by commas.",
                DEFAULT_ITEM_JUNK));
        OPTIONS.get(OPTIONS.size() - 1).inSettings = false;
        tab(null);

        c = CATEGORY_WAYPOINTS;
        group("where");
        parent(null);
        waypointsInWorld = bool(c, "showInWorld", "Show waypoint markers in the world.", true);
        parent(waypointsInWorld);
        waypointMaxDistance = integer(
            c,
            "maxDistance",
            "Waypoints farther than this many blocks are not shown in the world. 0 = no limit.",
            0,
            0,
            10000,
            100);
        parent(waypointsInWorld);
        waypointFadeNear = bool(
            c,
            "fadeNear",
            "In-world waypoints (marker and beam) fade out smoothly as you come near them.",
            true);
        parent(waypointFadeNear);
        waypointFadeStart = integer(
            c,
            "fadeStart",
            "In-world waypoints start fading this many blocks away.",
            12,
            2,
            64,
            1);
        waypointFadeEnd = integer(
            c,
            "fadeEnd",
            "In-world waypoints are gone this many blocks away (closer than where they start fading).",
            3,
            0,
            32,
            1);
        parent(null);
        waypointsOnMinimap = bool(c, "showOnMinimap", "Show waypoints on the minimap.", true);
        parent(waypointsOnMinimap);
        minimapWaypointSize = integer(
            c,
            "minimapSize",
            "Size of waypoint markers on the minimap, in pixels.",
            8,
            4,
            12,
            2);
        group("size");
        parent(waypointsInWorld);
        waypointScale = decimal(c, "scale", "Size of in-world waypoints (1.0 = default).", 1.0, 0.25, 3.0, 0.05);
        waypointMinScale = decimal(
            c,
            "minScale",
            "In-world waypoints shrink with distance down to this fraction of their close-up size, then stop.",
            0.35,
            0.05,
            1.0,
            0.05);
        group("names");
        parent(null);
        waypointLabelMaxWidth = integer(
            c,
            "labelMaxWidth",
            "Maximum width of waypoint names on the maps and in the world, in pixels; longer names end with '...'.",
            100,
            30,
            300,
            10);
        waypointMapLabels = choice(
            c,
            "mapLabels",
            "Waypoint names on the world map (2D and 3D): always, or only for the waypoint under the mouse.",
            0,
            new String[] { "always", "hover" });
        parent(waypointsInWorld);
        waypointDistanceInline = bool(
            c,
            "distanceInline",
            "In the world, write the distance right of the waypoint's name instead of on a line under it.",
            false);
        waypointWorldLabels = choice(
            c,
            "worldLabels",
            "Waypoint names in the world: always, or only for the waypoint the crosshair is on (its icon alone "
                + "before).",
            0,
            new String[] { "always", "look" });
        // Only used when names show for the waypoint looked at.
        when(() -> waypointWorldLabels.get() == LABELS_HOVER);
        waypointLookZone = integer(
            c,
            "lookZone",
            "With names shown when looked at: how far off the waypoint's icon the crosshair may be, in degrees.",
            4,
            0,
            20,
            1);
        parent(null);
        group("death");
        parent(null);
        deathWaypoints = bool(c, "deathPoints", "Place a waypoint where you die.", true);
        parent(deathWaypoints);
        deathWaypointsKeep = integer(
            c,
            "deathPointsKeep",
            "How many death waypoints to keep; older ones are removed.",
            20,
            1,
            100,
            1);
        deathWaypointsGrave = bool(
            c,
            "deathPointsGrave",
            "With OpenBlocks: remove the death waypoint once your grave next to it is gone (emptied or broken).",
            true);
        parent(null);
        tab(TAB_MOD_LAYERS);
        group("tracked");
        parent(null);
        trackedStyle = choice(
            c,
            "trackedStyle",
            "How a tracked ore vein or Thaumcraft node shows in the world: 0 = its marker, 1 = its marker and a beam.",
            TRACKED_MARKER,
            new String[] { "marker", "beam" });
        parent(null);
        tab(null);
        group("team");
        parent(null);
        teamWaypointsShown = bool(
            c,
            "teamShown",
            "Show the waypoints teammates share as soon as they come. Off: they come hidden, to be shown one by one. "
                + "A waypoint group can be set to do otherwise, in the waypoint list.",
            true);

        c = CATEGORY_LOGS;
        group("logs");
        parent(null);
        log3d = bool(
            c,
            "log3d",
            "Write a detailed log of how chunks get onto the 3D map (.minecraft/wayfarmap/logs/3d-*.log), to find out "
                + "why some take long. Takes effect when a world is joined.",
            false);
        logView3d = bool(
            c,
            "logView3d",
            "Write a log of the open 3D map and of looking at it (.minecraft/wayfarmap/logs/view3d-*.log): each view "
                + "(zoom, turn, tilt, cut), what each second drew, holes, renderers of blocks that failed, blocks drawn "
                + "as a box, colors from afar that are a guess, OpenGL errors. To catch what the map draws wrong. "
                + "Takes effect at once.",
            false);
        log2d = bool(
            c,
            "log2d",
            "Write a detailed log of the flat map (.minecraft/wayfarmap/logs/2d-*.log): chunks scanned, regions read "
                + "from and saved to disk, textures and drawing. Takes effect when a world is joined.",
            false);

        c = CATEGORY_SERVER;
        group(null);
        parent(null);
        maxChunkloadRadius = integer(
            c,
            "maxChunkloadRadius",
            "Server only: maximum numeric chunkload or regionload radius in chunks.",
            512,
            1,
            2048,
            1);
        dailyBackfillChunks = integer(
            c,
            "dailyBackfillChunks",
            "Server only: maximum existing map chunks accepted per player per UTC day. Zero disables backfill.",
            200000,
            0,
            10000000,
            1000);
        shareMapWithEveryone = bool(
            c,
            "shareMapWithEveryone",
            "Server only, requires ServerUtilities. Share the map with everyone, whatever their team (or with "
                + "none). Only the map: waypoints shared with the team stay within the team. Takes effect after a "
                + "restart.",
            false);
        mergeTeamMapsIntoShared = bool(
            c,
            "mergeTeamMapsIntoShared",
            "Server only, with shareMapWithEveryone on: copy the maps teams gathered before into the shared map, so "
                + "nothing explored goes missing. Each team's map is copied once; the team maps themselves are kept.",
            true);

        c = CATEGORY_COMMANDS;
        group("chunkload");
        parent(null);
        chunkloadServerMs = integer(
            c,
            "chunkloadServerMs",
            "/wf chunkload: milliseconds of each server tick spent loading and generating chunks. More maps an area "
                + "faster; on a shared server less keeps the TPS up (in single player the server has time to spare).",
            20,
            5,
            200,
            5);
        chunkloadBatch = integer(
            c,
            "chunkloadBatch",
            "/wf chunkload: chunks per side of a batch. Bigger batches load fewer chunks twice (each batch loads a "
                + "ring of one chunk around it) and wait less for the client, but hold more chunks in memory. Used by "
                + "the next command started.",
            8,
            4,
            32,
            4);
        chunkloadClientMs = integer(
            c,
            "chunkloadClientMs",
            "/wf chunkload: milliseconds of each client tick spent mapping the chunks of a batch.",
            6,
            2,
            50,
            1);
        chunkload3d = bool(
            c,
            "chunkload3d",
            "Area loading view of the world map: the chunks picked go onto the 3D map too (their blocks are recorded "
                + "for it even with Record blocks off). Also the switch in the view's toolbar.",
            false);
        chunkloadHints = bool(
            c,
            "chunkloadHints",
            "Area loading view of the world map: the mouse keys are shown in the view's toolbar. Also the arrow in "
                + "the toolbar's lower right corner.",
            true);

        // Switched with the world map's own buttons and menus: kept in the file, left off the settings screen.
        hideFromSettings(
            CATEGORY_MAP,
            "followPlayer",
            "displayMode",
            "lightMode",
            "caveMode",
            "showPlants",
            "chunkGrid",
            "gridStyle",
            "isometric",
            "isoRotation",
            "record3d",
            "oreVeins",
            "undergroundFluids",
            "claims",
            "powerfails",
            "thaumcraftNodes",
            "wireless",
            "chargers",
            "drones",
            "guards",
            "pollution",
            "opisTimes",
            "opisLoaded",
            "flight");
        hideFromSettings(
            CATEGORY_ENTITIES,
            "showOtherPlayers",
            "showHostileMobs",
            "showPassiveMobs",
            "showAmbientMobs",
            "showOtherEntities",
            "showPets");
        chunkGrid.onMinimap(minimapOwnGrid, minimapChunkGrid);
        showOreVeins.onMinimap(minimapOwnLayers, minimapOreVeins);
        showUndergroundFluids.onMinimap(minimapOwnLayers, minimapUndergroundFluids);
        showClaims.onMinimap(minimapOwnLayers, minimapClaims);
        showPowerfails.onMinimap(minimapOwnLayers, minimapPowerfails);
        showThaumcraftNodes.onMinimap(minimapOwnLayers, minimapThaumcraftNodes);
        showDrones.onMinimap(minimapOwnLayers, minimapDrones);
        showGuards.onMinimap(minimapOwnLayers, minimapGuards);
        showPollution.onMinimap(minimapOwnLayers, minimapPollution);
        showOpisTimes.onMinimap(minimapOwnLayers, minimapOpisTimes);
        showOpisLoaded.onMinimap(minimapOwnLayers, minimapOpisLoaded);
        showFlight.onMinimap(minimapOwnLayers, minimapFlight);
        showChargers.onMinimap(minimapOwnLayers, minimapChargers);
        showWireless.onMinimap(minimapOwnLayers, minimapWireless);
        showOtherPlayers.onMinimap(minimapOwnMobs, minimapPlayers);
        showHostileMobs.onMinimap(minimapOwnMobs, minimapHostileMobs);
        showPassiveMobs.onMinimap(minimapOwnMobs, minimapPassiveMobs);
        showAmbientMobs.onMinimap(minimapOwnMobs, minimapAmbientMobs);
        showOtherEntities.onMinimap(minimapOwnMobs, minimapOtherEntities);
        showPets.onMinimap(minimapOwnMobs, minimapPets);
        showItems.onMinimap(minimapOwnMobs, minimapItems);

        hideFromSettings(CATEGORY_COMMANDS, "chunkload3d", "chunkloadHints");
        hideFromSettings(
            CATEGORY_SERVER,
            "maxChunkloadRadius",
            "dailyBackfillChunks",
            "shareMapWithEveryone",
            "mergeTeamMapsIntoShared");
    }

    /**
     * The settings files, in {@code config/Wayfarmap/}: {@code client.cfg} for the player's own settings, and
     * {@code server.cfg} for what the server uses (on a dedicated server only this one is made). Null when not used.
     */
    private static Configuration clientConfiguration, serverConfiguration;

    /** Options the server uses (by "category.key", or a whole category): kept in {@code server.cfg}. */
    private static final Set<String> SERVER_OPTIONS = new HashSet<>(
        Arrays.asList(CATEGORY_COMMANDS + ".chunkloadServerMs", CATEGORY_COMMANDS + ".chunkloadBatch"));

    private static boolean isServerOption(Option option) {
        return option.category.equals(CATEGORY_SERVER) || SERVER_OPTIONS.contains(option.category + "." + option.key);
    }

    /** The file the option is kept in, null if none is used on this side (the player's settings on a server). */
    private static Configuration configurationOf(Option option) {
        return isServerOption(option) ? serverConfiguration : clientConfiguration;
    }

    /**
     * Reads the settings from {@code config/Wayfarmap/client.cfg} and {@code server.cfg} next to the suggested
     * {@code config/wayfarmap.cfg}. The settings of that single file, from before, go into the new files the first
     * time, and the old file is renamed {@code wayfarmap.cfg.old}.
     */
    public static void synchronizeConfiguration(File suggestedFile) {
        File folder = new File(suggestedFile.getParentFile(), "Wayfarmap");
        File clientFile = new File(folder, "client.cfg"), serverFile = new File(folder, "server.cfg");
        boolean client = FMLCommonHandler.instance()
            .getSide()
            .isClient();
        boolean newClient = client && !clientFile.exists(), newServer = !serverFile.exists();
        Configuration legacy = suggestedFile.isFile() && (newClient || newServer) ? new Configuration(suggestedFile)
            : null;
        if (legacy != null) {
            migrate(legacy);
        }
        serverConfiguration = new Configuration(serverFile);
        clientConfiguration = client ? new Configuration(clientFile) : null;
        if (clientConfiguration != null) {
            migrate(clientConfiguration);
        }
        for (Option option : OPTIONS) {
            Configuration target = configurationOf(option);
            if (target == null) {
                continue;
            }
            boolean fresh = target == serverConfiguration ? newServer : newClient;
            if (fresh && legacy != null) {
                // Taken from the old single file, then written to the new one.
                option.load(legacy);
                option.save(target);
            } else {
                option.load(target);
            }
        }
        for (Configuration configuration : new Configuration[] { clientConfiguration, serverConfiguration }) {
            if (configuration != null && configuration.hasChanged()) {
                configuration.save();
            }
        }
        if (legacy != null) {
            File old = new File(suggestedFile.getPath() + ".old");
            if (old.exists()) {
                old.delete();
            }
            if (suggestedFile.renameTo(old)) {
                Log.LOGGER.info("Settings moved from {} to {}", suggestedFile, folder);
            }
        }
    }

    /** Settings of older versions, put as they are now. */
    private static void migrate(Configuration configuration) {
        // The minimap zoom was "zoom", an index into 4 levels; two farther ones came before them as "zoomLevel".
        if (configuration.hasKey(CATEGORY_MINIMAP, "zoom") && !configuration.hasKey(CATEGORY_MINIMAP, "zoomLevel")) {
            int old = configuration.get(CATEGORY_MINIMAP, "zoom", 1)
                .getInt(1);
            configuration.get(CATEGORY_MINIMAP, "zoomLevel", 3)
                .set(Math.max(0, Math.min(3, old)) + 2);
        }
        if (configuration.hasCategory(CATEGORY_MINIMAP)) {
            configuration.getCategory(CATEGORY_MINIMAP)
                .remove("zoom");
        }
        // The minimap was put in one of 4 corners ("corner"); now it goes anywhere ("positionX", "positionY").
        if (configuration.hasKey(CATEGORY_MINIMAP, "corner") && !configuration.hasKey(CATEGORY_MINIMAP, "positionX")) {
            int corner = configuration.get(CATEGORY_MINIMAP, "corner", 1)
                .getInt(1);
            configuration.get(CATEGORY_MINIMAP, "positionX", 1.0)
                .set(corner % 2 == 0 ? 0.0 : 1.0);
            configuration.get(CATEGORY_MINIMAP, "positionY", 0.0)
                .set(corner < 2 ? 0.0 : 1.0);
        }
        if (configuration.hasCategory(CATEGORY_MINIMAP)) {
            configuration.getCategory(CATEGORY_MINIMAP)
                .remove("corner");
        }
    }

    /**
     * Set while something holds settings of its own for a while (the 3D map test): runs the writing with the player's
     * own values in place. Without it, a save during a test run kept the test's (the player drawn as an arrow on the 3D
     * map for good, the view log on).
     */
    public static java.util.function.Consumer<Runnable> savingAs;

    private static volatile long saveAt;

    /** Coalesce zoom, key and slider changes. Calls from the settings UI are on the client thread. */
    public static void save() {
        saveAt = System.currentTimeMillis() + 1000;
    }

    public static void tickSave() {
        long due = saveAt;
        if (due != 0 && System.currentTimeMillis() >= due) flush();
    }

    public static synchronized void flush() {
        if (saveAt == 0) return;
        saveAt = 0;
        if (clientConfiguration == null && serverConfiguration == null) {
            return;
        }
        java.util.function.Consumer<Runnable> as = savingAs;
        if (as != null) {
            as.accept(Config::write);
            return;
        }
        write();
    }

    private static void setIfChanged(net.minecraftforge.common.config.Property property, Object value) {
        String text = String.valueOf(value);
        if (!text.equals(property.getString())) property.set(text);
    }

    private static void write() {
        for (Option option : OPTIONS) {
            Configuration target = configurationOf(option);
            if (target != null) {
                option.save(target);
            }
        }
        for (Configuration configuration : new Configuration[] { clientConfiguration, serverConfiguration }) {
            if (configuration != null && configuration.hasChanged()) {
                configuration.save();
            }
        }
    }

    /** The options shown on a tab of the settings screen (see {@link #CATEGORIES}). */
    public static List<Option> getOptions(String tab) {
        List<Option> result = new ArrayList<>();
        for (Option option : OPTIONS) {
            if (option.inSettings && option.tab.equals(tab)) {
                result.add(option);
            }
        }
        return result;
    }

    public static void setMinimapZoom(int zoom) {
        minimapZoom.set(Math.max(0, Math.min(MINIMAP_ZOOMS.length - 1, zoom)));
        save();
    }

    public static void setMinimapEnabled(boolean enabled) {
        minimapEnabled.set(enabled);
        save();
    }

    /** Auto -> off -> on -> auto. */
    public static void cycleCaveMode() {
        caveMode.set((caveMode.get() + 1) % 3);
        save();
    }

    /** Ore veins and underground fluids are exclusive: turning one on turns the other off. */
    public static void toggleOreVeins() {
        showOreVeins.toggle();
    }

    public static void toggleUndergroundFluids() {
        showUndergroundFluids.toggle();
    }

    public static void toggleThaumcraftNodes() {
        showThaumcraftNodes.toggle();
    }

    public static void toggleDrones() {
        showDrones.toggle();
    }

    public static void toggleGuards() {
        showGuards.toggle();
    }

    public static void togglePollution() {
        showPollution.toggle();
    }

    public static void toggleOpisTimes() {
        showOpisTimes.toggle();
    }

    public static void toggleOpisLoaded() {
        showOpisLoaded.toggle();
    }

    public static void toggleFlight() {
        showFlight.toggle();
    }

    public static void toggleChargers() {
        showChargers.toggle();
    }

    public static void toggleWireless() {
        showWireless.toggle();
    }

    public static void togglePowerfails() {
        showPowerfails.toggle();
    }

    public static void toggleClaims() {
        showClaims.toggle();
    }

    /** Whether every kind of mob and other players are shown (the "Mobs" button is not highlighted then). */
    public static boolean allMobsShown() {
        return showHostileMobs.get() && showPassiveMobs
            .get() && showAmbientMobs.get() && showOtherEntities.get() && showPets.get() && showOtherPlayers.get();
    }

    /** Whether nothing at all is shown: no kind of mob, no other players. */
    public static boolean noMobsShown() {
        return !showHostileMobs.get() && !showPassiveMobs.get()
            && !showAmbientMobs.get()
            && !showOtherEntities.get()
            && !showPets.get()
            && !showOtherPlayers.get()
            && !showItems.get();
    }

    public static void toggleItems() {
        showItems.toggle();
    }

    public static void toggleNeutralMobs() {
        showPassiveMobs.toggle();
    }

    public static void toggleAmbientMobs() {
        showAmbientMobs.toggle();
    }

    public static void toggleFriendlyMobs() {
        showOtherEntities.toggle();
    }

    public static void togglePets() {
        showPets.toggle();
    }

    public static void toggleHostileMobs() {
        showHostileMobs.toggle();
    }

    public static void toggleOtherPlayers() {
        showOtherPlayers.toggle();
    }

    public static void toggleIsometric() {
        isometric.toggle();
    }

    /** Turns the 3D view by a quarter: +1 or -1. */
    public static void rotateIso(int quarters) {
        isoRotation.set(Math.floorMod(isoRotation.get() + quarters, 4));
        save();
    }

    /** The 3D switch of the area loading view. */
    public static void setChunkload3d(boolean on) {
        chunkload3d.set(on);
        save();
    }

    /** The hints' toggle of the area loading view. */
    public static void setChunkloadHints(boolean on) {
        chunkloadHints.set(on);
        save();
    }

    public static void setShowPlants(boolean show) {
        showPlants.set(show);
        save();
    }

    // What a map shows: the minimap's own settings where it has them, else the world map's.

    public static int displayMode(boolean minimap) {
        if (!minimap || !minimapOwnView.get()) {
            return mapDisplayMode.get();
        }
        return minimapView.get() == MINIMAP_VIEW_BIOMES ? DISPLAY_BIOMES
            : minimapView.get() == MINIMAP_VIEW_TOPO ? DISPLAY_TOPO : DISPLAY_BLOCKS;
    }

    public static boolean showPlants(boolean minimap) {
        return minimap && minimapOwnView.get() ? minimapView.get() != MINIMAP_VIEW_BARE : showPlants.get();
    }

    public static int lightMode(boolean minimap) {
        if (displayMode(minimap) == DISPLAY_BIOMES) {
            // The biome map shows the biomes' own colors: no night over them, nor dark caves or Nether.
            return LIGHT_DAY;
        }
        return minimap && minimapOwnView.get() ? minimapLightMode.get() : mapLightMode.get();
    }

    public static boolean chunkGrid(boolean minimap) {
        return chunkGrid.forMap(minimap);
    }

    public static boolean oreVeins(boolean minimap) {
        return showOreVeins.forMap(minimap);
    }

    public static boolean undergroundFluids(boolean minimap) {
        return showUndergroundFluids.forMap(minimap);
    }

    public static boolean claims(boolean minimap) {
        return showClaims.forMap(minimap);
    }

    public static boolean powerfails(boolean minimap) {
        return showPowerfails.forMap(minimap);
    }

    public static boolean thaumcraftNodes(boolean minimap) {
        return showThaumcraftNodes.forMap(minimap);
    }

    public static boolean drones(boolean minimap) {
        return showDrones.forMap(minimap);
    }

    public static boolean guards(boolean minimap) {
        return showGuards.forMap(minimap);
    }

    public static boolean pollution(boolean minimap) {
        return showPollution.forMap(minimap);
    }

    public static boolean opisTimes(boolean minimap) {
        return showOpisTimes.forMap(minimap);
    }

    public static boolean opisLoaded(boolean minimap) {
        return showOpisLoaded.forMap(minimap);
    }

    public static boolean flight(boolean minimap) {
        return showFlight.forMap(minimap);
    }

    public static boolean chargers(boolean minimap) {
        return showChargers.forMap(minimap);
    }

    public static boolean wireless(boolean minimap) {
        return showWireless.forMap(minimap);
    }

    public static boolean otherPlayers(boolean minimap) {
        return showOtherPlayers.forMap(minimap);
    }

    public static boolean hostileMobs(boolean minimap) {
        return showHostileMobs.forMap(minimap);
    }

    public static boolean passiveMobs(boolean minimap) {
        return showPassiveMobs.forMap(minimap);
    }

    public static boolean ambientMobs(boolean minimap) {
        return showAmbientMobs.forMap(minimap);
    }

    public static boolean otherEntities(boolean minimap) {
        return showOtherEntities.forMap(minimap);
    }

    public static boolean pets(boolean minimap) {
        return showPets.forMap(minimap);
    }

    /** Whether the item radar is on for this map. */
    public static boolean items(boolean minimap) {
        return showItems.forMap(minimap);
    }

    // The minimap's keys: a group that was following the world map starts its own settings from what is shown now.

    public static void ownMinimapView() {
        if (!minimapOwnView.get()) {
            minimapView.set(
                mapDisplayMode.get() == DISPLAY_BIOMES ? MINIMAP_VIEW_BIOMES
                    : mapDisplayMode.get() == DISPLAY_TOPO ? MINIMAP_VIEW_TOPO
                        : showPlants.get() ? MINIMAP_VIEW_FLAT : MINIMAP_VIEW_BARE);
            minimapLightMode.set(mapLightMode.get());
            minimapOwnView.set(true);
        }
    }

    /** The grid button and key: turns the chunk borders on and off. */
    public static void toggleChunkGrid() {
        chunkGrid.toggle();
    }

    /** The block recording switch on the 3D map: keeps the blocks of explored chunks for it, or stops. */
    public static void toggleRecord3d() {
        record3d.toggle();
    }

    /** The grid button on the world map: off, chunks and regions, regions only, chunks only, off again. */
    public static void cycleGrid() {
        if (!chunkGrid.get()) {
            chunkGrid.set(true);
            gridStyle.set(GRID_DEFAULT);
        } else if (gridStyle.get() == GRID_DEFAULT) {
            gridStyle.set(GRID_REGIONS);
        } else if (gridStyle.get() == GRID_REGIONS) {
            gridStyle.set(GRID_CHUNKS);
        } else {
            chunkGrid.set(false);
        }
        save();
    }

    /** Whether the world map shows this button ({@link #MAP_BUTTONS}); unknown names are shown. */
    public static boolean isMapButtonShown(String name) {
        for (int i = 0; i < MAP_BUTTONS.length; i++) {
            if (MAP_BUTTONS[i].equals(name)) {
                return mapButtonShown[i].get();
            }
        }
        return true;
    }

    public static void toggleFollowPlayer() {
        mapFollowPlayer.toggle();
    }

    /** Biome view on or off; turning it on turns the topography off (one replaces the other). */
    public static void toggleBiomeView() {
        mapDisplayMode.set(mapDisplayMode.get() == DISPLAY_BIOMES ? DISPLAY_BLOCKS : DISPLAY_BIOMES);
        save();
    }

    /** The map's mode: flat or 3D, in block colors, biome colors or topography (only flat). */
    public static void setMapMode(boolean iso, int display) {
        isometric.set(iso);
        mapDisplayMode.set(display);
        save();
    }

    /** Topography on or off; turning it on turns the biome view off. */
    public static void toggleTopoView() {
        mapDisplayMode.set(mapDisplayMode.get() == DISPLAY_TOPO ? DISPLAY_BLOCKS : DISPLAY_TOPO);
        save();
    }

    public static void setMapLightMode(int mode) {
        mapLightMode.set(mode);
        save();
    }

    // ---------------------------------------------------------------- option types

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

        private void onMinimap(BoolOption own, BoolOption minimapValue) {
            this.own = own;
            this.minimapValue = minimapValue;
            if (own.members == null) own.members = new ArrayList<>();
            own.members.add(this);
        }

        private boolean forMap(boolean minimap) {
            return minimap && own.get() ? minimapValue.get() : get();
        }

        private void exclude(BoolOption other) {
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

    /** Whether it is the choice of the mod's language, drawn with the languages' flags. */
    public static boolean isLanguage(Option option) {
        return option instanceof ChoiceOption && CATEGORY_MAP.equals(option.category) && "language".equals(option.key);
    }

    /** Whether the option is the theme of the mod's screens, whose values are the themes found. */
    public static boolean isTheme(Option option) {
        return option instanceof ChoiceOption && CATEGORY_MAP.equals(option.category) && "theme".equals(option.key);
    }

    /** The themes that can be chosen, by name: the built-in ones, then those added. Client. */
    public static void setThemeChoices(String[] ids) {
        for (Option option : OPTIONS) {
            if (isTheme(option)) {
                ChoiceOption choice = (ChoiceOption) option;
                choice.values = ids;
                choice.max = ids.length - 1;
            }
        }
    }

    /** Tab the options declared next are shown on; null for their category's own. */
    private static void tab(String tab) {
        currentTab = tab;
    }

    private static void group(String group) {
        currentGroup = group;
        currentParent = null;
        currentCondition = null;
    }

    /** When the options declared next mean anything, until the next section; null for always. */
    private static void when(BooleanSupplier condition) {
        currentCondition = condition;
    }

    /**
     * Leaves these options of the category off the settings screen. Options under one of them go under its own switch
     * instead, so they don't wait for one that can't be turned on there.
     */
    private static void hideFromSettings(String category, String... keys) {
        for (String key : keys) {
            for (Option option : OPTIONS) {
                if (option.category.equals(category) && option.key.equals(key)) {
                    option.inSettings = false;
                }
            }
        }
        for (Option option : OPTIONS) {
            while (option.parent != null && !option.parent.inSettings) {
                option.parent = option.parent.parent;
            }
        }
    }

    private static void parent(BoolOption parent) {
        currentParent = parent;
    }

    private static <T extends Option> T add(T option) {
        option.group = currentGroup;
        if (currentTab != null) {
            option.tab = currentTab;
        }
        option.parent = currentParent;
        option.condition = currentCondition;
        OPTIONS.add(option);
        return option;
    }

    private static BoolOption bool(String category, String key, String comment, boolean def) {
        return add(new BoolOption(category, key, comment, def, Config::save));
    }

    private static IntOption integer(String category, String key, String comment, int def, int min, int max, int step) {
        return add(new IntOption(category, key, comment, def, min, max, step));
    }

    private static DoubleOption decimal(String category, String key, String comment, double def, double min, double max,
        double step) {
        return add(new DoubleOption(category, key, comment, def, min, max, step));
    }

    private static ChoiceOption choice(String category, String key, String comment, int def, String[] values) {
        return add(new ChoiceOption(category, key, comment, def, values));
    }

    private static ColorOption color(String category, String key, String comment, int def) {
        return add(new ColorOption(category, key, comment, def));
    }
}
