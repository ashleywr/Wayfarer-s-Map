package WayFarMap.client.map.iso;

import java.util.Arrays;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.util.IIcon;

/** Detailed inspection of a recorded block, called only on request. */
final class FreeViewDebug {

    private FreeViewDebug() {}

    /**
     * The quads of the recorded model at (x, y, z), one a line: the pass, the sprite, the four corners in 1/256 of a
     * block from the block's corner (x y z) and the side it lies on (-1: inside the block). For seeing what another mod
     * put into a model (MyCTMLib's quarters of a casing, an overlay over them) without its jar.
     */
    private static void logQuads(ChunkBlocks blocks, int x, int y, int z) {
        if (y < blocks.yMin || y > blocks.yMax) {
            return;
        }
        int model = blocks.model(ChunkBlocks.index(x & 15, y, z & 15, blocks.yMin));
        if (model < 0) {
            return;
        }
        int[] data = blocks.modelData;
        int from = blocks.quadsFrom(model), to = blocks.quadsTo(model);
        StringBuilder r = new StringBuilder("  model quads ").append((to - from) / BlockModels.QUAD);
        int shown = 0;
        for (int q = from; q + BlockModels.QUAD <= to && shown < 200; q += BlockModels.QUAD, shown++) {
            int head = data[q], index = head & 0xFFFFFF;
            r.append("\n    #")
                .append(shown)
                .append(" pass ")
                .append(head >>> 24)
                .append(' ')
                .append(index < blocks.modelSprites.length ? blocks.modelSprites[index] : "?" + index)
                .append(" side ")
                .append(BlockModels.sideOf(data, q))
                .append(':');
            for (int c = 0; c < 4; c++) {
                int b = q + 1 + c * 4;
                r.append(' ')
                    .append((short) (data[b] >> 16))
                    .append(',')
                    .append((short) data[b])
                    .append(',')
                    .append((short) (data[b + 1] >> 16));
            }
        }
        ViewLog.log("PICK", r.toString());
    }

    static void inspect(int dimensionId, int x, int y, int z, int dimension, BlockStore store, FreeAccess access,
        FreePipeline pipeline, FreeView.Near near, java.util.Set<Block> broken) {
        if (dimensionId != dimension || access == null || store == null) {
            ViewLog.log("PICK", x + " " + y + " " + z + ": not the dimension shown");
            return;
        }
        StringBuilder r = new StringBuilder();
        int cx = x >> 4, cz = z >> 4;
        long time = store.time(cx, cz);
        r.append(x)
            .append(' ')
            .append(y)
            .append(' ')
            .append(z)
            .append(" chunk ")
            .append(cx)
            .append(',')
            .append(cz)
            .append(": recorded ")
            .append(time <= 0 ? "never (" + time + ")" : (System.currentTimeMillis() - time) / 1000 + " s ago");
        access.forget();
        ChunkBlocks blocks = access.chunk(cx, cz);
        net.minecraft.world.World world = Minecraft.getMinecraft().theWorld;
        // The client's chunk provider says every chunk exists (an empty one where it has none).
        boolean loaded = world != null && world.provider.dimensionId == dimensionId
            && !(world.getChunkFromChunkCoords(cx, cz) instanceof net.minecraft.world.chunk.EmptyChunk)
            && world.getChunkFromChunkCoords(cx, cz).isChunkLoaded;
        r.append(loaded ? ", loaded in the game" : ", not loaded in the game");
        r.append(
            near == null ? "; not drawn block by block now"
                : "; drawn block by block from the copy of "
                    + (near.time == time ? "now" : "another time (" + near.time + ")")
                    + (near.pending != null ? ", a newer drawing being made" : ""));
        if (blocks == null) {
            r.append("; no recorded blocks");
            ViewLog.log("PICK", r.toString());
            return;
        }
        r.append("; yMin ")
            .append(blocks.yMin)
            .append(" yMax ")
            .append(blocks.yMax)
            .append(", models ")
            .append(blocks.modelCells.length)
            .append(blocks.modelsPending ? " (more to make)" : "");
        ViewLog.log("PICK", r.toString());
        for (int dy = 1; dy >= -1; dy--) {
            describe(blocks, world, loaded, x, y + dy, z, dy == 0 ? "  here" : dy > 0 ? "  above" : "  below", broken);
        }
        logQuads(blocks, x, y, z);
        if (loaded) {
            // The recorded blocks of the chunk the world doesn't have there (or has others).
            net.minecraft.world.chunk.Chunk chunk = world.getChunkFromChunkCoords(cx, cz);
            int differ = 0;
            StringBuilder list = new StringBuilder();
            for (int by = Math.max(0, blocks.yMin); by <= Math.min(255, blocks.yMax); by++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        int cell = blocks.cell(lx, by, lz);
                        int id = ChunkBlocks.blockId(cell);
                        Block real = chunk.getBlock(lx, by, lz);
                        int realId = Block.getIdFromBlock(real);
                        int meta = blocks.wholeMeta(ChunkBlocks.index(lx, by, lz, blocks.yMin));
                        if (id == realId && meta == (chunk.getBlockMetadata(lx, by, lz) & 0xFFFF)
                            || (id == 0 && real.getMaterial() == net.minecraft.block.material.Material.air)) {
                            continue;
                        }
                        differ++;
                        if (differ <= 40) {
                            list.append("\n    ")
                                .append((cx << 4) + lx)
                                .append(' ')
                                .append(by)
                                .append(' ')
                                .append((cz << 4) + lz)
                                .append(" map ")
                                .append(id == 0 ? "air" : ViewLog.block(Block.getBlockById(id), meta))
                                .append(", game ")
                                .append(ViewLog.block(real, chunk.getBlockMetadata(lx, by, lz)));
                        }
                    }
                }
            }
            ViewLog
                .log("PICK", "  the chunk: " + differ + " blocks recorded otherwise than the game has them now" + list);
        }
        // The column as drawn from afar (and in the cut's lid): its runs of blocks, from the top down.
        FreeColumns columns = pipeline == null ? null : pipeline.columns.get(FreePipeline.key(cx, cz));
        if (columns == null) {
            ViewLog.log("PICK", "  from afar: the chunk's columns not made");
        } else {
            int column = (z & 15) * 16 + (x & 15);
            StringBuilder runs = new StringBuilder("  from afar (columns of the copy ")
                .append(columns.time == time ? "now" : "of another time " + columns.time)
                .append("):");
            for (int at = columns.start[column]; at < columns.start[column + 1]; at++) {
                int run = columns.runs[at];
                int runKey = FreeColumns.Palette.key(FreeColumns.index(run));
                runs.append(' ')
                    .append(FreeColumns.top(run))
                    .append("..")
                    .append(FreeColumns.bottom(run))
                    .append(' ')
                    .append(ViewLog.block(runKey))
                    .append(runKey >>> 20 != 0 ? " (model)" : "")
                    .append(
                        String.format(
                            " #%06x/#%06x",
                            FreeColumns.Palette.top(FreeColumns.index(run)) & 0xFFFFFF,
                            FreeColumns.Palette.side(FreeColumns.index(run)) & 0xFFFFFF))
                    .append(';');
            }
            ViewLog.log("PICK", runs.toString());
        }
        // Models around that reach out of their block: they draw into the blocks next to them.
        StringBuilder reach = new StringBuilder();
        for (int dz = -3; dz <= 3; dz++) {
            for (int dx = -3; dx <= 3; dx++) {
                ChunkBlocks b = access.chunk((x + dx) >> 4, (z + dz) >> 4);
                if (b == null || b.modelCells.length == 0) {
                    continue;
                }
                for (int dy = -3; dy <= 3; dy++) {
                    int by = y + dy;
                    if (by < b.yMin || by > b.yMax) {
                        continue;
                    }
                    int index = ChunkBlocks.index((x + dx) & 15, by, (z + dz) & 15, b.yMin);
                    int model = b.model(index);
                    if (model < 0) {
                        continue;
                    }
                    float[] box = modelBox(b, model);
                    if (box[0] < -0.5f || box[1] < -0.5f
                        || box[2] < -0.5f
                        || box[3] > 1.5f
                        || box[4] > 1.5f
                        || box[5] > 1.5f) {
                        reach.append("\n    ")
                            .append(x + dx)
                            .append(' ')
                            .append(by)
                            .append(' ')
                            .append(z + dz)
                            .append(' ')
                            .append(ViewLog.block(FreeBlocks.key(b.cells[index])))
                            .append(" model from ")
                            .append(
                                String.format(
                                    "%.2f %.2f %.2f to %.2f %.2f %.2f",
                                    box[0],
                                    box[1],
                                    box[2],
                                    box[3],
                                    box[4],
                                    box[5]));
                    }
                }
            }
        }
        if (reach.length() > 0) {
            ViewLog.log("PICK", "  models around reaching out of their block:" + reach);
        }
    }

    private static void describe(ChunkBlocks blocks, net.minecraft.world.World world, boolean loaded, int x, int y, int z,
        String what, java.util.Set<Block> broken) {
        StringBuilder r = new StringBuilder(what).append(' ')
            .append(y)
            .append(": ");
        if (y < blocks.yMin || y > blocks.yMax) {
            r.append(y < blocks.yMin ? "below the copy (drawn as its filler)" : "above the copy (air)");
        } else {
            int index = ChunkBlocks.index(x & 15, y, z & 15, blocks.yMin);
            int cell = blocks.cells[index];
            int id = ChunkBlocks.blockId(cell);
            if (id == 0) {
                r.append("map air");
            } else {
                int key = FreeBlocks.key(cell);
                int draw = FreeBlocks.draw(key);
                r.append("map ")
                    .append(ViewLog.block(key))
                    .append(" drawn ")
                    .append(
                        draw == FreeBlocks.DRAW_CUBE ? "as a cube"
                            : draw == FreeBlocks.DRAW_SPECIAL ? "its own way"
                                : draw == FreeBlocks.DRAW_LIQUID ? "as liquid"
                                    : draw == FreeBlocks.DRAW_SNOW ? "as snow" : "not (" + draw + ")");
                if (ChunkBlocks.deep(blocks.cells, index)) {
                    r.append(", deep inside (left out)");
                } else if (ChunkBlocks.closedIn(blocks.cells, index)) {
                    r.append(", closed in");
                }
                Block block = Block.getBlockById(id);
                if (block != null) {
                    r.append(", opaque ")
                        .append(block.isOpaqueCube())
                        .append(", render type ")
                        .append(block.getRenderType())
                        .append(", pass ")
                        .append(block.getRenderBlockPass());
                    if (broken.contains(block)) {
                        r.append(", its renderer failed: a box");
                    }
                }
                if (draw == FreeBlocks.DRAW_SPECIAL) {
                    int model = blocks.model(index);
                    if (model >= 0) {
                        float[] box = modelBox(blocks, model);
                        int[] passes = new int[4];
                        IIcon[] icons = BlockModels.icons(blocks);
                        int[] data = blocks.modelData;
                        for (int q = blocks.quadsFrom(model); q + BlockModels.QUAD
                            <= blocks.quadsTo(model); q += BlockModels.QUAD) {
                            int pass = data[q] >>> 24 == 1 ? 1 : 0;
                            int sprite = data[q] & 0xFFFFFF;
                            IIcon icon = icons == null || sprite >= icons.length ? null : icons[sprite];
                            boolean solid = icon != null && FreeMesher.solid(data, q, icon);
                            passes[pass * 2 + (solid ? 0 : 1)]++;
                        }
                        r.append(", model: pass 0 ")
                            .append(passes[0])
                            .append(" solid + ")
                            .append(passes[1])
                            .append(" see-through quads, pass 1 ")
                            .append(passes[2])
                            .append(" solid + ")
                            .append(passes[3])
                            .append(" see-through")
                            .append(icons == null ? " (icons not ready)" : "")
                            .append(", from ")
                            .append(
                                String.format(
                                    "%.2f %.2f %.2f to %.2f %.2f %.2f",
                                    box[0],
                                    box[1],
                                    box[2],
                                    box[3],
                                    box[4],
                                    box[5]));
                    } else {
                        r.append(blocks.modelsPending ? ", no model yet (a cube)" : ", no model (the game's renderer)");
                    }
                }
            }
            r.append(", light ")
                .append(ChunkBlocks.blockLight(cell))
                .append('/')
                .append(ChunkBlocks.skyLight(cell));
        }
        if (loaded && y >= 0 && y <= 255) {
            Block real = world.getBlock(x, y, z);
            r.append("; game ")
                .append(ViewLog.block(real, world.getBlockMetadata(x, y, z)));
            net.minecraft.tileentity.TileEntity te = world.getTileEntity(x, y, z);
            if (te != null) {
                r.append(" (")
                    .append(
                        te.getClass()
                            .getName())
                    .append(')');
            }
        }
        ViewLog.log("PICK", r.toString());
    }

    /** A model's box, relative to its block: {minX, minY, minZ, maxX, maxY, maxZ}. */
    private static float[] modelBox(ChunkBlocks blocks, int model) {
        float[] box = { Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE,
            -Float.MAX_VALUE };
        int[] data = blocks.modelData;
        for (int q = blocks.quadsFrom(model); q + BlockModels.QUAD <= blocks.quadsTo(model); q += BlockModels.QUAD) {
            for (int c = 0; c < 4; c++) {
                int b = q + 1 + c * 4;
                float px = BlockModels.unpos(data[b] >> 16), py = BlockModels.unpos(data[b]),
                    pz = BlockModels.unpos(data[b + 1] >> 16);
                box[0] = Math.min(box[0], px);
                box[1] = Math.min(box[1], py);
                box[2] = Math.min(box[2], pz);
                box[3] = Math.max(box[3], px);
                box[4] = Math.max(box[4], py);
                box[5] = Math.max(box[5], pz);
            }
        }
        if (box[0] == Float.MAX_VALUE) {
            Arrays.fill(box, 0);
        }
        return box;
    }
}
