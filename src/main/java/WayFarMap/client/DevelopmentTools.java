package WayFarMap.client;

import java.io.File;

import net.minecraftforge.client.ClientCommandHandler;

import WayFarMap.Development;
import WayFarMap.client.gui.IsoBench;
import WayFarMap.share.DevStress;
import cpw.mods.fml.common.event.FMLServerStartingEvent;

/** Loaded only on the developer classpath. */
public final class DevelopmentTools implements Development {

    @Override
    public void client() {
        AllBlocksTest.register();
        if (DevStress.ENABLED) {
            ClientCommandHandler.instance.registerCommand(new MobIconDump());
            ClientCommandHandler.instance.registerCommand(new MobTextureDump());
            ClientCommandHandler.instance.registerCommand(new MobTextureDump(true));
        }
    }

    @Override
    public void server(FMLServerStartingEvent event) {
        if (DevStress.ENABLED) event.registerServerCommand(new DevStress.Command());
    }

    @Override
    public boolean tracing() {
        return DevStress.ENABLED;
    }

    @Override
    public void step(String what, int x, int z) {
        DevStress.step(what, x, z);
    }

    @Override
    public void step(String what, int x, int z, String detail) {
        DevStress.step(what, x, z, detail);
    }

    @Override
    public void stepArea(String what, int x, int z, int size) {
        DevStress.stepArea(what, x, z, size);
    }

    @Override
    public boolean benchmarking() {
        return IsoBench.ENABLED;
    }

    @Override
    public Benchmark benchmark(Camera camera, File directory) {
        return new IsoBench(camera, directory);
    }
}
