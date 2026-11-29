package dev.arglasses.client.optic;

import dev.arglasses.client.camera.ReconCameraRenderer;
import dev.arglasses.compat.PipCapture;
import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.display.WeaponReadout;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.scan.OpticScan;
import dev.arglasses.vehicle.SuperbVehicleAdapter;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;

/** 统一管理镜头分类、遮挡和 HUD 策略。适配器只报告当前渲染状态，无权更改输入或相机。 */
public final class OpticHud {
    @FunctionalInterface public interface Provider { OpticPolicy.View read(Minecraft minecraft); }
    private static final List<Provider> PROVIDERS = new CopyOnWriteArrayList<>();
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final boolean DEBUG = Boolean.getBoolean("arglasses.optic.debug");
    private static OpticPolicy.View observed, previous;
    private static OpticPolicy.Mode reported;
    private static Object level, player, observedItem, previousItem;
    private static int width, height;
    private static float spyglassScale;
    private static long ordinaryReturned, focusEvaluated = -1;
    private static boolean wasFocused;
    private static long frameNumber, cachedFrame = -1;
    private static OpticPolicy.View cached = OpticPolicy.View.NORMAL;
    private static Provider reportedFailure;

    private OpticHud() {}

    /** 在客户端注册可移除的实时适配器，返回 null 交给其他来源判断。 */
    public static AutoCloseable register(Provider provider) {
        PROVIDERS.add(java.util.Objects.requireNonNull(provider));
        return () -> PROVIDERS.remove(provider);
    }

    /** 每帧由主渲染入口调用；上一帧观测只供同一玩家、世界及手持状态的提前捕获预算使用。 */
    public static void begin(Minecraft mc) {
        frameNumber++;
        cachedFrame = -1;
        if (level != mc.level || player != mc.player || !firstPerson(mc)) {
            observed = null;
            observedItem = null;
            reported = null;
            wasFocused = false;
            ordinaryReturned = 0;
        }
        level = mc.level;
        player = mc.player;
        previous = observed;
        previousItem = observedItem;
        observed = null;
        observedItem = null;
        spyglassScale = 0;
    }

    /** 同一帧确实绘制的瞄具证据优先于仅报告 ADS 的接口。 */
    public static void observe(OpticPolicy.View view) {
        var mc = Minecraft.getInstance();
        if (!firstPerson(mc) || ReconCameraRenderer.capturing() || PipCapture.pass() != PipCapture.Pass.WORLD) return;
        if (observed != null && observed.full() && !view.full()) return;
        observed = view;
        observedItem = mc.player.getMainHandItem();
        cachedFrame = -1;
    }

    public static void spyglass(float scale, int guiWidth, int guiHeight) {
        spyglassScale = scale;
        width = guiWidth;
        height = guiHeight;
        cachedFrame = -1;
    }

    private static boolean firstPerson(Minecraft mc) {
        return mc.player != null && mc.player.isAlive() && !mc.player.isSpectator() && mc.level != null
                && mc.options.getCameraType().isFirstPerson() && mc.getCameraEntity() == mc.player;
    }

    public static OpticPolicy.View view(Minecraft mc) {
        if (!firstPerson(mc)) return OpticPolicy.View.NORMAL;
        if (cachedFrame == frameNumber) return cached;
        cachedFrame = frameNumber;
        cached = read(mc);
        if (DEBUG && reported != cached.mode()) {
            LOGGER.info("ARGlasses optic view: {} covered={} aperture={}", cached.mode(), cached.covered(), cached.aperture());
            reported = cached.mode();
        }
        return cached;
    }

    private static OpticPolicy.View read(Minecraft mc) {
        if (mc.player.isScoping() && mc.player.getUseItem().is(Items.SPYGLASS)) {
            OpticPolicy.Rect safe = null;
            if (spyglassScale > 0 && width > 0 && height > 0) {
                // 原版动画绘制的镜片方布。较内侧的矩形始终避开圆镜边框。
                float inner = Math.min(width, height) * spyglassScale * .23f;
                safe = new OpticPolicy.Rect(.5f - inner / width, .5f - inner / height,
                        .5f + inner / width, .5f + inner / height).screen();
            }
            return new OpticPolicy.View(OpticPolicy.Mode.SPYGLASS, null, safe, false);
        }
        for (var provider : PROVIDERS) {
            try {
                var view = provider.read(mc);
                if (view != null) return view;
            } catch (RuntimeException | LinkageError failure) {
                if (reportedFailure != provider) {
                    LOGGER.warn("ARGlasses optical view provider unavailable", failure);
                    reportedFailure = provider;
                }
            }
        }
        if (observed != null && observedItem == mc.player.getMainHandItem()) return observed;
        var superb = SuperbVehicleAdapter.opticView(mc.player);
        if (superb != null) return superb;
        if (WeaponReadout.taczReticle(mc.player) == WeaponReadout.Reticle.ADS)
            return new OpticPolicy.View(OpticPolicy.Mode.IRON, null, null, true);
        if (OpticScan.read(mc) != null)
            return new OpticPolicy.View(OpticPolicy.Mode.SMALL_OPTIC, null, null, true);
        if (mc.player.getVehicle() != null)
            return new OpticPolicy.View(OpticPolicy.Mode.VEHICLE_DRIVER, null, null, false);
        return OpticPolicy.View.NORMAL;
    }

    public static boolean focused(Minecraft mc) {
        return firstPerson(mc) && FusionConfig.HUD_FULL_FOCUS.get()
                && Equipment.kind(Equipment.worn(mc.player)) != null && view(mc).full();
    }

    /** 普通视觉层恢复时接回用户原始不透明度，遮罩出现同帧直接让出像素。 */
    public static void beginGui(Minecraft mc) {
        if (focusEvaluated == frameNumber) return;
        focusEvaluated = frameNumber;
        boolean full = focused(mc);
        if (wasFocused && !full) ordinaryReturned = System.nanoTime();
        wasFocused = full;
    }

    public static float recovery() {
        if (ordinaryReturned == 0 || wasFocused) return 1;
        float progress = Math.clamp((System.nanoTime() - ordinaryReturned) / 155_000_000f, 0, 1);
        if (progress >= 1) ordinaryReturned = 0;
        return progress * progress * (3 - 2 * progress);
    }

    /** 遮挡退场期间保留租约；下一帧确认普通状态后立即可获取实时画面。 */
    public static boolean deferOffscreen(Minecraft mc) {
        if (!firstPerson(mc) || !FusionConfig.HUD_FULL_FOCUS.get()) return false;
        if (view(mc).full()) return true;
        return previous != null && previous.full() && previousItem == mc.player.getMainHandItem()
                && (WeaponReadout.taczReticle(mc.player) == WeaponReadout.Reticle.ADS || mc.options.keyUse.isDown());
    }

    public static void ordinary(GuiGraphics g, Minecraft mc, Runnable draw) {
        var v = view(mc);
        if (FusionConfig.HUD_OPTIC_MASK.get() && v.covered() != null && !v.full()) {
            for (var part : OpticPolicy.outside(v.covered())) clip(g, part, draw);
        } else draw.run();
    }

    /** 专注模式只在宿主提供有效区域且未自带对应火控时绘制辅助。 */
    public static void focus(GuiGraphics g, Minecraft mc, Runnable ballistic) {
        var v = view(mc);
        if (v.aperture() == null || v.nativeFireControl()) return;
        clip(g, v.aperture(), () -> {
            if (v.mode() != OpticPolicy.Mode.SPYGLASS) {
                ballistic.run();
                return;
            }
            if (!FusionConfig.HUD_OBSERVE_RANGE.get()) return;
            var source = mc.player.getEyePosition();
            var ray = source.add(mc.player.getLookAngle().scale(128));
            var hit = mc.level.clip(new ClipContext(source, ray, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
            if (hit.getType() != HitResult.Type.MISS)
                g.drawCenteredString(mc.font, Component.translatable("optic.arglasses.range",
                        Math.round(hit.getLocation().distanceTo(source))), g.guiWidth() / 2, g.guiHeight() / 2 + 10, 0xff8ee9ff);
        });
    }

    private static void clip(GuiGraphics g, OpticPolicy.Rect rect, Runnable draw) {
        var r = rect.screen();
        int w = g.guiWidth(), h = g.guiHeight();
        int x0 = (int)Math.ceil(r.left() * w), x1 = (int)Math.floor(r.right() * w);
        int y0 = (int)Math.ceil(r.top() * h), y1 = (int)Math.floor(r.bottom() * h);
        if (x0 >= x1 || y0 >= y1) return;
        g.enableScissor(x0, y0, x1, y1);
        try { draw.run(); } finally { g.disableScissor(); }
    }
}
