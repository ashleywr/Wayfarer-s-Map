package WayFarMap.client.gui;

import WayFarMap.client.map.iso.IsoProjection;

/** Screen-independent camera math. A null projection means a flat map. */
final class MapCamera {

    /** How fast the zoom animation approaches the target zoom (higher is faster). */
    private static final double ZOOM_SPEED = 18.0;

    double centerX;
    double centerZ;
    double scale;

    /** World point that stays under {@link #anchorScreenX}/{@link #anchorScreenY} while the zoom animates. */
    private double anchorWorldX, anchorWorldZ, anchorScreenX, anchorScreenY;
    boolean zooming;

    /** Longest glide of the view to a point, and how far (in screens) it starts from at most. */
    private static final int FLIGHT_MAX_MS = 650;
    private static final double FLIGHT_MAX_SCREENS = 1.5;
    /** Glide of the view to a point: from where it was to where it goes; flightStart is 0 when not gliding. */
    private double flightFromX, flightFromZ, flightToX, flightToZ;
    long flightStart;
    private int flightMillis;

    MapCamera(double scale) {
        this.scale = scale;
    }

    /** World move {dx, dz} that shows as the screen move (ox, oy); in 3D on the plane at sea level. */
    double[] offset(double ox, double oy, IsoProjection p) {
        if (p != null) {
            return p.ground(ox / scale, oy / scale / p.sinE);
        }
        return new double[] { ox / scale, oy / scale };
    }

    /** Screen position {x, y} of a world point. */
    double[] toScreen(double x, double y, double z, int width, int height, IsoProjection p) {
        if (p != null) {
            return new double[] { width / 2.0 + (p.u(x, z) - p.u(centerX, centerZ)) * scale,
                height / 2.0 + (p.v(x, y, z) - p.v(centerX, IsoProjection.REFERENCE_Y, centerZ)) * scale };
        }
        return new double[] { width / 2.0 + (x - centerX) * scale, height / 2.0 + (z - centerZ) * scale };
    }

    /** Puts a world point in the middle of the screen (in 3D the point itself, not the ground below it). */
    void centerOn(double x, double y, double z, IsoProjection p) {
        flightStart = 0;
        if (p != null) {
            double toward = p.toward(x, z) + (IsoProjection.REFERENCE_Y - y) * p.cosE / p.sinE;
            double[] center = p.ground(p.u(x, z), toward);
            centerX = center[0];
            centerZ = center[1];
        } else {
            centerX = x;
            centerZ = z;
        }
    }

    /**
     * Glides the view to a world point, like {@link #centerOn} but over a moment: quicker for short ways, eased at
     * both ends. From far away it starts a screen and a half off, so the way there isn't a blur of maps to load.
     */
    void flyTo(double x, double y, double z, IsoProjection p, int width, int height, boolean smooth, long now) {
        double fromX = centerX, fromZ = centerZ;
        centerOn(x, y, z, p);
        double toX = centerX, toZ = centerZ;
        double pixels = Math.hypot(toX - fromX, toZ - fromZ) * scale;
        if (!smooth || pixels < 1) {
            return;
        }
        double far = FLIGHT_MAX_SCREENS * Math.max(width, height);
        if (pixels > far) {
            double part = far / pixels;
            fromX = toX + (fromX - toX) * part;
            fromZ = toZ + (fromZ - toZ) * part;
            pixels = far;
        }
        flightFromX = fromX;
        flightFromZ = fromZ;
        flightToX = toX;
        flightToZ = toZ;
        flightMillis = (int) Math.min(FLIGHT_MAX_MS, 200 + Math.sqrt(pixels) * 14);
        flightStart = now;
        centerX = fromX;
        centerZ = fromZ;
    }

    void glide(long now) {
        if (flightStart != 0) {
            float t = Math.min(1f, (now - flightStart) / (float) flightMillis);
            // Eased in and out: sets off softly and comes to rest softly.
            double eased = t < 0.5f ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
            centerX = flightFromX + (flightToX - flightFromX) * eased;
            centerZ = flightFromZ + (flightToZ - flightFromZ) * eased;
            if (t >= 1f) {
                flightStart = 0;
            }
        }
    }

    void pan(double dx, double dy, IsoProjection p) {
        double[] move = offset(dx, dy, p);
        centerX -= move[0];
        centerZ -= move[1];
        if (zooming) {
            anchorWorldX -= move[0];
            anchorWorldZ -= move[1];
        }
    }

    void anchor(double screenX, double screenY, int width, int height, IsoProjection p) {
        anchorScreenX = screenX;
        anchorScreenY = screenY;
        double[] offset = offset(anchorScreenX - width / 2.0, anchorScreenY - height / 2.0, p);
        anchorWorldX = centerX + offset[0];
        anchorWorldZ = centerZ + offset[1];
        zooming = true;
        // Zooming takes the view over from a glide.
        flightStart = 0;
    }

    void zoom(double target, double seconds, int width, int height, IsoProjection p) {
        if (zooming) {
            // Interpolate in log space so every zoom step feels equally fast.
            double t = 1.0 - Math.exp(-ZOOM_SPEED * seconds);
            double logScale = Math.log(scale) + (Math.log(target) - Math.log(scale)) * t;
            scale = Math.exp(logScale);
            if (Math.abs(scale - target) < target * 0.002) {
                scale = target;
                zooming = false;
            }
            double[] offset = offset(anchorScreenX - width / 2.0, anchorScreenY - height / 2.0, p);
            centerX = anchorWorldX - offset[0];
            centerZ = anchorWorldZ - offset[1];
        }
    }
}
