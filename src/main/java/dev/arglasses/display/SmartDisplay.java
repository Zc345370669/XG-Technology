package dev.arglasses.display;

import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.ProjectionSettings.Feature;
import java.util.EnumMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * 【模块关系】游戏状态 / 输入 / 战斗事件 -> 智能显示 -> HUD 动画
 * 战斗只由实际命中、受击等事件触发；退战 4.5 秒后由渲染弹簧恢复布局。
 */
public final class SmartDisplay {
    private final EnumMap<Feature, Visibility> states = new EnumMap<>(Feature.class);
    private long combatUntil;
    private BlockPos waypoint;
    private WeaponReadout.Ammo ammo;
    private boolean manual;
    private static final Component FIRE = alert("fire"), COLD = alert("cold"), AIR = alert("air"),
            HEALTH = alert("health"), AMMO = alert("ammo");
    private static Component alert(String key) { return Component.translatable("hud.arglasses.warning_" + key); }

    public SmartDisplay() { for (var feature : Feature.values()) states.put(feature, new Visibility()); }

    public boolean show(ProjectionSettings settings, Feature feature, boolean ready, boolean trigger, long now) {
        return settings.enabled.contains(feature) && states.get(feature).update(settings.display.mode(feature), ready, trigger, manual, now);
    }

    public void markCombat(long now) { combatUntil = now + 4500; }
    public boolean combat(long now) { return now < combatUntil; }
    public void toggleDetails() { manual = !manual; }
    public WeaponReadout.Ammo ammo() { return ammo; }
    public BlockPos waypoint() { return waypoint; }
    public void setWaypoint(BlockPos position) { waypoint = position; }

    public void reset() {
        states.values().forEach(Visibility::reset);
        combatUntil = 0;
        ammo = null;
        manual = false;
        waypoint = null;
    }

    public void tick(Minecraft mc, boolean trackAmmo) {
        ammo = trackAmmo && mc.player != null ? WeaponReadout.read(mc.player) : null;
    }

    /** N 键设置准星指向的方块，瞄准空处时清除标记。标记只用于当前世界/维度。 */
    public void markWaypoint(Minecraft mc) {
        waypoint = mc.hitResult instanceof BlockHitResult block && block.getType() == HitResult.Type.BLOCK
                ? block.getBlockPos().immutable() : null;
        mc.player.displayClientMessage(Component.translatable(waypoint == null
                ? "hud.arglasses.waypoint_cleared" : "hud.arglasses.waypoint_set"), true);
    }

    /** 并发警告按危险程度排序，同屏最多三条，返回可重用的输出缓冲。 */
    public void warnings(Minecraft mc, List<Component> result) {
        result.clear();
        var p = mc.player;
        if (p.isOnFire()) result.add(FIRE);
        if (p.getAirSupply() < p.getMaxAirSupply() / 3) result.add(AIR);
        if (p.getHealth() < p.getMaxHealth() * .25f) result.add(HEALTH);
        if (result.size() < 3 && p.getTicksFrozen() >= p.getTicksRequiredToFreeze() / 2) result.add(COLD);
        if (result.size() < 3 && ammo != null && ammo.low()) result.add(AMMO);
    }

    public Component warning(Minecraft mc) {
        var values = new ArrayList<Component>(3);
        warnings(mc, values);
        return values.isEmpty() ? null : values.getFirst();
    }
}
