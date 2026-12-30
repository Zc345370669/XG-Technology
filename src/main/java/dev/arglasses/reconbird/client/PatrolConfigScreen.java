package dev.arglasses.reconbird.client;

import dev.arglasses.reconbird.network.PatrolRoutePayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.Util;
import net.minecraft.util.Mth;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.client.HologramProjection.Point;
import dev.arglasses.reconbird.client.HologramProjection.Projected;
import dev.arglasses.reconbird.client.HologramSettings.Option;
import dev.arglasses.reconbird.client.HologramTerrain.Canvas;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import java.util.ArrayList;
import java.util.List;

/** Holographic route editor: draggable points, radius/height and start/cancel. */
public final class PatrolConfigScreen extends Screen {
    private final int birdId;
    private final java.util.UUID birdUuid;
    private final Vec3 origin;
    private final net.minecraft.client.multiplayer.ClientLevel editorWorld;
    private final net.minecraft.client.player.LocalPlayer editorPlayer;
    private final List<Vec3> offsets = new ArrayList<>();
    private int radius = 14, heightOffset = 12, selected = -1;
    private int mapLeft, mapTop, mapSize;
    private float openProgress;
    private static final int MAX_ROUTE_SAMPLES = 96;
    private static final double BIRD_CLEARANCE_RADIUS = 0.65;
    private static final double BIRD_CLEARANCE_HEIGHT = 1.2;
    private int hazardCount, routeWarningSegments, routeUnknownSegments;
    private int panelLeft, panelRight, panelTop, panelBottom;
    private double yaw, zoom = 1, panX, panY, grabX, grabY;
    private double pitch = .64, targetPitch = .64;
    private boolean repeat = true;
    private boolean draggingWaypoint, rotatingMap, panningMap, settingsOpen;
    private final HologramTerrain terrain;
    private final HologramSettings settings = new HologramSettings();
    private final List<Vec3> originalRoute;
    private final List<RouteCheck> cachedChecks = new ArrayList<>();
    private final List<Boolean> cachedHazards = new ArrayList<>();
    private int routeAge = 20, terrainAge;

    private void invalidatePreview() {
        routeAge = 20;
        cachedChecks.clear();
        cachedHazards.clear();
    }

    @Override public void tick() {
        super.tick();
        if (!validEditor()) { onClose(); return; }
        pitch += (targetPitch - pitch) * .26;
        if (Math.abs(targetPitch - pitch) < .0005) pitch = targetPitch;
        int step = zoom < .78 ? 8 : (int) settings.get(Option.DENSITY);
        if (++terrainAge >= 30 || terrain.spacing() != step) {
            terrain.refresh(editorWorld, step);
            terrainAge = 0;
        }
        if (++routeAge < 20 || settingsOpen) return;
        routeAge = 0;
        cachedChecks.clear();
        cachedHazards.clear();
        for (int i = 0; i < offsets.size(); i++) {
            cachedChecks.add(checkSegment(offsets.get(i), offsets.get((i + 1) % offsets.size())));
            cachedHazards.add(isWaypointHazard(offsets.get(i)));
        }
    }

    public PatrolConfigScreen(int birdId, java.util.UUID birdUuid, Vec3 origin) {
        super(Component.translatable("camera.arglasses.route"));
        this.birdId = birdId;
        this.birdUuid = birdUuid;
        var mc = Minecraft.getInstance();
        this.editorWorld = mc.level;
        this.editorPlayer = mc.player;
        ReconBirdEntity bird = editorBird();
        originalRoute = bird == null ? List.of() : bird.trackedPatrolRoute();
        this.origin = originalRoute.isEmpty() ? origin : routeCenter(originalRoute, origin.y);
        terrain = new HologramTerrain(this.origin);
        if (originalRoute.isEmpty()) resetRoute();
        else for (Vec3 point : originalRoute) offsets.add(point.subtract(this.origin).add(0, -heightOffset, 0));
    }

    private static Vec3 routeCenter(List<Vec3> route, double y) {
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (Vec3 point : route) {
            minX = Math.min(minX, point.x); maxX = Math.max(maxX, point.x);
            minZ = Math.min(minZ, point.z); maxZ = Math.max(maxZ, point.z);
        }
        return new Vec3((minX + maxX) * .5, y, (minZ + maxZ) * .5);
    }
    private void resetRoute() {
        selected = -1;
        draggingWaypoint = false;
        offsets.clear();
        offsets.add(new Vec3(radius, 0, 0));
        offsets.add(new Vec3(0, 0, radius));
        offsets.add(new Vec3(-radius, 0, 0));
        offsets.add(new Vec3(0, 0, -radius));
        invalidatePreview();
    }
    @Override protected void init() {
        if (settingsOpen) { initSettings(); return; }
        int dataHeight = 173;
        mapSize = Math.max(68, Math.min(238, Math.min(height - 74, width - 188)));
        int panelWidth = Math.min(width - 8, mapSize + 176);
        panelLeft = (width - panelWidth) / 2;
        panelRight = panelLeft + panelWidth;
        mapLeft = panelLeft + 10;
        mapTop = Math.max(38, (height - Math.max(mapSize, dataHeight) - 30) / 2);
        panelTop = mapTop - 34;
        int bottom = Math.min(height - 25, mapTop + Math.max(mapSize, dataHeight) + 7);
        panelBottom = bottom + 24;
        int buttonWidth = (panelWidth - 30) / 4;
        int firstButton = panelLeft + 9;
        int stride = buttonWidth + 4;
        addRenderableWidget(Button.builder(Component.literal("+ Point"), b -> {
            addPoint(Vec3.ZERO);
        }).bounds(firstButton, bottom, buttonWidth, 19).build());
        addRenderableWidget(Button.builder(Component.literal("- Point"), b -> {
            if (selected >= 0 && offsets.size() > 1) { offsets.remove(selected); selected = -1; invalidatePreview(); }
        }).bounds(firstButton + stride, bottom, buttonWidth, 19).build());
        addRenderableWidget(Button.builder(Component.literal("START"), b -> confirm())
                .bounds(firstButton + 2 * stride, bottom, buttonWidth, 19).build());
        addRenderableWidget(Button.builder(Component.literal("CANCEL"), b -> onClose())
                .bounds(firstButton + 3 * stride, bottom, buttonWidth, 19).build());
        addRenderableWidget(Button.builder(Component.literal("3D / TOP"), b -> {
            targetPitch = targetPitch > 1.4 ? .64 : Math.PI / 2;
        }).bounds(mapLeft, mapTop - 18, 65, 16).build());
        addRenderableWidget(Button.builder(Component.literal("RESET VIEW"), b -> {
            yaw = panX = panY = 0; zoom = 1; targetPitch = .64;
        }).bounds(mapLeft + 69, mapTop - 18, 80, 16).build());
        int controls = infoX();
        if (minecraft.getConnection() != null && net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(
                minecraft.getConnection(), PatrolRoutePayload.ONCE.id())) {
            addRenderableWidget(net.minecraft.client.gui.components.CycleButton.<Boolean>builder(value ->
                    Component.translatable(value ? "camera.arglasses.route.repeat" : "camera.arglasses.route.once"))
                    .withValues(true, false).withInitialValue(repeat).displayOnlyValue()
                    .create(controls, mapTop + 128, 100, 17, Component.empty(), (button, value) -> {
                        repeat = value;
                        invalidatePreview();
                    }));
        }
        addRenderableWidget(Button.builder(Component.literal("R -"), b -> {radius = Math.max(6, radius - 2); resetRoute();})
                .bounds(controls, mapTop + 39, 48, 17).build());
        addRenderableWidget(Button.builder(Component.literal("R +"), b -> {radius = Math.min(48, radius + 2); resetRoute();})
                .bounds(controls + 52, mapTop + 39, 48, 17).build());
        addRenderableWidget(Button.builder(Component.literal("H -"), b -> { heightOffset = Math.max(4, heightOffset - 2); invalidatePreview(); })
                .bounds(controls, mapTop + 73, 48, 17).build());
        addRenderableWidget(Button.builder(Component.literal("H +"), b -> { heightOffset = Math.min(48, heightOffset + 2); invalidatePreview(); })
                .bounds(controls + 52, mapTop + 73, 48, 17).build());
        addRenderableWidget(Button.builder(Component.literal("Point -"), b -> adjustPointHeight(-2))
                .bounds(controls, mapTop + 107, 48, 17).build());
        addRenderableWidget(Button.builder(Component.literal("Point +"), b -> adjustPointHeight(2))
                .bounds(controls + 52, mapTop + 107, 48, 17).build());
        addRenderableWidget(Button.builder(Component.literal("Map settings"), b -> showSettings(true))
                .bounds(panelRight - 103, panelTop + 3, 94, 15).build());
        if (editorWorld != null && validEditor()) terrain.refresh(editorWorld, (int) settings.get(Option.DENSITY));
        invalidatePreview();
    }
    private int infoX() { return mapLeft + mapSize + 12; }

    private void adjustPointHeight(int delta) {
        if (selected >= 0 && selected < offsets.size()) {
            Vec3 v = offsets.get(selected);
            offsets.set(selected, new Vec3(v.x, Math.max(-8, Math.min(36, v.y + delta)), v.z));
            invalidatePreview();
        }
    }
    private void initSettings() {
        int slider = Math.min(148, (width - 36) / 2), gap = 8;
        int left = (width - 2 * slider - gap) / 2, top = Math.max(30, (height - 160) / 2);
        Option[] options = Option.values();
        for (int i = 0; i < options.length; i++)
            addRenderableWidget(settings.slider(options[i], left + (i % 2) * (slider + gap), top + i / 2 * 24, slider));
        addRenderableWidget(Button.builder(Component.literal("Reset defaults"), b -> {
            settings.reset(); clearWidgets(); initSettings();
        }).bounds(left, top + 128, slider, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> showSettings(false))
                .bounds(left + slider + gap, top + 128, slider, 20).build());
    }
    private void showSettings(boolean open) {
        if (!open) {
            settings.save();
            zoom = Mth.clamp(zoom, settings.get(Option.MIN_ZOOM), settings.get(Option.MAX_ZOOM));
        }
        settingsOpen = open;
        clearWidgets();
        init();
    }
    @Override public void onClose() {
        if (settingsOpen && validEditor()) showSettings(false);
        else super.onClose();
    }
    @Override public void removed() {
        if (settingsOpen) settings.save();
        super.removed();
    }
    private void addPoint(Vec3 point) {
        if (offsets.size() >= 16) return;
        offsets.add(point);
        selected = offsets.size() - 1;
        invalidatePreview();
    }
    private HologramProjection camera() {
        return terrain.camera(mapLeft + mapSize / 2.0 + panX, mapTop + mapSize / 2.0 + panY, mapSize, zoom,
                Math.toRadians(yaw), pitch, settings.get(Option.HEIGHT));
    }
    private Vec3 worldWaypoint(Vec3 point) { return origin.add(point.x, heightOffset + point.y, point.z); }
    private Point mapPoint(Vec3 world) { return new Point(world.x - origin.x, world.y - terrain.baseY(), world.z - origin.z); }
    private ReconBirdEntity editorBird() {
        return editorWorld != null && editorWorld.getEntity(birdId) instanceof ReconBirdEntity bird
                && birdUuid.equals(bird.getUUID()) ? bird : null;
    }
    private boolean insideMap(double x, double y) {
        return x >= mapLeft && x <= mapLeft + mapSize && y >= mapTop && y <= mapTop + mapSize;
    }
    private boolean validEditor() {
        var mc = Minecraft.getInstance();
        if (editorWorld == null || mc.level != editorWorld || mc.player != editorPlayer || mc.player == null
                || !mc.player.isAlive() || mc.player.isSpectator() || mc.getConnection() == null) return false;
        ReconBirdEntity bird = editorBird();
        return bird != null && mc.player.getUUID().equals(bird.getOwnerId())
                && bird.isAlive() && !bird.isRemoved() && mc.player.distanceToSqr(bird) <= 128 * 128;
    }

    private void confirm() {
        if (!validEditor()) {
            onClose();
            return;
        }
        List<Vec3> route = new ArrayList<>();
        for (Vec3 v : offsets) route.add(worldWaypoint(v));
        PacketDistributor.sendToServer(new PatrolRoutePayload(ClientBirdRequests.next(birdId, birdUuid), List.copyOf(route), repeat));
        onClose();
    }
    @Override public void renderBackground(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        // The dimmed world and panel are drawn by render; avoid blurring the panel in Screen.render.
    }

    @Override public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        if (settingsOpen) {
            gui.fill(0, 0, width, height, 0xE6071622);
            gui.drawCenteredString(font, "HOLOGRAM SETTINGS", width / 2, Math.max(30, (height - 160) / 2) - 17, 0xFF8CEFFF);
            super.render(gui, mouseX, mouseY, partialTick);
            return;
        }
        openProgress = Math.min(1F, openProgress + 0.13F);
        // Dim the world but keep the camera visible. The radial wheel is closed by the caller.
        gui.fill(0, 0, width, height, (int)(0x90 * openProgress) << 24 | 0x061520);
        int slide = (int)((1F - openProgress) * 18);
        gui.fill(panelLeft, panelTop + slide, panelRight, panelBottom + slide, 0xE50B2532);
        gui.fill(panelLeft, panelTop + slide, panelRight, panelTop + 2 + slide, 0xDD00E5FF);
        gui.drawString(font, "RECON BIRD  /  PATROL CONFIG", panelLeft + 10, panelTop + 4 + slide, 0xFF8CEFFF);
        gui.fill(mapLeft, mapTop, mapLeft + mapSize, mapTop + mapSize, 0x9B071923);
        int infoX = infoX();
        gui.drawString(font, "Waypoints: " + offsets.size() + " / 16", infoX, mapTop + 4, 0xFFC0F8FF);
        gui.drawString(font, "Zoom: " + (int)Math.round(zoom * 100) + "%", infoX, mapTop + 15, 0xFF7CC1D0);
        gui.drawString(font, "Radius: " + radius + " blocks", infoX, mapTop + 28, 0xFFC0F8FF);
        gui.drawString(font, "Height: +" + heightOffset + " blocks", infoX, mapTop + 62, 0xFFC0F8FF);
        gui.drawString(font, selected >= 0 ? "Point " + (selected+1) + " Y offset: " + (int)offsets.get(selected).y : "Select point to edit Y", infoX, mapTop + 96, 0xFF8CEFFF);
        hazardCount = routeWarningSegments = routeUnknownSegments = 0;
        long now = Util.getMillis();
        HologramProjection projection = camera();
        gui.enableScissor(mapLeft, mapTop, mapLeft + mapSize, mapTop + mapSize);
        try {
            Canvas canvas = new Canvas(gui);
            terrain.draw(canvas, projection, settings, -56 + 112 * Math.floorMod(now, 5700) / 5700.0);
            drawRoute(gui, canvas, projection, Math.floorMod(now, 1800) / 1800.0, partialTick);
        } finally {
            gui.disableScissor();
        }
        gui.drawString(font, "Waypoint warnings: " + hazardCount, infoX, mapTop + 137,
                hazardCount > 0 ? 0xFFFFB84C : 0xFF7CE9D8);
        gui.drawString(font, "Route risks: " + routeWarningSegments, infoX, mapTop + 148,
                routeWarningSegments > 0 ? 0xFFFFB84C : 0xFF7CE9D8);
        gui.drawString(font, "Unknown segments: " + routeUnknownSegments, infoX, mapTop + 159,
                routeUnknownSegments > 0 ? 0xFFB88DFF : 0xFF7CE9D8);
        if (mapSize >= 134) {
            gui.drawString(font, "RMB Orbit  |  MMB Pan", mapLeft + 3, mapTop + mapSize - 19, 0xFF95B8C7);
            gui.drawString(font, "Shift + click adds a point", mapLeft + 3, mapTop + mapSize - 10, 0xFF95B8C7);
        }
        super.render(gui, mouseX, mouseY, partialTick);
    }

    private void drawRoute(GuiGraphics gui, Canvas canvas, HologramProjection camera, double pulse, float partialTick) {
        ReconBirdEntity bird = editorBird();
        int activeIndex = bird == null ? -1 : bird.telemetryWaypointIndex();
        Vec3 active = activeIndex < 0 ? null : bird.telemetryWaypoint().orElse(null);
        boolean samePlan = active != null && activeIndex < originalRoute.size() && originalRoute.size() == offsets.size()
                && originalRoute.get(activeIndex).distanceToSqr(active) < 1e-6;
        for (int i = 0; samePlan && i < offsets.size(); i++)
            samePlan = originalRoute.get(i).distanceToSqr(worldWaypoint(offsets.get(i))) < 1e-6;

        Projected[] labels = new Projected[offsets.size()];
        for (int i = 0; i < offsets.size(); i++) {
            Point a = mapPoint(worldWaypoint(offsets.get(i)));
            Point b = mapPoint(worldWaypoint(offsets.get((i + 1) % offsets.size())));
            Projected from = camera.project(a), to = camera.project(b);
            labels[i] = from;
            boolean hazard = i < cachedHazards.size() && cachedHazards.get(i);
            RouteCheck check = i < cachedChecks.size() ? cachedChecks.get(i) : new RouteCheck(false, true, 0);
            if (hazard) hazardCount++;
            if (check.unsafe()) routeWarningSegments++;
            if (check.unknown()) routeUnknownSegments++;
            boolean complete = samePlan && i < activeIndex;
            int color = check.unsafe() || hazard ? 0xFFFCAD56 : check.unknown() ? 0xE1BB9AF6
                    : complete ? 0x986FC0D1 : 0xEE57ECFF;
            canvas.line(from, to, 4, HologramTerrain.color(color, .21 * settings.get(Option.GLOW), 1));
            canvas.line(from, to, 1.45, color);
            if (check.unsafe() && !check.unknown() && check.suggestedLift() > 0) {
                Point lifted = a.add(new Point(0, check.suggestedLift(), 0));
                Point direction = b.sub(a);
                for (int dash = 0; dash < 12; dash += 2)
                    canvas.line(camera.project(lifted.add(direction.scale(dash / 12.0))),
                            camera.project(lifted.add(direction.scale((dash + 1) / 12.0))), 1, 0xBB8CEFFF);
            }
            marker(canvas, camera, a.add(b.sub(a).scale(pulse)), 1.15, color);
            double ground = terrain.surface(a.x(), a.z());
            if (Double.isFinite(ground))
                canvas.line(camera.project(new Point(a.x(), ground - terrain.baseY(), a.z())), from, .9, 0x9274DEEF);
            marker(canvas, camera, a, i == selected ? 4 : 2.6,
                    hazard ? 0xFFFFB948 : complete ? 0x9970BFD1 : 0xFF9BF4FF);
        }
        if (active != null) {
            Point point = mapPoint(active);
            for (int i = 0; i < 24; i++) {
                double a = Math.PI * i / 12, b = Math.PI * (i + 1) / 12, radius = 3 + 3 * pulse;
                canvas.line(camera.project(point.add(new Point(radius * Math.cos(a), 0, radius * Math.sin(a)))),
                        camera.project(point.add(new Point(radius * Math.cos(b), 0, radius * Math.sin(b)))),
                        1.3, HologramTerrain.color(0xA8F6FF, .85 - .49 * pulse, 1));
            }
        }
        if (bird != null) marker(canvas, camera, mapPoint(bird.getPosition(partialTick)), 3.3, 0xFF8CFFCC);
        gui.flush();

        List<Projected> occupied = new ArrayList<>(labels.length);
        drawLabel(gui, labels, occupied, selected, 0xFFFFFFFF);
        if (samePlan) drawLabel(gui, labels, occupied, activeIndex, 0xFFD8FFFF);
        for (int i = 0; i < labels.length; i++) drawLabel(gui, labels, occupied, i, 0xFFD8F8FF);
    }

    private void drawLabel(GuiGraphics gui, Projected[] labels, List<Projected> occupied, int i, int color) {
        if (i < 0 || i >= labels.length) return;
        Projected p = labels[i];
        if (p.depth() < 1 || !insideMap(p.x(), p.y())) return;
        for (Projected other : occupied)
            if (Math.abs(other.x() - p.x()) < 13 && Math.abs(other.y() - p.y()) < 10) return;
        gui.drawCenteredString(font, Integer.toString(i + 1), (int) Math.round(p.x()), (int) Math.round(p.y() - 4), color);
        occupied.add(p);
    }

    private static void marker(Canvas canvas, HologramProjection camera, Point p, double r, int color) {
        Projected top = camera.project(p.add(new Point(0, r, 0))), bottom = camera.project(p.add(new Point(0, -r, 0)));
        for (int i = 0; i < 4; i++) {
            double a = Math.PI * i / 2, b = Math.PI * (i + 1) / 2;
            Projected v = camera.project(p.add(new Point(r * Math.cos(a), 0, r * Math.sin(a))));
            Projected w = camera.project(p.add(new Point(r * Math.cos(b), 0, r * Math.sin(b))));
            canvas.line(top, v, 1, color);
            canvas.line(v, bottom, 1, color);
            canvas.line(v, w, 1, color);
        }
    }

    /** Preview uses bounded voxel collision checks, including overhead and lateral obstacles.
     *  It does not load chunks and is not a substitute for server-side navigation safety.
     */
    private record RouteCheck(boolean unsafe, boolean unknown, double suggestedLift) {}
    private RouteCheck checkSegment(Vec3 a, Vec3 b) {
        var level = editorWorld;
        if (level == null) return new RouteCheck(false, true, 0);
        Vec3 start = origin.add(a.x, heightOffset + a.y, a.z);
        Vec3 end = origin.add(b.x, heightOffset + b.y, b.z);
        double distance = start.distanceTo(end);
        // Never silently classify an undersampled long segment as safe.
        if (distance > MAX_ROUTE_SAMPLES * 1.25) return new RouteCheck(false, true, 0);
        int steps = Math.max(1, (int)Math.ceil(distance / 1.25));
        boolean unsafe = false, unknown = false, liftPossible = true;
        double requiredLift = 0;
        // Limit the vertical search for a proposed raised corridor to 32 blocks.
        for (int j = 0; j <= steps; j++) {
            Vec3 center = start.lerp(end, (double)j / steps);
            ClearanceCheck current = inspectClearance(level, center);
            unknown |= current.unknown();
            double ground = terrain.surface(center.x - origin.x, center.z - origin.z);
            boolean belowMesh = Double.isFinite(ground) && center.y < ground + .6;
            if (!current.blocked() && !belowMesh) continue;
            unsafe = true;
            boolean found = false;
            for (int rise = 2; rise <= 32; rise += 2) {
                ClearanceCheck candidate = inspectClearance(level, center.add(0, rise, 0));
                unknown |= candidate.unknown();
                if (candidate.unknown()) break;
                if (!candidate.blocked() && (!belowMesh || center.y + rise >= ground + .6)) {
                    requiredLift = Math.max(requiredLift, rise + 2.0);
                    found = true;
                    break;
                }
            }
            // No clearance within search ceiling: don't draw a misleading safe detour.
            if (!found) liftPossible = false;
        }
        if (!liftPossible || unknown) return new RouteCheck(unsafe, unknown, 0);
        if (requiredLift > 0) {
            // The maximum local lift must still clear the entire raised segment.
            for (int j = 0; j <= steps; j++) {
                ClearanceCheck raised = inspectClearance(level,
                        start.lerp(end, (double) j / steps).add(0, requiredLift, 0));
                Vec3 center = start.lerp(end, (double) j / steps);
                double ground = terrain.surface(center.x - origin.x, center.z - origin.z);
                if (raised.blocked() || raised.unknown() || (Double.isFinite(ground) && center.y + requiredLift < ground + .6))
                    return new RouteCheck(unsafe, raised.unknown(), 0);
            }
        }
        return new RouteCheck(unsafe, unknown, requiredLift);
    }
    private record ClearanceCheck(boolean blocked, boolean unknown) {}
    /** Conservative AABB volume around the bird's flight center. */
    private ClearanceCheck inspectClearance(net.minecraft.world.level.Level level, Vec3 center) {
        int minX = (int)Math.floor(center.x - BIRD_CLEARANCE_RADIUS);
        int maxX = (int)Math.floor(center.x + BIRD_CLEARANCE_RADIUS);
        int minY = (int)Math.floor(center.y - BIRD_CLEARANCE_HEIGHT / 2);
        int maxY = (int)Math.floor(center.y + BIRD_CLEARANCE_HEIGHT / 2);
        int minZ = (int)Math.floor(center.z - BIRD_CLEARANCE_RADIUS);
        int maxZ = (int)Math.floor(center.z + BIRD_CLEARANCE_RADIUS);
        boolean blocked = false, unknown = false;
        for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++) {
            if (!level.hasChunkAt(new BlockPos(x, minY, z))) { unknown = true; continue; }
            for (int y = minY; y <= maxY; y++) {
                if (y < level.getMinBuildHeight() || y >= level.getMaxBuildHeight()) { blocked = true; continue; }
                BlockPos pos = new BlockPos(x, y, z);
                var state = level.getBlockState(pos);
                if (!state.getCollisionShape(level, pos).isEmpty()) blocked = true;
            }
        }
        return new ClearanceCheck(blocked, unknown);
    }
    private boolean isWaypointHazard(Vec3 offset) {
        Vec3 p = worldWaypoint(offset);
        BlockPos block = BlockPos.containing(p);
        return editorWorld.hasChunkAt(block) && p.y < editorWorld.getHeight(
                Heightmap.Types.MOTION_BLOCKING, block.getX(), block.getZ()) + 4;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (!settingsOpen && insideMap(x, y)) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) { rotatingMap = true; return true; }
            if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) { panningMap = true; return true; }
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                HologramProjection projection = camera();
                if (hasShiftDown()) {
                    Point hit = terrain.pick(projection.ray(x, y));
                    if (hit != null) addPoint(new Vec3(hit.x(), Math.max(0,
                            hit.y() + terrain.baseY() - origin.y - heightOffset + 6), hit.z()));
                    return true;
                }
                double nearest = Double.POSITIVE_INFINITY;
                selected = -1;
                for (int i = 0; i < offsets.size(); i++) {
                    Projected p = projection.project(mapPoint(worldWaypoint(offsets.get(i))));
                    if (p.depth() > 1 && p.depth() < nearest && Math.hypot(x - p.x(), y - p.y()) <= 10) {
                        selected = i; nearest = p.depth(); grabX = x - p.x(); grabY = y - p.y();
                    }
                }
                draggingWaypoint = selected >= 0;
                return true;
            }
        }
        return super.mouseClicked(x, y, button);
    }
    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && rotatingMap) {
            yaw = (yaw + dx * .65) % 360;
            if (dy != 0) targetPitch = Mth.clamp(targetPitch - dy * .009, .36, Math.PI / 2);
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE && panningMap) {
            panX = Mth.clamp(panX + dx, -mapSize * 1.5, mapSize * 1.5);
            panY = Mth.clamp(panY + dy, -mapSize * 1.5, mapSize * 1.5);
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && draggingWaypoint && selected >= 0 && selected < offsets.size()) {
            Vec3 old = offsets.get(selected);
            Point p = camera().ray(x - grabX, y - grabY).atHeight(mapPoint(worldWaypoint(old)).y());
            if (p != null) {
                offsets.set(selected, new Vec3(Mth.clamp(p.x(), -48, 48), old.y, Mth.clamp(p.z(), -48, 48)));
                invalidatePreview();
            }
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }
    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && draggingWaypoint) { draggingWaypoint = false; return true; }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && rotatingMap) { rotatingMap = false; return true; }
        if (button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE && panningMap) { panningMap = false; return true; }
        return super.mouseReleased(x, y, button);
    }
    @Override public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        if (!settingsOpen && insideMap(x, y)) {
            zoom = Mth.clamp(zoom * Math.pow(1.12, scrollY), settings.get(Option.MIN_ZOOM), settings.get(Option.MAX_ZOOM));
            return true;
        }
        return super.mouseScrolled(x, y, scrollX, scrollY);
    }
    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (!settingsOpen && key == GLFW.GLFW_KEY_DELETE && selected >= 0 && selected < offsets.size() && offsets.size() > 1) {
            offsets.remove(selected); selected = -1; invalidatePreview(); return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }
    @Override public boolean isPauseScreen() { return false; }
}
