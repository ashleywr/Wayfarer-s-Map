package WayFarMap.client.gui;

import WayFarMap.client.map.iso.IsoProjection;

public final class CameraChecks {

    private CameraChecks() {}

    public static void run() {
        for (IsoProjection projection : new IsoProjection[] { null, IsoProjection.of(0),
            IsoProjection.free(137, 51) }) {
            MapCamera camera = new MapCamera(0.125);
            camera.centerOn(-1000.25, IsoProjection.REFERENCE_Y, 231.5, projection);
            double[] move = camera.offset(-190.5, 64.5, projection);
            double x = camera.centerX + move[0], z = camera.centerZ + move[1];
            camera.anchor(130, 305, 641, 481, projection);
            for (int i = 0; i < 80; i++) {
                camera.zoom(4, 0.016, 641, 481, projection);
                double[] point = camera.toScreen(x, IsoProjection.REFERENCE_Y, z, 641, 481, projection);
                close(point[0], 130);
                close(point[1], 305);
            }
            close(camera.scale, 4);
            camera.flyTo(-5.3, 73, -9.1, projection, 641, 481, true, 1000);
            camera.glide(1700);
            double[] center = camera.toScreen(-5.3, 73, -9.1, 641, 481, projection);
            close(center[0], 320.5);
            close(center[1], 240.5);
        }
    }

    private static void close(double actual, double expected) {
        if (Math.abs(actual - expected) > 0.00001) throw new AssertionError(actual + " != " + expected);
    }
}
