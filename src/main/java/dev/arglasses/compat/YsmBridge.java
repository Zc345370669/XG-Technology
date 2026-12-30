package dev.arglasses.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.equipment.GlassesKind;
import dev.arglasses.equipment.GlassesRenderLayer;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.YsmFit;
import dev.arglasses.projection.YsmProfiles;
import dev.arglasses.ui.ClientEvents;
import dev.arglasses.ui.backpack.AvatarJoints;
import dev.arglasses.ui.backpack.EquipmentRig.Joint;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * YSM 本次动画图层 -> 已核对的装备骨骼链 -> 眼镜渲染
 *                    \-> 本次人物预览关节 -> 固定格连线
 * 仅保留版本固定的方法句柄；不持有模型、玩家或失效的骨骼矩阵。
 */
public final class YsmBridge {
    private static final String MOD = "yes_steve_model";
    public static final String VERIFIED_BUILD = "2.6.5-neoforge+mc1.21.1";
    private static boolean disabled, reported, estimated;
    private static Preview override;

    private record Preview(Player player, ItemStack stack, ProjectionSettings config, BiConsumer<String, YsmFit> modelFound) {}

    private YsmBridge() {}
    public static boolean installed() { return ModList.get().isLoaded(MOD); }
    public static boolean isReferenceBuild(String version) { return VERIFIED_BUILD.equals(version); }

    public static void preview(GuiGraphics g, int x, int y, int right, int bottom, int scale,
                               float yaw, float pitch, Player player) {
        drawPreview(g, x, y, right, bottom, scale, yaw, pitch, player, ClientEvents.projection());
    }

    public static void calibrate(GuiGraphics g, int x, int y, int right, int bottom, int scale, float yaw, float pitch,
                                 Player player, ItemStack stack, ProjectionSettings config, BiConsumer<String, YsmFit> modelFound) {
        var previous = override;
        override = new Preview(player, stack, config, modelFound);
        try {
            drawPreview(g, x, y, right, bottom, scale, yaw, pitch, player, config);
        } finally {
            override = previous;
        }
    }

    private static void drawPreview(GuiGraphics g, int x, int y, int right, int bottom, int scale,
                                    float yaw, float pitch, Player player, ProjectionSettings config) {
        // YSM 在此原版入口标记“库存预览”，随后使用自身的人物渲染。
        int fit = installed() ? Math.max(1, Math.round(scale * config.ysmPreviewScale)) : scale;
        InventoryScreen.renderEntityInInventoryFollowsAngle(g, x, y, right, bottom, fit, .06f, yaw, pitch, player);
    }

    public static ItemStack renderStack(Player player) {
        var preview = override;
        return preview != null && preview.player == player ? preview.stack : Equipment.worn(player);
    }

    public static void calibrateVanilla(PoseStack pose, Player player, ItemStack stack) {
        var preview = override;
        if (preview == null || preview.player != player) return;
        var kind = Equipment.kind(stack);
        if (kind == null) return;
        var original = preview.config.ysmLegacyFit();
        var fit = preview.config.ysmFit(YsmProfiles.DEFAULT, kind);
        // 原版预览近似局部坐标，方便缺少 YSM 时观察两种模型。
        pose.translate(fit.x() - original.x(), fit.y() - original.y(),
                fit.z() - original.z() + fit.lensDistance());
        rotate(pose, fit);
        float scale = fit.scale() / original.scale();
        pose.scale(scale, scale, scale);
    }

    public static void headLayer(Object animatable, PoseStack pose, MultiBufferSource buffers, int light,
                                 float headYaw, float headPitch) {
        if (disabled || Build.access == null) return;
        var bridge = Build.access;
        try {
            Object entity = bridge.player.invokeExact(animatable);
            if (!(entity instanceof Player player) || player.isInvisible()) return;
            ItemStack stack = renderStack(player);
            boolean joints = AvatarJoints.capturing(player);
            if (stack.isEmpty() && !joints) return;
            Object model = bridge.model.invokeExact(animatable);
            if (model == null) return;
            String modelId = YsmProfiles.modelKey((String) bridge.id.invokeExact(animatable));
            var preview = override;
            boolean calibrating = preview != null && preview.player == player;
            var settings = calibrating ? preview.config : ClientEvents.projection();
            if (joints) {
                AvatarJoints.sampleYsmBody(pose, player);
                sampleOffHand(pose, player, bridge, model);
            }
            var chain = (List<?>) bridge.head.invokeExact(model);
            pose.pushPose();
            try {
                var kind = Equipment.kind(stack);
                var fit = kind == null ? null : settings.ysmFit(modelId, kind);
                float rootHandedness=pose.last().pose().determinant3x3();
                boolean reliable = (fit == null || !fit.bodyFallback()) && apply(bridge, pose, chain)
                        && YsmMount.preservesHandedness(rootHandedness,pose.last().pose().determinant3x3());
                if (!reliable) {
                    // 丢弃不可用骨链产生的整个姿态。从正绘制的人物空间估算眼高。
                    pose.popPose();
                    pose.pushPose();
                    pose.translate(0, YsmMount.headHeight(player.getEyeHeight()), 0);
                    pose.mulPose(Axis.YP.rotationDegrees(YsmMount.safeAngle(headYaw)));
                    pose.mulPose(Axis.XP.rotationDegrees(YsmMount.safeAngle(headPitch)));
                    if (!estimated) {
                        estimated = true;
                        LogUtils.getLogger().debug("AR Glasses uses an estimated YSM head mount for {}", modelId);
                    }
                } else if (!reported) {
                    reported = true;
                    LogUtils.getLogger().info("AR Glasses resolved the animated YSM head mount");
                }
                if (!usable(pose)) return;
                if (joints) {
                    AvatarJoints.sampleYsm(pose, player, Joint.HELMET, -.09f, .22f, 0);
                    AvatarJoints.sampleYsm(pose, player, Joint.GLASSES, .11f, .12f, -.12f);
                }
                if (fit == null) return;
                if (!settings.ysmHasCalibration(modelId,kind))
                    fit = reliable ? YsmEyeMount.fit(model,chain,fit) : YsmMount.lowerDefault(fit);
                if (calibrating) preview.modelFound.accept(modelId, fit);
                pose.translate(fit.x(), fit.y(), fit.z() + fit.lensDistance());
                rotate(pose, fit);
                pose.scale(fit.scale(), fit.scale(), fit.scale());
                GlassesRenderLayer.drawItem(pose, buffers, light, player, stack);
            } finally {
                pose.popPose();
            }
        } catch (Error failure) {
            if (!(failure instanceof LinkageError)) throw failure;
            disable(failure);
        } catch (Throwable failure) {
            disable(failure);
        }
    }

    private static void rotate(PoseStack pose, YsmFit fit) {
        if (fit.yaw() != 0) pose.mulPose(Axis.YP.rotationDegrees(fit.yaw()));
        if (fit.pitch() != 0) pose.mulPose(Axis.XP.rotationDegrees(fit.pitch()));
        if (fit.roll() != 0) pose.mulPose(Axis.ZP.rotationDegrees(fit.roll()));
    }

    private static boolean apply(Access a, PoseStack pose, List<?> chain) throws Throwable {
        if (chain == null || chain.isEmpty() || chain.size() > 96) return false;
        // YSM 的布尔值是祖先图层状态，其原生头戴物品同样不将它作为成功标志。
        try {
            boolean ignored = (boolean) a.apply.invokeExact(pose, chain);
            return usable(pose);
        } catch (IndexOutOfBoundsException | NullPointerException malformedBone) {
            // 某个模型的链损坏只影响本次渲染；其它模型仍可继续使用头骨。
            return false;
        }
    }

    private static boolean usable(PoseStack pose) {
        return YsmMount.usable(pose.last().pose()) && pose.last().normal().isFinite();
    }

    private static void sampleOffHand(PoseStack pose, Player player, Access a, Object model) throws Throwable {
        var chain = (List<?>) a.offHand.invokeExact(model);
        pose.pushPose();
        try {
            if (apply(a, pose, chain)) AvatarJoints.sampleYsm(pose, player, Joint.HAND, 0, 0, 0);
        } finally {
            pose.popPose();
        }
    }

    private static void disable(Throwable failure) {
        disabled = true;
        LogUtils.getLogger().warn("AR Glasses could not use the YSM 2.6.5 animated layer", failure);
    }

    private record Access(MethodHandle player, MethodHandle model, MethodHandle id, MethodHandle head,
                          MethodHandle offHand, MethodHandle apply) {}

    private static class Build {
        static final Access access = ModList.get().getModContainerById(MOD)
                .map(mod -> find()).orElse(null);

        private static Access find() {
            try {
                final String root = "com.elfmcys.yesstevemodel.";
                var anim = Class.forName(root + "OOoOoO0o0o0o000OO0o0ooo0");
                var model = anim.getMethod("O00OOOo00Oo0OO0000oOo0oo");
                var type = model.getReturnType();
                var bones = Class.forName(root + "oOOOOOOO0ooOo0OoOOO0ooOO");
                var lookup = MethodHandles.publicLookup();
                return new Access(
                        lookup.unreflect(anim.getMethod("ooo00OoO00OOOO0oOooOo0Oo")).asType(MethodType.methodType(Object.class, Object.class)),
                        lookup.unreflect(model).asType(MethodType.methodType(Object.class, Object.class)),
                        lookup.unreflect(anim.getMethod("oO0o0O0OoOOooooOo00O0o0o")).asType(MethodType.methodType(String.class, Object.class)),
                        lookup.unreflect(type.getMethod("oO0O000o0oooOOO0O0oooOO0")).asType(MethodType.methodType(List.class, Object.class)),
                        lookup.unreflect(type.getMethod("Oo0O0OoOo0O0oOoo0000O0oO")).asType(MethodType.methodType(List.class, Object.class)),
                        lookup.unreflect(bones.getMethod("oOo0OO0O0o000OO0O000oo0o", PoseStack.class, List.class))
                );
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                LogUtils.getLogger().warn("AR Glasses could not resolve the YSM 2.6.5 head path", unavailable);
                return null;
            }
        }
    }
}
