package WayFarMap;

import java.io.File;
import java.util.ServiceLoader;

import cpw.mods.fml.common.event.FMLServerStartingEvent;

/** Optional development tools. Release builds have no provider or test commands. */
public interface Development {

    Development TOOLS = load();

    static Development load() {
        for (Development provider : ServiceLoader.load(Development.class, Development.class.getClassLoader())) {
            return provider;
        }
        return new Development() {};
    }

    default void client() {}

    default void server(FMLServerStartingEvent event) {}

    default boolean tracing() {
        return false;
    }

    default void step(String what, int x, int z) {}

    default void step(String what, int x, int z, String detail) {}

    default void stepArea(String what, int x, int z, int size) {}

    default boolean benchmarking() {
        return false;
    }

    default Benchmark benchmark(Camera camera, File directory) {
        return null;
    }

    interface Benchmark {

        void beforeFrame();

        void afterMap();

        boolean done();
    }

    /** What the bench moves. */
    interface Camera {

        double yaw();

        double standardYaw();

        void set(double yaw, double pitch, double scale, double centerX, double centerZ, int cut);

        double scale();

        double centerX();

        double centerZ();

        double groundY();

        /** R as pressed. */
        void pressR();

        boolean gliding();
    }
}
