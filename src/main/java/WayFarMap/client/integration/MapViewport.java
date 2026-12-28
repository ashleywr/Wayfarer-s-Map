package WayFarMap.client.integration;

import java.util.Set;

/** Coordinates and input of one flat map pass, shared by every overlay. */
public final class MapViewport {

    public final int dimension, width, height, mouseX, mouseY;
    public final double centerX, centerZ, scale;
    public final boolean minimap, local;
    final Set<Long> claims;
    final int action;

    public MapViewport(int dimension, double centerX, double centerZ, double scale, int width, int height,
        boolean minimap, int mouseX, int mouseY, boolean local, Set<Long> claims, int action) {
        this.dimension = dimension;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.scale = scale;
        this.width = width;
        this.height = height;
        this.minimap = minimap;
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        this.local = local;
        this.claims = claims;
        this.action = action;
    }
}
