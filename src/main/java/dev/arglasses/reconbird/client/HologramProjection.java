package dev.arglasses.reconbird.client;

/** Perspective camera and inverse picking in map-local block coordinates. */
record HologramProjection(double cx, double cy, double focal, double distance,
                          double yaw, double pitch, double heightScale, Basis basis) {
    record Basis(double sinYaw, double cosYaw, double sinPitch, double cosPitch) {}

    HologramProjection(double cx, double cy, double focal, double distance, double yaw, double pitch, double heightScale) {
        this(cx, cy, focal, distance, yaw, pitch, heightScale,
                new Basis(Math.sin(yaw), Math.cos(yaw), Math.sin(pitch), Math.cos(pitch)));
    }
    record Point(double x, double y, double z) {
        Point sub(Point p) { return new Point(x - p.x, y - p.y, z - p.z); }
        Point add(Point p) { return new Point(x + p.x, y + p.y, z + p.z); }
        Point scale(double n) { return new Point(x * n, y * n, z * n); }
        double dot(Point p) { return x * p.x + y * p.y + z * p.z; }
        Point cross(Point p) { return new Point(y * p.z - z * p.y, z * p.x - x * p.z, x * p.y - y * p.x); }
    }
    record Projected(double x, double y, double depth) {}
    record Ray(Point eye, Point direction) {
        Point at(double t) { return eye.add(direction.scale(t)); }
        Point atHeight(double height) {
            if (Math.abs(direction.y) < 1e-9) return null;
            double t = (height - eye.y) / direction.y;
            return t > 0 ? at(t) : null;
        }
        double triangle(Point a, Point b, Point c) {
            Point ab = b.sub(a), ac = c.sub(a), p = direction.cross(ac);
            double det = ab.dot(p);
            if (Math.abs(det) < 1e-9) return Double.POSITIVE_INFINITY;
            Point offset = eye.sub(a), q = offset.cross(ab);
            double u = offset.dot(p) / det, v = direction.dot(q) / det, t = ac.dot(q) / det;
            return u >= -1e-9 && v >= -1e-9 && u + v <= 1 + 1e-9 && t > 0 ? t : Double.POSITIVE_INFINITY;
        }
    }
    Projected project(Point p) { return project(p.x, p.y, p.z); }

    // 同一画面的数千个顶点共享四项三角系数。
    Projected project(double x, double y, double z) {
        double horizontal = basis.sinYaw * x + basis.cosYaw * z;
        double right = basis.cosYaw * x - basis.sinYaw * z;
        double vertical = y * heightScale;
        double depth = distance - horizontal * basis.cosPitch - vertical * basis.sinPitch;
        if (depth < 1) return new Projected(Double.NaN, Double.NaN, depth);
        double down = horizontal * basis.sinPitch - vertical * basis.cosPitch;
        return new Projected(cx + focal * right / depth, cy + focal * down / depth, depth);
    }
    Ray ray(double x, double y) {
        return new Ray(inverse(0, 0, distance), inverse((x - cx) / focal, (y - cy) / focal, -1));
    }
    private Point inverse(double x, double down, double toward) {
        double horizontal = down * basis.sinPitch + toward * basis.cosPitch;
        double vertical = -down * basis.cosPitch + toward * basis.sinPitch;
        return new Point(x * basis.cosYaw + horizontal * basis.sinYaw,
                vertical / heightScale, -x * basis.sinYaw + horizontal * basis.cosYaw);
    }
}
