package WayFarMap.mixins.early;

import net.minecraft.world.chunk.storage.IChunkLoader;
import net.minecraft.world.gen.ChunkProviderServer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ChunkProviderServer.class)
public interface ProviderAccess {

    @Accessor("currentChunkLoader")
    IChunkLoader wayfarerLoader();
}
