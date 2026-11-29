package dev.arglasses.reconbird.client;

import dev.arglasses.reconbird.client.HologramProjection.Point;

public final class HologramProjectionTest {
    public static void main(String[] args) {
        int poses = 0;
        Point[] markers = {new Point(0, 0, 0), new Point(44, -18, -29), new Point(-25, 36, 35)};
        for (double yaw : new double[]{0, .4, -1.25, Math.PI}) {
            for (double pitch : new double[]{.36, .64, 1.15, Math.PI / 2}) {
                for (double zoom : new double[]{.65, 1, 2.5}) {
                    var camera = new HologramProjection(171, 82, 280 * zoom, 240, yaw, pitch, 1.55);
                    var panned = new HologramProjection(202, 69, 280 * zoom, 240, yaw, pitch, 1.55);
                    for (Point point : markers) {
                        var screen = camera.project(point);
                        equal(point, camera.ray(screen.x(), screen.y()).atHeight(point.y()));
                        equal(point, panned.ray(screen.x() + 31, screen.y() - 13).atHeight(point.y()));
                    }
                    poses++;
                }
            }
        }
        var camera = new HologramProjection(120, 130, 350, 215, .55, .72, 1.74);
        Point a = new Point(-12, -4, -8), b = new Point(8, 11, -8), c = new Point(-12, 24, 10);
        Point ridge = a.scale(.2).add(b.scale(.4)).add(c.scale(.4));
        var screen = camera.project(ridge);
        var ray = camera.ray(screen.x(), screen.y());
        double nearest = ray.triangle(a, b, c);
        equal(ridge, ray.at(nearest));
        Point behind = ray.direction().scale(45);
        if (!(nearest < ray.triangle(a.add(behind), b.add(behind), c.add(behind))))
            throw new AssertionError("Overlapping rear triangle took precedence");
        Point offset = new Point(500, 0, 0);
        if (Double.isFinite(ray.triangle(a.add(offset), b.add(offset), c.add(offset))))
            throw new AssertionError("Ray intersected an unrelated triangle");
        var flat = camera.project(new Point(ridge.x(), 0, ridge.z()));
        if (Math.abs(flat.y() - screen.y()) < 5) throw new AssertionError("Slope flattened");
        System.out.printf("HologramProjectionTest: PASS (%d camera poses, slopes, nearest hit and misses)%n", poses);
    }

    private static void equal(Point expected, Point actual) {
        if (actual == null || !(Math.abs(expected.x() - actual.x()) < 1e-8)
                || !(Math.abs(expected.y() - actual.y()) < 1e-8)
                || !(Math.abs(expected.z() - actual.z()) < 1e-8))
            throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
