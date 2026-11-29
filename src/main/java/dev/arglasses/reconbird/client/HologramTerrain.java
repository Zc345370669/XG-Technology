package dev.arglasses.reconbird.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import dev.arglasses.reconbird.client.HologramProjection.Point;
import dev.arglasses.reconbird.client.HologramProjection.Projected;
import dev.arglasses.reconbird.client.HologramSettings.Option;

/** Cached 3D vertices and triangle topology from already-loaded world columns. */
final class HologramTerrain {
    private record Sample(int y, boolean water) {}
    private record Face(int a, int b, int c) {}
    private record Edge(int a, int b, boolean rim) {}
    private record OrderedFace(Face face, double depth) {}

    private final Vec3 origin;
    private Sample[] samples = new Sample[0];
    private Point[] points = new Point[0];
    private List<Face> faces = List.of();
    private List<Edge> edges = List.of();
    private List<OrderedFace> order = List.of();
    private int spacing;
    private double baseY, floor, altitude;
    private HologramProjection previousCamera;
    private Projected[] projected;

    HologramTerrain(Vec3 origin) { this.origin = origin; baseY = origin.y; }
    int spacing() { return spacing; }
    double baseY() { return baseY; }

    void refresh(ClientLevel level, int step) {
        int side = 96 / step + 1;
        Sample[] next = new Sample[side * side];
        for (int z = 0; z < side; z++) {
            for (int x = 0; x < side; x++) {
                int wx = (int) Math.floor(origin.x + x * step - 48), wz = (int) Math.floor(origin.z + z * step - 48);
                var chunk = level.getChunkSource().getChunk(wx >> 4, wz >> 4, ChunkStatus.FULL, false);
                if (chunk == null) continue;
                int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, wx & 15, wz & 15) + 1;
                boolean water = chunk.getFluidState(new BlockPos(wx, y - 1, wz)).is(FluidTags.WATER);
                int index = z * side + x;
                Sample existing = spacing == step ? samples[index] : null;
                next[index] = existing != null && existing.y == y && existing.water == water
                        ? existing : new Sample(y, water);
            }
        }
        if (spacing == step && Arrays.equals(samples, next)) return;
        samples = next;
        spacing = step;
        rebuild(side);
    }

    private void rebuild(int side) {
        int[] heights = Arrays.stream(samples).filter(java.util.Objects::nonNull).mapToInt(Sample::y).sorted().toArray();
        baseY = heights.length == 0 ? origin.y : heights[heights.length / 2];
        floor = heights.length == 0 ? -12 : Math.min(-12, heights[0] - baseY - 5);
        altitude = Math.abs(origin.y - baseY) + 100;
        points = new Point[samples.length];
        var triangles = new ArrayList<Face>();
        var lines = new ArrayList<Edge>();
        for (int z = 0; z < side; z++) {
            for (int x = 0; x < side; x++) {
                int i = z * side + x;
                if (samples[i] == null) continue;
                double y = samples[i].y - baseY;
                points[i] = new Point(x * spacing - 48, y, z * spacing - 48);
                altitude = Math.max(altitude, Math.abs(y));
                if (x + 1 < side && samples[i + 1] != null)
                    lines.add(new Edge(i, i + 1, z == 0 || z == side - 1));
                if (z + 1 < side && samples[i + side] != null)
                    lines.add(new Edge(i, i + side, x == 0 || x == side - 1));
                if (x + 1 < side && z + 1 < side && samples[i + 1] != null && samples[i + side] != null) {
                    triangles.add(new Face(i, i + 1, i + side));
                    if (samples[i + side + 1] != null)
                        triangles.add(new Face(i + 1, i + side + 1, i + side));
                }
            }
        }
        faces = triangles;
        edges = lines;
        previousCamera = null;
    }

    HologramProjection camera(double x, double y, int size, double zoom, double yaw, double pitch, double exaggeration) {
        double distance = Math.max(185, 90 + altitude * exaggeration * Math.sin(pitch));
        return new HologramProjection(x, y, distance * size * zoom / 143, distance, yaw, pitch, exaggeration);
    }

    Point pick(HologramProjection.Ray ray) {
        double distance = Double.POSITIVE_INFINITY;
        for (Face face : faces) {
            distance = Math.min(distance, ray.triangle(points[face.a], points[face.b], points[face.c]));
        }
        return Double.isFinite(distance) ? ray.at(distance) : null;
    }

    double surface(double x, double z) {
        if (spacing == 0 || Math.abs(x) > 48 || Math.abs(z) > 48) return Double.NaN;
        double u = (x + 48) / spacing, v = (z + 48) / spacing;
        int side = 96 / spacing + 1;
        int col = Math.min((int) u, side - 2), row = Math.min((int) v, side - 2);
        double fx = u - col, fz = v - row;
        int i = row * side + col;
        Sample a = samples[i], b = samples[i + 1], c = samples[i + side], d = samples[i + side + 1];
        if (a == null || b == null || c == null) return Double.NaN;
        if (fx + fz <= 1) return a.y * (1 - fx - fz) + b.y * fx + c.y * fz;
        return d == null ? Double.NaN : b.y * (1 - fz) + c.y * (1 - fx) + d.y * (fx + fz - 1);
    }

    void draw(Canvas canvas, HologramProjection camera, HologramSettings settings, double scanZ) {
        if (!camera.equals(previousCamera)) {
            projected = new Projected[points.length];
            for (int i = 0; i < points.length; i++) if (points[i] != null) projected[i] = camera.project(points[i]);
            var sorted = new ArrayList<OrderedFace>();
            for (Face face : faces) sorted.add(new OrderedFace(face,
                    (projected[face.a].depth() + projected[face.b].depth() + projected[face.c].depth()) / 3));
            sorted.sort(Comparator.comparingDouble(OrderedFace::depth).reversed());
            order = sorted;
            previousCamera = camera;
        }
        double light = settings.get(Option.BRIGHTNESS), grid = settings.get(Option.GRID);
        double scan = settings.get(Option.SCAN), glow = settings.get(Option.GLOW);
        var a = camera.project(new Point(-50, floor, -50));
        var b = camera.project(new Point(50, floor, -50));
        var c = camera.project(new Point(50, floor, 50));
        var d = camera.project(new Point(-50, floor, 50));
        int base = color(0x106684, .25, light), rim = color(0x63DFFA, .42 + glow * .23, light);
        canvas.triangle(a, b, c, base, base, base);
        canvas.triangle(a, c, d, base, base, base);
        canvas.line(a, b, 1, rim); canvas.line(b, c, 1, rim); canvas.line(c, d, 1, rim); canvas.line(d, a, 1, rim);
        for (OrderedFace face : order) {
            Face f = face.face;
            canvas.triangle(projected[f.a], projected[f.b], projected[f.c],
                    faceColor(f.a, settings, scanZ), faceColor(f.b, settings, scanZ), faceColor(f.c, settings, scanZ));
        }
        for (Edge edge : edges) {
            Point p = points[edge.a], q = points[edge.b];
            double pulse = scanStrength((p.z() + q.z()) / 2, scanZ) * scan;
            boolean high = edge.rim || Math.abs(p.y() - q.y()) > spacing;
            double gain = light * (.54 + .4 * grid + .61 * pulse + (high ? .18 : 0));
            if ((high || pulse > .12) && glow != 0)
                canvas.line(projected[edge.a], projected[edge.b], 2.8, color(0x56BBEF, .32 * glow, gain));
            canvas.line(projected[edge.a], projected[edge.b], .9 + pulse * .5,
                    color(0x76ECFF, grid * (.4 + pulse * .62 + (high ? .24 : 0)), gain));
        }
    }

    private double scanStrength(double z, double scan) {
        return Math.max(0, 1 - Math.abs(z - scan) / (spacing * 1.6));
    }
    private int faceColor(int index, HologramSettings settings, double scanZ) {
        Point p = points[index];
        double height = Math.max(0, Math.min(1, .42 + p.y() / 74));
        double pulse = scanStrength(p.z(), scanZ) * settings.get(Option.SCAN);
        return color(samples[index].water ? 0x2485C6 : 0x35C5DC,
                settings.get(Option.OPACITY) * (.72 + height * .23),
                settings.get(Option.BRIGHTNESS) * (.38 + height * .6 + pulse * .31));
    }
    static int color(int rgb, double alpha, double gain) {
        return channel(alpha * 255) << 24 | channel((rgb >> 16 & 255) * gain) << 16
                | channel((rgb >> 8 & 255) * gain) << 8 | channel((rgb & 255) * gain);
    }
    private static int channel(double value) { return (int) Math.max(0, Math.min(255, Math.round(value))); }

    /** Submit filled triangle faces and screen-width lines in one standard GUI batch. */
    static final class Canvas {
        private final VertexConsumer buffer;
        private final Matrix4f matrix;
        Canvas(GuiGraphics gui) {
            matrix = gui.pose().last().pose();
            buffer = gui.bufferSource().getBuffer(RenderType.gui());
        }
        void triangle(Projected a, Projected b, Projected c, int ca, int cb, int cc) {
            if (Math.min(a.depth(), Math.min(b.depth(), c.depth())) < 1) return;
            vertex(a.x(), a.y(), ca);
            if ((b.x() - a.x()) * (c.y() - a.y()) - (b.y() - a.y()) * (c.x() - a.x()) > 0) {
                vertex(c.x(), c.y(), cc); vertex(b.x(), b.y(), cb); vertex(b.x(), b.y(), cb);
            } else {
                vertex(b.x(), b.y(), cb); vertex(c.x(), c.y(), cc); vertex(c.x(), c.y(), cc);
            }
        }
        void line(Projected a, Projected b, double width, int color) {
            if (Math.min(a.depth(), b.depth()) < 1) return;
            double dx = b.x() - a.x(), dy = b.y() - a.y(), length = Math.hypot(dx, dy);
            if (length < .01) return;
            double nx = -dy * width / (2 * length), ny = dx * width / (2 * length);
            vertex(a.x() - nx, a.y() - ny, color); vertex(a.x() + nx, a.y() + ny, color);
            vertex(b.x() + nx, b.y() + ny, color); vertex(b.x() - nx, b.y() - ny, color);
        }
        private void vertex(double x, double y, int color) {
            buffer.addVertex(matrix, (float) x, (float) y, 0).setColor(color);
        }
    }
}
