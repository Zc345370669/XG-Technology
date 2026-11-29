package dev.arglasses.ui;

import com.mojang.logging.LogUtils;
import dev.arglasses.display.AmmoMotion;
import dev.arglasses.display.TaczFeedback;
import dev.arglasses.display.TaczPanelSource;
import dev.arglasses.display.WeaponHudMotion;
import dev.arglasses.display.TaczPanelSource.Reading;
import dev.arglasses.display.WeaponPanelOptions;
import dev.arglasses.display.WeaponPanelOptions.Aim;
import dev.arglasses.display.WeaponPanelOptions.Field;
import dev.arglasses.display.WeaponPanelPolicy;
import dev.arglasses.display.WeaponReadout;
import dev.arglasses.compat.PipCapture;
import dev.arglasses.projection.ProjectionSettings.Feature;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.Mth;

/** 记录真实 TaCZ 枪械状态，并协调武器信息、准星弹量、热量和击杀显示接管。 */
final class TaczAmmoHud {
    static final ResourceLocation LAYER = ResourceLocation.fromNamespaceAndPath("tacz","tac_gun_hud_overlay");
    static final ResourceLocation HEAT_LAYER = ResourceLocation.fromNamespaceAndPath("tacz", "tac_heat_bar");
    static final ResourceLocation KILL_LAYER = ResourceLocation.fromNamespaceAndPath("tacz", "tac_kill_amount_overlay");
    private static final WeaponHudMotion MOTION = new WeaponHudMotion();
    private static final AmmoMotion ROUNDS = new AmmoMotion();
    private static Reading stowedWeapon;
    private static GuiGraphics panelGraphics;
    private static boolean drewKills;
    private static float swayX, swayY, lastYaw, lastPitch;
    private static final boolean PROFILE = Boolean.getBoolean("arglasses.weaponProfile");
    private static Reading sampled;
    private static ResourceLocation weapon;
    private static ItemStack stack = ItemStack.EMPTY;
    private static int slot = -1;
    private static long flashed, renderNanos;
    private static int measuredFrames;
    private static boolean reportedFault, wasReloading;
    private static String diagnostic;

    private TaczAmmoHud() {}

    static void reset() {
        sampled = stowedWeapon = null;
        panelGraphics = null;
        drewKills = false;
        swayX = swayY = 0;
        weapon = null;
        stack = ItemStack.EMPTY;
        slot = -1;
        flashed = 0;
        ROUNDS.reset();
        wasReloading = false;
    }

    static void beginFrame() {
        panelGraphics = null;
        drewKills = false;
    }

    static void fire() {
        flashed = Util.getMillis();
        MOTION.fire(flashed);
    }

    private static void setDown(long now) {
        if (sampled != null && stowedWeapon == null) {
            stowedWeapon = sampled;
            MOTION.stow(now);
        }
        sampled = null;
        stack = ItemStack.EMPTY;
        weapon = null;
        slot = -1;
        wasReloading = false;
        ROUNDS.reset();
    }

    static void sample(Minecraft mc, WeaponReadout.Ammo ammo) {
        var player = mc.player;
        if (player == null) {
            reset();
            return;
        }
        long now = Util.getMillis();
        if (ammo == null || ammo.nativeAmmo() == null) {
            if (TaczPanelSource.weaponId(player.getMainHandItem()) == null) setDown(now);
            else reset();
            return;
        }
        var held = player.getMainHandItem();
        var id = ammo.nativeAmmo().weapon();
        if (id == null) {
            reset();
            return;
        }
        int selected = player.getInventory().selected;
        boolean changed = selected != slot || stack.getItem() != held.getItem() || !id.equals(weapon) || sampled == null;
        var identity = changed || player.tickCount % 8 == 0 ? null : sampled.identity();
        var current = TaczPanelSource.read(player, held, ammo, identity);
        if (current == null) {
            reset();
            return;
        }
        if (changed) {
            flashed = 0;
            ROUNDS.reset();
            stowedWeapon = null;
            MOTION.equip(now);
            lastYaw = player.getYRot();
            lastPitch = player.getXRot();
            swayX = swayY = 0;
        } else {
            if (!java.util.Objects.equals(current.mode(), sampled.mode())) MOTION.changeMode(now);
            if (!wasReloading && !ammo.reloading() && ammo.cooldown() && current.current() < sampled.current()
                    && now - flashed > 100) fire();
            swayX = Mth.lerp(.42f, swayX, Math.clamp(Mth.wrapDegrees(lastYaw - player.getYRot()) * .28f, -9, 9));
            swayY = Mth.lerp(.42f, swayY, Math.clamp((lastPitch - player.getXRot()) * .33f, -7, 7));
        }
        lastYaw = player.getYRot();
        lastPitch = player.getXRot();
        boolean reloading = current.reloadStage() != null;
        if (reloading) {
            if (changed || !wasReloading) MOTION.beginReload(now);
        } else if (!changed && wasReloading) {
            MOTION.endReload(now);
        }
        ROUNDS.observe(current.current(), current.inventoryFeed() ? 0 : current.capacity(), reloading,
                ammo.cooldown() || flashed > 0 && now - flashed < 300, now);
        sampled = current;
        wasReloading = reloading;
        weapon = id;
        stack = held;
        slot = selected;
    }

    static boolean active(Minecraft mc) {
        return mc.player != null && mc.player.getVehicle() == null && mc.screen == null
                && ClientEvents.visible() && !mc.options.hideGui
                && !mc.isPaused() && ClientEvents.mainHudFrame(mc) && PipCapture.pass() == PipCapture.Pass.WORLD
                && !dev.arglasses.compat.Compatibility.phoneActive(mc) && ClientEvents.allows(Feature.AMMO)
                && ClientEvents.componentVisible(LayoutSettings.Element.AMMO)
                && ClientEvents.projection().ammoNumbers
                && ClientEvents.projection().takeover.enabled(dev.arglasses.vehicle.TakeoverSettings.Toggle.TACZ)
                && ClientEvents.projection().takeover.enabled(dev.arglasses.vehicle.TakeoverSettings.Toggle.NUMBERS);
    }

    /** NeoForge 只在此方法已经提交可见数字之后取消当前 TaCZ 信息层。 */
    static boolean renderReplacement(GuiGraphics g, Minecraft mc, boolean hostCanceled) {
        var state = sampled;
        if (state == null || !active(mc) || hostCanceled) {
            if (PROFILE && mc.player != null && net.minecraft.core.registries.BuiltInRegistries.ITEM
                    .getKey(mc.player.getMainHandItem().getItem()).getNamespace().equals("tacz")) {
                var ammo = ClientEvents.display().ammo();
                diagnose(hostCanceled ? "host-canceled" : !active(mc) ? "disabled"
                        : ammo == null ? "ammo-unavailable" : ammo.nativeAmmo() == null
                        ? "counters-unavailable" : "reading-unavailable");
            }
            return false;
        }
        var options = ClientEvents.projection().weapon;
        boolean sameStack = slot == mc.player.getInventory().selected && stack == mc.player.getMainHandItem()
                && TaczPanelSource.stillHeld(stack, weapon);
        if (state.scoped() && options.aim == Aim.HOST) return false;
        if (!WeaponPanelPolicy.canReplaceCount(sameStack, hostCanceled, options.fields.contains(Field.AMMO),
                state.current(), state.capacity(), state.inventoryFeed())) {
            diagnose(!sameStack ? "changed-stack" : "options-or-readings");
            return false;
        }
        long start = PROFILE ? System.nanoTime() : 0;
        boolean drawn = WeaponPanelPolicy.commit(() -> {
            try {
                var style = ClientEvents.layout().get(LayoutSettings.Element.AMMO);
                long now = Util.getMillis();
                float scale = state.scoped() && options.aim == Aim.SHRINK ? .84f : 1;
                float alpha = state.scoped() && options.aim == Aim.FADE ? .68f : 1;
                String reserve = !options.fields.contains(Field.RESERVE) ? null
                        : state.infiniteReserve() ? "∞" : state.reserve() >= 0 ? Integer.toString(state.reserve()) : null;
                if (!StackedAmmoHud.draw(g, style, ROUNDS, now, state.current(), state.inventoryFeed() ? 0 : state.capacity(),
                        scale, alpha, options.fields.contains(Field.WARNING), null, reserve)) return false;
                drawPanel(g, options, state, now);
                return true;
            } catch (RuntimeException | LinkageError problem) {
                if (!reportedFault) {
                    reportedFault = true;
                    LogUtils.getLogger().warn("ARGlasses 武器面板绘制失败，保留当前帧 TaCZ 信息层", problem);
                }
                throw problem;
            }
        });
        diagnose(drawn ? "committed" : "placement");
        if (drawn && PROFILE) {
            renderNanos += System.nanoTime() - start;
            if (++measuredFrames == 120) {
                LogUtils.getLogger().info("AR 武器面板 CPU 提交均值 {} ms，PiP 装载={}，ADS={}，几何={}",
                        renderNanos / 120_000_000d, dev.arglasses.scan.OpticScan.pipInstalled(), state.scoped(),
                        ClientEvents.projection().geometry);
                measuredFrames = 0;
                renderNanos = 0;
            }
        }
        return drawn;
    }

    private static void drawPanel(GuiGraphics g, WeaponPanelOptions options, Reading state, long now) {
        var style = ClientEvents.layout().get(LayoutSettings.Element.WEAPON_PANEL);
        float strength = strength(style);
        var frame = MOTION.frame(now, options.speed, strength);
        int kills = TaczFeedback.streak(now);
        if (!options.expanded) {
            if (kills > 0 && style.visible() && style.opacity() >= .5f && g.guiWidth() >= 180) {
                g.drawString(Minecraft.getInstance().font, Component.translatable("weapon.arglasses.kills", kills),
                        8, g.guiHeight() - 62, style.argb(.85f, 0xf9cf8d), true);
                panelGraphics = g;
                drewKills = true;
            }
            return;
        }
        if (WeaponInfoPanel.draw(g, style, state, options, frame, -1, kills, swayX * strength, swayY * strength)) {
            panelGraphics = g;
            drewKills = kills > 0;
            ClientEvents.TAKEOVER.report(WeaponVehicleHudTakeoverManager.Element.WEAPON_STATUS,
                    WeaponVehicleHudTakeoverManager.Source.TACZ_INFORMATION,
                    WeaponVehicleHudTakeoverManager.Status.ACTIVE, WeaponVehicleHudTakeoverManager.Reason.REPLACED);
            if (state.reloadStage() != null && options.fields.contains(Field.RELOAD)) {
                ClientEvents.TAKEOVER.report(WeaponVehicleHudTakeoverManager.Element.RELOAD_STATUS,
                        WeaponVehicleHudTakeoverManager.Source.TACZ_INFORMATION,
                        WeaponVehicleHudTakeoverManager.Status.ACTIVE, WeaponVehicleHudTakeoverManager.Reason.REPLACED);
            }
        }
    }

    static boolean replacedKills(GuiGraphics g) { return panelGraphics == g && drewKills; }

    /** 热量等物品组件可在两次客户端 tick 之间同步，接管前补读当前手持栈。 */
    static boolean prepareCurrentGun(Minecraft mc) {
        var player = mc.player;
        if (player == null) return false;
        var held = player.getMainHandItem();
        if (stack != held || slot != player.getInventory().selected) {
            if (sampled == null && TaczPanelSource.weaponId(held) == null) return false;
            var ammo = WeaponReadout.tacz().read(player, held).orElse(null);
            sample(mc, ammo);
            if (PROFILE && sampled == null && TaczPanelSource.weaponId(held) != null) {
                diagnose(ammo == null ? "ammo-unavailable" : ammo.nativeAmmo() == null
                        ? "counters-unavailable" : "reading-unavailable");
            }
        }
        return hasCurrentGun(mc);
    }

    static boolean hasCurrentGun(Minecraft mc) {
        return sampled != null && mc.player != null && stack == mc.player.getMainHandItem() && weapon != null;
    }

    static void drawStow(GuiGraphics g, Minecraft mc) {
        if (!active(mc) || !ClientEvents.projection().weapon.expanded || stowedWeapon == null || hasCurrentGun(mc)) return;
        long now = Util.getMillis();
        if (MOTION.stowed(now)) {
            stowedWeapon = null;
            return;
        }
        var style = ClientEvents.layout().get(LayoutSettings.Element.WEAPON_PANEL);
        var options = ClientEvents.projection().weapon;
        var frame = MOTION.frame(now, options.speed, strength(style));
        WeaponInfoPanel.draw(g, style, stowedWeapon, options, frame, -1, 0, 0, 0);
    }

    private static float strength(LayoutSettings.Transform style) {
        var p = ClientEvents.projection();
        return style.animated() && p.ammoAnimation && p.effect(dev.arglasses.projection.ProjectionSettings.Effect.TRANSITION)
                ? Math.clamp(p.motionProfile.multiplier * style.animationStrength(), 0, 1.6f) : 0;
    }

    private static void diagnose(String status) {
        if (PROFILE && !status.equals(diagnostic)) {
            diagnostic = status;
            LogUtils.getLogger().info("AR TaCZ HUD: {}", status);
        }
    }

    static void preview(GuiGraphics g, LayoutSettings.Transform style, WeaponPanelOptions options, int scene, long since) {
        long t = since <= 0 ? 620 : Math.max(0, Util.getMillis() - since);
        var motion = new WeaponHudMotion();
        motion.equip(0);
        if (scene == 1) motion.fire(t - t % 160);
        if (scene == 2) motion.beginReload(0);
        if (scene == 6) motion.changeMode(0);
        if (scene == 7) { motion.equip(-620); motion.stow(0); }
        int rounds = switch (scene) { case 2 -> 11; case 3 -> 3; case 4 -> 0; default -> 25; };
        var name = Component.translatable(scene == 6 ? "weapon.arglasses.demo_second" : "weapon.arglasses.demo_first");
        var sample = new Reading(new TaczPanelSource.Identity(name, null, List.of(Component.translatable("weapon.arglasses.demo_optic"))),
                rounds, 30, 120, false, scene == 6 ? "SEMI" : "AUTO", false, scene == 5, 2.5f,
                scene == 2 ? "TACTICAL_RELOAD_FEEDING" : null, scene == 2 ? Math.max(0, 1600 - t % 1600) : -1,
                scene == 2 ? (t % 1600) / 1600f : -1, scene == 4 ? .8f : -1, false);
        var frame = motion.frame(t, options.speed, style.animated() ? style.animationStrength() : 0);
        WeaponInfoPanel.preview(g, style, sample, options, frame);
    }
}
