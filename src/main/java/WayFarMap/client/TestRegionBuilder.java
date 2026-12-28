package WayFarMap.client;

import java.lang.reflect.Method;
import java.util.Arrays;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.WorldServer;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

import WayFarMap.client.TestRegion.Cell;
import WayFarMap.client.TestRegion.Column;

/** Server thread only. The player stays on the original test platform until all region chunks have been written. */
final class TestRegionBuilder {

    private static final int WIDTH = TestRegion.SIZE / 16;
    private static final int FIRST = TestRegion.ORIGIN >> 4;
    private static final Method SHORT_BIOMES = shortBiomeSetter();
    private volatile int completed;

    int completed() {
        return completed;
    }

    /** At most eight chunks and about 12 ms per tick, with one chunk guaranteed even on a slow server. */
    boolean step(WorldServer world) {
        if (world.provider.dimensionId != 0 || !"wfall".equals(
            world.getWorldInfo()
                .getWorldName())) {
            throw new IllegalStateException("The map test terrain belongs only in the wfall test world");
        }
        long start = System.nanoTime();
        for (int n = 0; n < 8 && completed < WIDTH * WIDTH; n++) {
            int cx = FIRST + completed % WIDTH, cz = FIRST + completed / WIDTH;
            Chunk chunk = world.theChunkProviderServer.loadChunk(cx, cz);
            try {
                build(world, chunk);
            } finally {
                // A dirty chunk on the provider's unload queue gets saved normally. Do not retain 1024 chunks in RAM.
                world.theChunkProviderServer.unloadChunksIfNotNearSpawn(cx, cz);
            }
            completed++;
            if (System.nanoTime() - start >= 12_000_000L) break;
        }
        return completed == WIDTH * WIDTH;
    }

    private static void build(WorldServer world, Chunk chunk) {
        // Clear any additions made by mod generators in this otherwise empty superflat world.
        for (Object value : chunk.chunkTileEntityMap.values()
            .toArray()) {
            TileEntity tile = (TileEntity) value;
            world.removeTileEntity(tile.xCoord, tile.yCoord, tile.zCoord);
        }
        ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
        Arrays.fill(sections, null);
        Column[] columns = new Column[256];
        short[] biomes = new short[256];
        for (int i = 0; i < columns.length; i++) {
            int x = i & 15, z = i >> 4;
            Column column = new Column((chunk.xPosition << 4) + x, (chunk.zPosition << 4) + z);
            columns[i] = column;
            biomes[i] = (short) biome(column.biome).biomeID;
            for (int y = 0; y <= column.surface + 1; y++) {
                Cell cell = column.cell(y);
                if (cell == Cell.AIR) continue;
                int section = y >> 4;
                if (sections[section] == null) sections[section] = new ExtendedBlockStorage(y & ~15, true);
                ExtendedBlockStorage storage = sections[section];
                // Direct writes avoid block callbacks and scheduled fluid ticks while adjoining chunks are absent.
                storage.func_150818_a(x, y & 15, z, block(cell));
                if (cell == Cell.TORCH || cell == Cell.TALL_GRASS) {
                    storage.setExtBlockMetadata(x, y & 15, z, cell == Cell.TORCH ? 5 : 1);
                }
            }
        }
        installBiomes(chunk, biomes);
        chunk.isTerrainPopulated = true;
        chunk.generateSkylightMap();
        for (int i = 0; i < columns.length; i++) {
            Column c = columns[i];
            if (c.blockLight(c.surface + 1) == 0) continue;
            for (int y = TestRegion.feet(true, 0) - 1; y <= c.surface + 14; y++) {
                int level = c.blockLight(y);
                if (level > 0) chunk.setLightValue(EnumSkyBlock.Block, i & 15, y, i >> 4, level);
            }
        }
        chunk.isModified = true;
    }

    private static Block block(Cell cell) {
        switch (cell) {
            case BEDROCK:
                return Blocks.bedrock;
            case STONE:
                return Blocks.stone;
            case ORE:
                return Blocks.iron_ore;
            case DIRT:
                return Blocks.dirt;
            case GRASS:
                return Blocks.grass;
            case FLOWER:
                return Blocks.yellow_flower;
            case TALL_GRASS:
                return Blocks.tallgrass;
            case MUSHROOM:
                return Blocks.red_mushroom;
            case TORCH:
                return Blocks.torch;
            case LAVA:
                return Blocks.lava;
            default:
                throw new IllegalArgumentException(cell.name());
        }
    }

    private static BiomeGenBase biome(TestRegion.Biome biome) {
        switch (biome) {
            case FOREST:
                return BiomeGenBase.forest;
            case TAIGA:
                return BiomeGenBase.taiga;
            case HILLS:
                return BiomeGenBase.extremeHills;
            default:
                return BiomeGenBase.plains;
        }
    }

    /** EndlessIDs replaces the biome array with shorts and deliberately rejects the vanilla byte setter. */
    private static Method shortBiomeSetter() {
        try {
            return Chunk.class.getMethod("setBiomeShortArray", short[].class);
        } catch (NoSuchMethodException vanilla) {
            return null;
        }
    }

    private static void installBiomes(Chunk chunk, short[] ids) {
        if (SHORT_BIOMES != null) {
            try {
                SHORT_BIOMES.invoke(chunk, ids);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not write extended biome IDs in the map test", e);
            }
        } else {
            byte[] vanilla = new byte[ids.length];
            for (int i = 0; i < ids.length; i++) vanilla[i] = (byte) ids[i];
            chunk.setBiomeArray(vanilla);
        }
    }
}
