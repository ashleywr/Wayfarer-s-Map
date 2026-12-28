package WayFarMap.mixins.early;

import java.util.Set;

import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.chunk.storage.AnvilChunkLoader;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AnvilChunkLoader.class)
public interface AnvilAccess {

    @Accessor("syncLockObject")
    Object wayfarerLock();

    @Accessor("pendingAnvilChunksCoordinates")
    Set<ChunkCoordIntPair> wayfarerPending();
}
