package dev.arglasses.display;

import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.ProjectionSettings.Effect;
import dev.arglasses.projection.SpatialMotion;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.ui.LayoutSettings;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.LightLayer;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Vector4f;

/**
 * 【模块关系】
 *   相机/玩家 -> HUD 空间调度 <- 模块注册与显示策略
 *                 |
 *        避让/弹簧/亮度 -> 齐次投影 -> 原版 GUI 顶点
 * 所有瞬态偏移存在 State 中，既不会改动布局文件，也不会改变玩家视角。
 */
public final class HudSpace {
    private static final float FOCAL = 375;
    private final HudModule[] priority = HudModule.VALUES.clone();
    private final Rectangle[] occupied = new Rectangle[HudModule.VALUES.length + 12];
    private ProjectionSettings orderedBy;
    private long now, lightAt;
    private final ProjectionStartup startup = new ProjectionStartup();
    private final org.joml.Vector2f boundaryVertex = new org.joml.Vector2f();

    private EnvironmentLight.Material light = new EnvironmentLight.Material(1, 1);

    private static final class State {
        final SpatialMotion spring = new SpatialMotion();
        final SpatialAvoidance.Solver layout = new SpatialAvoidance.Solver();
        float anchorX, anchorY, x, y;
        boolean placed;
        SpatialPlane plane;
        LayoutSettings.Transform style;
        float alpha, opening, sceneAlpha=1;
        SpatialAvoidance.Decision avoid = SpatialAvoidance.CLEAR;
        long releaseAt;
    }

    public record Rectangle(float x, float y, float halfWidth, float halfHeight) {
        public boolean overlaps(Rectangle other) {
            return Math.abs(x - other.x) < halfWidth + other.halfWidth && Math.abs(y - other.y) < halfHeight + other.halfHeight;
        }
        public Rectangle move(float dx, float dy) { return new Rectangle(x + dx, y + dy, halfWidth, halfHeight); }
    }

    private final EnumMap<HudModule, State> states = new EnumMap<>(HudModule.class);
    private final java.util.Map<String,External> external=new java.util.HashMap<>();
    private record External(Rectangle bounds,SpatialAvoidance.Decision target,float x,float y,float fade,long frame,long hold,
                            boolean important,SpatialAvoidance.Solver solver) {}
    private final Rectangle[] fixed=new Rectangle[10];
    private final Vector4f projected = new Vector4f();
    private Rectangle target, interaction;
    private long last;
    private float cameraYaw, cameraPitch, dx, dy, dt, gait, landing, ambient = 1, glass = 1, focus;
    private boolean lastGround, active;

    public HudSpace() { for (var module : HudModule.VALUES) states.put(module, new State()); }

    public void frame(Minecraft mc, ProjectionSettings options, boolean visible, boolean combat, long now) {
        this.now = now;
        startup.update(mc.level, mc.player != null && mc.player.isAlive()
                && dev.arglasses.equipment.Equipment.kind(dev.arglasses.equipment.Equipment.worn(mc.player)) != null, visible && !mc.isPaused(), now);
        long elapsed = now - last;
        dt = last == 0 ? .016f : Math.clamp(elapsed * .001f, .001f, .25f);
        last = now;
        var camera = mc.gameRenderer.getMainCamera();
        float nextYaw = camera.getYRot(), nextPitch = camera.getXRot();
        if (!visible || mc.isPaused() || !active || elapsed > 450) {
            dx = dy = landing = gait = focus = 0;
            lastGround = mc.player != null && mc.player.onGround();
            for (var state : states.values()) {
                state.placed = false;
                state.releaseAt = 0;
                state.avoid = SpatialAvoidance.CLEAR;
                state.layout.reset();
                state.spring.reset(0);
            }
            lightAt = 0;
            if(!visible) external.clear();
        } else {
            dx = Math.clamp(Mth.wrapDegrees(nextYaw - cameraYaw) / dt * -.054f, -13, 13);
            dy = Math.clamp((nextPitch - cameraPitch) / dt * -.045f, -10, 10);
            var movement = mc.player.getDeltaMovement();
            float cadence = mc.player.isSprinting() ? 13 : 8;
            boolean grounded = mc.player.onGround();
            if (grounded && !lastGround) landing = 2.2f;
            if (!grounded && lastGround && movement.y > 0) landing = -1.25f;
            landing *= (float)Math.exp(-9 * dt);
            gait = grounded ? (float)Math.sin(now * .001 * cadence) * Math.min(1.1f, (float)movement.horizontalDistance() * 4) : 0;
            lastGround = grounded;
            focus = EnvironmentLight.blend(focus, combat ? 1 : 0, dt, combat ? 7f : 3.1f);
        }
        if (visible && !mc.isPaused() && mc.level != null && mc.player != null) {
            // 相机处光照控制边缘，视线前方的光照独立控制背景对比度，无屏幕回读。
            if (now >= lightAt) {
                lightAt = now + 125;
                var position = net.minecraft.core.BlockPos.containing(camera.getPosition());
                var ahead = net.minecraft.core.BlockPos.containing(camera.getPosition().add(mc.player.getViewVector(1).scale(3)));
                int darken = mc.level.getSkyDarken();
                boolean water = mc.player.isUnderWater();
                var edge = EnvironmentLight.sample(mc.level.getBrightness(LightLayer.SKY, position),
                        mc.level.getBrightness(LightLayer.BLOCK, position), darken, water,
                        options.manualLight, options.adaptiveLight, options.lightAdaptation);
                var backdrop = EnvironmentLight.sample(mc.level.getBrightness(LightLayer.SKY, ahead),
                        mc.level.getBrightness(LightLayer.BLOCK, ahead), darken, water,
                        options.manualLight, options.adaptiveLight, options.lightAdaptation);
                light = new EnvironmentLight.Material(edge.border(), backdrop.background());
            }
            ambient = EnvironmentLight.blend(ambient, light.border(), dt, options.lightResponse);
            glass = EnvironmentLight.blend(glass, light.background(), dt, options.lightResponse * .78f);
        }
        active = visible && !mc.isPaused();
        cameraYaw = nextYaw;
        cameraPitch = nextPitch;
        HologramRenderer.lighting(ambient, glass, dx * .25f, dy * .25f);
    }

    /** 投影真实 AABB 的八角。贴近近裁剪面时限制保护范围，避免遮挡整个屏幕。 */
    public void captureTarget(RenderLevelStageEvent event, Entity entity) {
        if (entity == null) target = null;
        else {
            var interpolation = entity.getPosition(event.getPartialTick().getGameTimeDeltaPartialTick(false));
            target = projectBounds(event, entity.getBoundingBox().move(interpolation.subtract(entity.position())));
        }
        var hit = Minecraft.getInstance().hitResult;
        interaction = hit instanceof BlockHitResult block && block.getType() == HitResult.Type.BLOCK
                ? projectBounds(event, new AABB(block.getBlockPos())) : null;
    }

    private Rectangle projectBounds(RenderLevelStageEvent event, AABB box) {
        var camera = event.getCamera().getPosition();
        float minX = 2, minY = 2, maxX = -2, maxY = -2;
        for (int i = 0; i < 8; i++) {
            projected.set((float)(((i & 1) == 0 ? box.minX : box.maxX) - camera.x),
                    (float)(((i & 2) == 0 ? box.minY : box.maxY) - camera.y),
                    (float)(((i & 4) == 0 ? box.minZ : box.maxZ) - camera.z), 1);
            event.getModelViewMatrix().transform(projected);
            event.getProjectionMatrix().transform(projected);
            if (projected.w <= .075f) continue;
            float x = projected.x / projected.w, y = -projected.y / projected.w;
            minX = Math.min(minX, x); minY = Math.min(minY, y);
            maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
        }
        if (minX >= maxX || minY >= maxY || minX > 1 || minY > 1 || maxX < -1 || maxY < -1) return null;
        return new Rectangle((minX + maxX) / 2, (minY + maxY) / 2,
                Math.min(.42f, (maxX - minX) / 2), Math.min(.42f, (maxY - minY) / 2));
    }

    private static Rectangle screen(Rectangle ndc, float cx, float cy) {
        return new Rectangle(cx * (1 + ndc.x), cy * (1 + ndc.y), cx * ndc.halfWidth, cy * ndc.halfHeight);
    }

    /** 非原版模块复用同一实体、方块和镜面实测边界。上一帧面板只短期占位。 */
    public SpatialAvoidance.Decision external(String id,GuiGraphics g,Rectangle bounds,ProjectionSettings options,boolean high) {
        var mc=Minecraft.getInstance();
        if(!active || mc.screen!=null || !options.spatialAvoidance
                || !dev.arglasses.core.smart.SmartSettings.AVOID.get()) return SpatialAvoidance.CLEAR;
        float w=g.guiWidth(),h=g.guiHeight();
        int n=fixed(mc,w,h,fixed);
        for(var entry:external.entrySet()) {
            if(n>=fixed.length || entry.getKey().equals(id) || now-entry.getValue().frame>140) continue;
            if(entry.getKey().equals("ammo") && entry.getValue().fade<.64f) fixed[n++]=entry.getValue().bounds;
        }
        var old=external.get(id);
        if(old!=null && old.frame==now) return new SpatialAvoidance.Decision(old.x,old.y,old.fade);
        var previous=old==null?SpatialAvoidance.CLEAR:old.target;
        var solver=old==null?new SpatialAvoidance.Solver():old.solver;
        long started=dev.arglasses.core.scheduler.MapPerformance.profiling()?System.nanoTime():0;
        var target=solver.resolve(bounds,fixed,n,w,h,options.avoidDistance,previous,old!=null&&now<old.hold,high);
        dev.arglasses.core.scheduler.MapPerformance.hud(started);
        float gain=1-(float)Math.exp(-dt*13);
        float x=Mth.lerp(gain,old==null?0:old.x,target.x());
        float y=Mth.lerp(gain,old==null?0:old.y,target.y());
        float fade=Mth.lerp(gain,old==null?0:old.fade,target.fade());
        long hold=target.equals(previous)&&old!=null?old.hold:now+options.avoidHoldMillis;
        external.put(id,new External(bounds.move(x,y),target,x,y,fade,now,hold,high,solver));
        return new SpatialAvoidance.Decision(x,y,fade);
    }

    private int fixed(Minecraft mc,float w,float h,Rectangle[] boxes) {
        int count=0;
        boxes[count++]=new Rectangle(w/2,h/2,13,12);
        if(target!=null) boxes[count++]=screen(target,w/2,h/2);
        if(interaction!=null) boxes[count++]=screen(interaction,w/2,h/2);
        var optic=dev.arglasses.client.optic.OpticHud.view(mc).covered();
        if(optic!=null && optic.area()<.8f) boxes[count++]=new Rectangle((optic.left()+optic.right())*w/2,
                (optic.top()+optic.bottom())*h/2,(optic.right()-optic.left())*w/2,(optic.bottom()-optic.top())*h/2);
        return count;
    }

    public void resetTarget() { target = interaction = null; }

    public void prepare(GuiGraphics g, LayoutSettings.Layout layout, ProjectionSettings options,
                        java.util.function.Predicate<HudModule> requested, java.util.Map<HudModule, Rectangle> measured) {
        float width = g.guiWidth(), height = g.guiHeight(), cx = width / 2, cy = height / 2;
        boolean depthEffect = options.effect(Effect.DEPTH);
        if (orderedBy != options) {
            Arrays.sort(priority, Comparator.comparingInt((HudModule m) -> options.priority(m.feature, m.priority)).reversed()
                    .thenComparingInt(HudModule::ordinal));
            orderedBy = options;
        }
        boolean avoidEnabled=options.spatialAvoidance && dev.arglasses.core.smart.SmartSettings.AVOID.get();
        int count=avoidEnabled?fixed(Minecraft.getInstance(),width,height,occupied):0;
        if(avoidEnabled) for(var other:external.values())
            if(count<fixed.length && other.important && now-other.frame<140 && other.fade<.64f) occupied[count++]=other.bounds;
        long solveNanos=0;
        boolean profile=dev.arglasses.core.scheduler.MapPerformance.profiling();
        for (var module : priority) {
            var s = states.get(module);
            var style = layout.get(module.element);
            if (!style.visible() || !options.enabled.contains(module.feature)) {
                s.placed = false;
                continue;
            }
            boolean shown = requested.test(module);
            if (!shown && !s.placed) continue;
            float px = module == HudModule.EFFECTS ? width + module.x : cx + module.x;
            float py = (module.bottom() ? height : module.top() ? 0 : cy) + module.y;
            float goalX = px + (module.steady() ? 0 : style.x());
            float goalY = py + (module.steady() ? 0 : style.y());
            // 左下角常驻属性共享平面，避免四条因景深和避让出现不同尺寸或错位。
            boolean stack = !layout.legacyVitals().contains(module.element)
                    && (module == HudModule.HEALTH || module == HudModule.ARMOR || module == HudModule.FOOD
                    || module == HudModule.XP || module == HudModule.EFFECTS);
            boolean stable = stack || module.steady();
            float depth = depthEffect && !module.steady() ? (stack ? 0 : module.depth) + style.depth() : 0;
            float size = FOCAL / Math.max(180, FOCAL + depth);
            var observed = measured.get(module);
            if (observed != null) {
                goalX = observed.x + style.x();
                goalY = observed.y + style.y();
            }
            var box = new Rectangle(goalX, goalY, (observed == null ? module.width / 2f : observed.halfWidth) * style.scale() * size,
                    (observed == null ? module.height / 2f : observed.halfHeight) * style.scale() * size);
            var avoid = SpatialAvoidance.CLEAR;
            if (avoidEnabled && !stable && shown && module != HudModule.HOTBAR) {
                long begin=profile?System.nanoTime():0;
                avoid = s.layout.resolve(box, occupied, count, width, height, options.avoidDistance,
                        s.avoid, now < s.releaseAt, options.priority(module.feature, module.priority) >= 80);
                if(profile) solveNanos+=System.nanoTime()-begin;
                if (!avoid.equals(s.avoid)) s.releaseAt = now + options.avoidHoldMillis;
            }
            s.avoid = avoid;
            var motion = s.spring;
            boolean animate = style.animated() && style.animationStrength()>0 && options.effect(Effect.TRANSITION) && options.motionProfile.multiplier>0;
            if (!s.placed) {
                motion.reset(style.animated() && shown && !module.bottom() && !module.steady() ? .20f : 1);
                s.placed = true;
            }
            float gain = depthEffect && style.animated() && !module.steady() && options.physicsFeedback && options.moveInertia > 0
                    ? options.moveInertia * options.parallaxGain() * style.parallax() * options.motion(module.feature) * (stack ? .42f : 1) * options.motionProfile.multiplier * Math.clamp(1 - depth / 370f, .28f, 1.3f) : 0;
            motion.step(dt, dx * gain, (dy + gait + landing) * gain, avoid.x(), avoid.y(), shown ? 1 : 0, avoid.fade(),
                    options.damping(module.feature), options.animation(module.feature)*Math.max(.2f,options.motionProfile.multiplier));
            if (!animate) motion.visibility = shown ? 1 : 0;
            if (motion.visibility < .035f) { s.placed = false; continue; }
            float open = animate ? Math.min(1, (1 - motion.visibility) * style.animationStrength()) : 0;
            int bootPriority = switch (module) {
                case AMMO -> 110;
                case HOTBAR -> 70;
                case SCANNER -> 50;
                default -> module.priority;
            };
            float boot = options.startupAnimation && animate && !module.steady()
                    ? startup.visibility(now, options.startupSpeed,
                            options.startupStrength * Math.min(1, options.motionProfile.multiplier), bootPriority) : 1;
            s.opening = (1 - open) * boot;
            float sign = options.opening(module.feature, goalX < cx ? -1 : 1);
            s.anchorX = goalX;
            s.anchorY = goalY;
            s.x = goalX + motion.x + motion.slide + (module.steady() ? 0 : sign * open * 9);
            if (boot < 1) s.x += startup.offset(now, options.startupSpeed, options.startupStrength)
                    * Math.clamp(ambient, .4f, 1);
            s.y = goalY + motion.y + motion.slideY + (module.steady() ? 0 : open * 3);
            float combatAlpha = module == HudModule.XP || module == HudModule.NAVIGATION ? 1 - focus * .40f
                    : module.primaryCombat() ? .90f + focus * .10f : 1;
            s.sceneAlpha=EnvironmentLight.blend(s.sceneAlpha,dev.arglasses.ui.SmartCore.visibility(module),dt,7f);
            s.alpha = motion.visibility * (1 - motion.avoidance) * combatAlpha * boot * s.sceneAlpha;
            float retreat = options.priority(module.feature, module.priority) < 80 ? motion.avoidance * .10f + focus * .025f : 0;
            float strength = style.perspective();
            if (goalX + box.halfWidth < -32 || goalX - box.halfWidth > width + 32
                    || goalY + box.halfHeight < -32 || goalY - box.halfHeight > height + 32) {
                s.placed = false;
                continue;
            }
            // 准星和真实弹道端点不能因优先级、战斗专注或关闭动画产生任何投影偏差。
            var response = dev.arglasses.hologram.ProjectionFeedback.pose(style, depthEffect ? .84f : .25f, module.depth);
            s.style=style;
            s.plane = module.steady() ? new SpatialPlane(goalX,goalY,1,0,0,1,0,0)
                    : response.plane(s.x, s.y, depth + open * 45 + (1 - boot) * 16, 1 - open * .13f - retreat,
                            depthEffect ? style.pitch() + (stack ? 8 : 5) + dy * .19f * gain : 0,
                            depthEffect ? style.yaw() + (stack ? -14 : sign * (-9 - open * 18)) + dx * .21f * gain : 0,
                            style.roll(), FOCAL, Math.max(width, height) * .65f, strength);
            if (!module.steady()) {
                float localWidth = (observed == null ? module.width / 2f : observed.halfWidth) * style.scale();
                float localHeight = (observed == null ? module.height / 2f : observed.halfHeight) * style.scale();
                s.plane = s.plane.fit(localWidth, localHeight, 14 * style.thickness() + 4,
                        width, height, 3, boundaryVertex);
            }
            // 快捷栏通常固定在视口底部，与 HUD 的可操作位置一致；上方资源条应优先绕开它。
            if (avoidEnabled && shown && !module.steady() && avoid.fade() < .7f) occupied[count++] = box.move(avoid.x(), avoid.y());
        }
        if(profile) dev.arglasses.core.scheduler.MapPerformance.hudNanos(solveNanos);
    }

    public boolean ready(HudModule module) { return states.get(module).placed; }

    public void draw(GuiGraphics g, HudModule module, Runnable paint) {
        var state = states.get(module);
        if (state.placed) HologramRenderer.panel(g, HologramRenderer.Space.VISOR,state.plane,
                state.anchorX,state.anchorY,state.alpha,module.feature,
                () -> HologramRenderer.opening(state.opening, () -> HologramRenderer.material(state.style,paint)));
    }
}
