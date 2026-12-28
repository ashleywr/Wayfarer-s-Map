package WayFarMap;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Logging without a dependency on the Forge entry point or either proxy. */
public final class Log {

    public static final Logger LOGGER = LogManager.getLogger("wayfarmap");

    private Log() {}
}
