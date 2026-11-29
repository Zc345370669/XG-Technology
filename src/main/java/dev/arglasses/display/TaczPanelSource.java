package dev.arglasses.display;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/** 只读 TaCZ 1.2.0 公共状态。可选元数据失效不会被当作零弹药或已完成换弹。 */
public final class TaczPanelSource {
    public record Identity(Component name, ResourceLocation icon, List<Component> attachments) {}
    public record Reading(Identity identity, int current, int capacity, int reserve, boolean infiniteReserve,
                          String mode, boolean overheat, boolean scoped, float zoom, String reloadStage,
                          long reloadMillis, float reloadProgress, float heatRatio, boolean inventoryFeed) {}

    private TaczPanelSource() {}

    public static boolean showKills() {
        return KillSettings.enabled();
    }

    public static long killDuration() {
        return KillSettings.duration();
    }

    private static final class KillSettings {
        static final java.util.function.Supplier<?> ENABLE = option("KILL_AMOUNT_ENABLE");
        static final java.util.function.Supplier<?> SECONDS = option("KILL_AMOUNT_DURATION_SECOND");

        private static java.util.function.Supplier<?> option(String field) {
            if (Api.INSTANCE == null) return () -> null;
            try {
                var config = Api.type("config.client.RenderConfig");
                if (config.getField(field).get(null) instanceof java.util.function.Supplier<?> value) return value;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // 击杀层由宿主继续绘制，避免导入未知版本的字段。
            }
            return () -> null;
        }

        static boolean enabled() {
            return Boolean.TRUE.equals(ENABLE.get()) && SECONDS.get() instanceof Number number && number.doubleValue() > 0;
        }

        static long duration() {
            return SECONDS.get() instanceof Number number ? (long)(1000 * number.doubleValue()) : 0;
        }
    }

    public static boolean stillHeld(ItemStack stack, ResourceLocation expected) {
        return expected.equals(weaponId(stack));
    }

    public static ResourceLocation weaponId(ItemStack stack) {
        var api = Api.INSTANCE;
        if (api == null || stack.isEmpty()) return null;
        try {
            Object gun = api.gun.invoke(null, stack);
            return gun != null && api.id.invoke(gun, stack) instanceof ResourceLocation id ? id : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    /** 直接使用枪组件和资源索引，不依赖弹匣、装填或 HUD 贴图。 */
    public static dev.arglasses.weapon.WeaponCapabilities.Heat heat(ItemStack stack) {
        var api = Api.INSTANCE;
        var id = weaponId(stack);
        if (id == null) return null;
        try {
            var index = (Optional<?>)api.clientIndex.invoke(null, id);
            if (index.isEmpty()) return null;
            Object gun = api.gun.invoke(null, stack);
            float ratio = api.heatRatio(gun, stack, api.data.invoke(index.get()));
            return ratio < 0 ? null : new dev.arglasses.weapon.WeaponCapabilities.Heat(
                    ratio, (boolean)api.overheat.invoke(gun, stack));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    public static Reading read(LocalPlayer player, ItemStack stack, WeaponReadout.Ammo ammo, Identity cached) {
        var api = Api.INSTANCE;
        if (api == null || ammo == null || ammo.nativeAmmo() == null) return null;
        try {
            var counters = ammo.nativeAmmo();
            Object gun = api.gun.invoke(null, stack);
            if (gun == null || !counters.weapon().equals(api.id.invoke(gun, stack))) return null;
            var index = (Optional<?>) api.clientIndex.invoke(null, counters.weapon());
            var display = (Optional<?>) api.display.invoke(null, stack);
            if (index.isEmpty() || display.isEmpty()) return null;
            var data = api.data.invoke(index.get());
            var reloadData = api.reloadData.invoke(data);
            Object operator = api.operator.invoke(null, player);
            boolean infinite = (boolean) api.infinite.invoke(reloadData) || !(boolean) api.needsAmmo.invoke(operator);
            boolean heat = (boolean)api.hasHeat.invoke(data) && (boolean)api.overheat.invoke(gun, stack);
            float heatRatio = api.heatRatio(gun, stack, data);
            Identity identity = cached == null ? api.identity(stack, gun, display.get()) : cached;
            String phase = null;
            long remaining = -1;
            float fraction = -1;
            if (ammo.reloading()) {
                var reload = api.reloadState.invoke(operator);
                if (reload != null && api.stateType.invoke(reload) instanceof Enum<?> state
                        && !state.name().equals("NOT_RELOADING")) {
                    phase = state.name();
                    remaining = (long)api.countdown.invoke(reload);
                    // 仅对宿主声明的弹匣换弹推导填装进度，脚本、逐发与未知阶段保留真实倒计时。
                    if (api.script.invoke(data) == null && api.feedType.invoke(reloadData) instanceof Enum<?> type
                            && type.name().equals("MAGAZINE")
                            && phase.endsWith("_FEEDING")) {
                        Object timing = api.feed.invoke(reloadData);
                        float secs = (float)(phase.startsWith("EMPTY_") ? api.empty : api.tactical).invoke(timing);
                        if (Float.isFinite(secs) && secs > 0)
                            fraction = WeaponPanelPolicy.reloadFraction(remaining, Math.round(secs * 1000));
                    }
                }
            }
            return new Reading(identity, ammo.amount(), counters.capacity(), counters.reserve(), infinite,
                    ammo.mode(), heat, ammo.scoped(), ammo.magnification(), phase, remaining, fraction, heatRatio, (boolean)api.inventoryFeed.invoke(gun, stack));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static final class Api {
        static final Api INSTANCE = bind();
        private final Method gun, id, clientIndex, display, data, reloadData, infinite, needsAmmo, reloadState;
        private final Method stateType, countdown, feedType, feed, empty, tactical, hasHeat, overheat, script;
        private final Method hudTexture, attachmentId, attachmentIndex, attachmentName;
        private final Method getHeatData, getHeatMax, getGunHeat, hasGunHeat, inventoryFeed;
        private final Object[] types;

        private Api() throws ReflectiveOperationException {
            var gunType = type("api.item.IGun");
            var api = type("api.TimelessAPI");
            var playerApi = type("api.entity.IGunOperator");
            var gunData = type("resource.pojo.data.gun.GunData");
            var attachment = type("api.item.attachment.AttachmentType");
            gun = gunType.getMethod("getIGunOrNull", ItemStack.class);
            id = gunType.getMethod("getGunId", ItemStack.class);
            attachmentId = gunType.getMethod("getAttachmentId", ItemStack.class, attachment);
            types = attachment.getEnumConstants();
            clientIndex = api.getMethod("getClientGunIndex", ResourceLocation.class);
            display = api.getMethod("getGunDisplay", ItemStack.class);
            data = type("client.resource.index.ClientGunIndex").getMethod("getGunData");
            reloadData = gunData.getMethod("getReloadData");
            hasHeat = gunData.getMethod("hasHeatData");
            getHeatData = gunData.getMethod("getHeatData");
            getHeatMax = getHeatData.getReturnType().getMethod("getHeatMax");
            getGunHeat = gunType.getMethod("getHeatAmount", ItemStack.class);
            hasGunHeat = gunType.getMethod("hasHeatData", ItemStack.class);
            inventoryFeed = gunType.getMethod("useInventoryAmmo", ItemStack.class);
            script = gunData.getMethod("getScript");
            overheat = gunType.getMethod("isOverheatLocked", ItemStack.class);
            var reloadType = reloadData.getReturnType();
            infinite = reloadType.getMethod("isInfinite");
            feedType = reloadType.getMethod("getType");
            feed = reloadType.getMethod("getFeed");
            empty = feed.getReturnType().getMethod("getEmptyTime");
            tactical = feed.getReturnType().getMethod("getTacticalTime");
            operator = playerApi.getMethod("fromLivingEntity", LivingEntity.class);
            needsAmmo = playerApi.getMethod("needCheckAmmo");
            reloadState = playerApi.getMethod("getSynReloadState");
            stateType = reloadState.getReturnType().getMethod("getStateType");
            countdown = reloadState.getReturnType().getMethod("getCountDown");
            hudTexture = type("client.resource.GunDisplayInstance").getMethod("getHUDTexture");
            attachmentIndex = api.getMethod("getClientAttachmentIndex", ResourceLocation.class);
            attachmentName = type("client.resource.index.ClientAttachmentIndex").getMethod("getName");
        }

        private final Method operator;

        private static Class<?> type(String path) throws ClassNotFoundException {
            return Class.forName("com.tacz.guns." + path, false, TaczPanelSource.class.getClassLoader());
        }

        /** 宿主热量的比例。没有热量模块时不创建热条。 */
        private float heatRatio(Object gun, ItemStack stack, Object data) throws ReflectiveOperationException {
            if (!(boolean)hasGunHeat.invoke(gun, stack)) return -1;
            Object heatData = getHeatData.invoke(data);
            if (heatData == null) return -1;
            float max = ((Number)getHeatMax.invoke(heatData)).floatValue();
            float heat = ((Number)getGunHeat.invoke(gun, stack)).floatValue();
            return Float.isFinite(max) && max > 0 && Float.isFinite(heat) && heat >= 0
                    ? Math.clamp(heat / max, 0, 1) : -1;
        }

        private Identity identity(ItemStack stack, Object gun, Object display) {
            ResourceLocation icon = null;
            var attachments = new ArrayList<Component>(6);
            try {
                if (hudTexture.invoke(display) instanceof ResourceLocation location
                        && Minecraft.getInstance().getResourceManager().getResource(location).isPresent()) icon = location;
                for (Object kind : types) {
                    if (((Enum<?>)kind).name().equals("NONE")) continue;
                    if (!(attachmentId.invoke(gun, stack, kind) instanceof ResourceLocation id)) continue;
                    var index = (Optional<?>)attachmentIndex.invoke(null, id);
                    if (index.isPresent() && attachmentName.invoke(index.get()) instanceof String key && !key.isBlank())
                        attachments.add(Component.translatable(key));
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                // 可选图标及配件缺失时仍保留已读取的弹药和枪名。
            }
            return new Identity(stack.getHoverName().copy(), icon, List.copyOf(attachments));
        }

        private static Api bind() {
            var installed = ModList.get().getModContainerById("tacz");
            if (installed.isEmpty() || !installed.get().getModInfo().getVersion().toString().equals("1.2.0")) return null;
            try { return new Api(); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                com.mojang.logging.LogUtils.getLogger().warn("ARGlasses 无法绑定 TaCZ 1.2.0 武器面板接口", unavailable);
                return null;
            }
        }
    }
}
