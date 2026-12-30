package dev.arglasses.display;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import dev.arglasses.compat.OptionalHosts;
import dev.arglasses.compat.TaczAddonLaser;
import dev.arglasses.client.TickReadouts;
import dev.arglasses.weapon.WeaponCapabilities.Heat;

/** 只读 TaCZ 1.2.0 公共状态。可选元数据失效不会被当作零弹药或已完成换弹。 */
public final class TaczPanelSource {
    public record Identity(Component name, ResourceLocation icon, List<Component> attachments) {}
    public record Reading(Identity identity, int current, int capacity, int reserve, boolean infiniteReserve,
                          String mode, boolean overheat, boolean scoped, float zoom, String reloadStage,
                          long reloadMillis, float reloadProgress, float heatRatio, boolean inventoryFeed,
                          TaczAddonLaser.Status laser) {
        public Reading(Identity identity, int current, int capacity, int reserve, boolean infiniteReserve,
                       String mode, boolean overheat, boolean scoped, float zoom, String reloadStage,
                       long reloadMillis, float reloadProgress, float heatRatio, boolean inventoryFeed) {
            this(identity,current,capacity,reserve,infiniteReserve,mode,overheat,scoped,zoom,reloadStage,
                    reloadMillis,reloadProgress,heatRatio,inventoryFeed,TaczAddonLaser.Status.NONE);
        }
    }

    private static final TickReadouts<Heat> HEAT = new TickReadouts<>();

    private TaczPanelSource() {}

    static void reset() { HEAT.clear(); TaczAddonLaser.reset(); }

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
            if (!OptionalHosts.tacz()) return () -> null;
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
        return OptionalHosts.tacz() ? WeaponReadout.taczId(stack) : null;
    }

    /** 热量和武器卡共享当前枪械字段，每刻至多读取一次真实温度。 */
    public static Heat heat(LocalPlayer player, ItemStack stack) {
        var api = Thermal.INSTANCE;
        if (api == null || player == null) return null;
        return HEAT.read(player.level(), player, player.tickCount, stack, () -> {
            var weapon = WeaponReadout.taczWeapon(player, stack);
            if (weapon == null || weapon.data() == null) return null;
            try {
                float ratio = api.heatRatio(weapon.gun(), stack, weapon.data());
                return ratio < 0 ? null : new Heat(ratio, (boolean) api.overheat.invoke(weapon.gun(), stack));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        });
    }

    public static Reading read(LocalPlayer player, ItemStack stack, WeaponReadout.Ammo ammo, Identity cached) {
        var api = Api.INSTANCE;
        if (ammo == null || !ammo.gun() || !OptionalHosts.tacz()) return null;
        if (api == null) return basic(player,stack,ammo);
        try {
            var counters = ammo.nativeAmmo();
            var weapon = WeaponReadout.taczWeapon(player, stack);
            var actor = WeaponReadout.taczActor(player);
            if (weapon == null || weapon.data() == null
                    || counters != null && !counters.weapon().equals(weapon.id())) return null;
            if (actor == null) return basic(player,stack,ammo);
            var gun = weapon.gun();
            var data = weapon.data();
            var reloadData = api.reloadData.invoke(data);
            boolean infinite = (boolean) api.infinite.invoke(reloadData) || !(boolean) api.needsAmmo.invoke(actor.operator());
            var thermal = heat(player, stack);
            boolean heat = thermal != null && thermal.locked();
            float heatRatio = thermal == null ? -1 : thermal.ratio();
            Identity identity = cached;
            if (identity == null) {
                var display = (Optional<?>) api.display.invoke(null, stack);
                identity = api.identity(stack, gun, display.orElse(null));
            }
            String phase = null;
            long remaining = -1;
            float fraction = -1;
            if (ammo.reloading()) {
                var reload = actor.reload();
                if (reload != null && actor.phase() != null && !actor.phase().equals("NOT_RELOADING")) {
                    phase = actor.phase();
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
            return new Reading(identity, ammo.amount(), counters == null ? -1 : counters.capacity(),
                    counters == null ? -1 : counters.reserve(), infinite,
                    ammo.mode(), heat, ammo.scoped(), ammo.magnification(), phase, remaining, fraction, heatRatio, weapon.inventoryFeed(),TaczAddonLaser.read(player,stack));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return basic(player,stack,ammo);
        }
    }

    /** 独立保留宿主提供的基础信息，配件解析失败不会中断弹量绘制。 */
    private static Reading basic(LocalPlayer player, ItemStack stack, WeaponReadout.Ammo ammo) {
        var weapon = WeaponReadout.taczWeapon(player,stack);
        if (weapon == null) return null;
        var counts = ammo.nativeAmmo();
        var actor = WeaponReadout.taczActor(player);
        return new Reading(new Identity(stack.getHoverName(),null,List.of()),ammo.amount(),
                counts == null ? -1 : counts.capacity(),counts == null ? -1 : counts.reserve(),
                false,ammo.mode(),false,ammo.scoped(),ammo.magnification(),
                actor != null && actor.reloading() ? actor.phase() : null,-1,-1,-1,weapon.inventoryFeed(),TaczAddonLaser.read(player,stack));
    }

    /** 与配件及填装计时独立绑定，每种宿主只检查一次。 */
    private static final class Thermal {
        static final Thermal INSTANCE = bind();
        private final Method getHeatData, getHeatMax, getGunHeat, hasGunHeat, overheat;
        private Thermal() throws ReflectiveOperationException {
            var gunType = Api.type("api.item.IGun");
            getHeatData = Api.type("resource.pojo.data.gun.GunData").getMethod("getHeatData");
            getHeatMax = getHeatData.getReturnType().getMethod("getHeatMax");
            getGunHeat = gunType.getMethod("getHeatAmount", ItemStack.class);
            hasGunHeat = gunType.getMethod("hasHeatData", ItemStack.class);
            overheat = gunType.getMethod("isOverheatLocked", ItemStack.class);
        }
        private static Thermal bind() {
            if (!OptionalHosts.tacz()) return null;
            try { return new Thermal(); }
            catch (ReflectiveOperationException | LinkageError error) {
                com.mojang.logging.LogUtils.getLogger().warn("TaCZ heat API unavailable",error);
                return null;
            }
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

    }

    private static final class Api {
        static final Api INSTANCE = bind();
        private final Method display, reloadData, infinite, needsAmmo;
        private final Method countdown, feedType, feed, empty, tactical, script;
        private final Method hudTexture, attachmentId, attachmentIndex, attachmentName;
        private final Object[] types;

        private Api() throws ReflectiveOperationException {
            var gunType = type("api.item.IGun");
            var api = type("api.TimelessAPI");
            var playerApi = type("api.entity.IGunOperator");
            var gunData = type("resource.pojo.data.gun.GunData");
            var attachment = type("api.item.attachment.AttachmentType");
            attachmentId = gunType.getMethod("getAttachmentId", ItemStack.class, attachment);
            types = attachment.getEnumConstants();
            display = api.getMethod("getGunDisplay", ItemStack.class);
            reloadData = gunData.getMethod("getReloadData");
            script = gunData.getMethod("getScript");
            var reloadType = reloadData.getReturnType();
            infinite = reloadType.getMethod("isInfinite");
            feedType = reloadType.getMethod("getType");
            feed = reloadType.getMethod("getFeed");
            empty = feed.getReturnType().getMethod("getEmptyTime");
            tactical = feed.getReturnType().getMethod("getTacticalTime");
            needsAmmo = playerApi.getMethod("needCheckAmmo");
            countdown = playerApi.getMethod("getSynReloadState").getReturnType().getMethod("getCountDown");
            hudTexture = type("client.resource.GunDisplayInstance").getMethod("getHUDTexture");
            attachmentIndex = api.getMethod("getClientAttachmentIndex", ResourceLocation.class);
            attachmentName = type("client.resource.index.ClientAttachmentIndex").getMethod("getName");
        }

        private static Class<?> type(String path) throws ClassNotFoundException {
            return Class.forName("com.tacz.guns." + path, false, TaczPanelSource.class.getClassLoader());
        }

        private Identity identity(ItemStack stack, Object gun, Object display) {
            ResourceLocation icon = null;
            var attachments = new ArrayList<Component>(6);
            try {
                if (display != null && hudTexture.invoke(display) instanceof ResourceLocation location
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
            if (!OptionalHosts.tacz()) return null;
            try { return new Api(); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                com.mojang.logging.LogUtils.getLogger().warn("ARGlasses 无法绑定 TaCZ 1.2.0 武器面板接口", unavailable);
                return null;
            }
        }
    }
}
