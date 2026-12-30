/* AR Recon Bird | v0.15.0 | 主人召回模块
 * 职责：服务端召回任务，导航接近主人；不瞬移、不假装已经附着肩膀。
 * 修改：接近半径、目标刷新周期、超时及任务取消均集中于此。
 */
package dev.arglasses.reconbird.module.navigation;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.BirdModule;
import dev.arglasses.reconbird.module.core.OwnershipModule;
import dev.arglasses.reconbird.module.flight.FlightModule;
import dev.arglasses.reconbird.module.flight.FlightState;
import dev.arglasses.reconbird.module.interaction.ShoulderPerchModule;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** 召回使用真实世界坐标寻路，抵达后由肩部模块确认附着。 */
public final class OwnerRecallModule implements BirdModule {
    private static final double APPROACH_DISTANCE_SQUARED = 1.35 * 1.35;
    private static final double MAX_DISTANCE = 192.0;
    private static final int UPDATE_INTERVAL = 5;
    private static final int MAX_TICKS = 20 * 90;
    private boolean active;
    private ReconBirdEntity bird;
    private int elapsed;
    private Vec3 leg, lastOwner;
    private int checks;
    /** 只缓存已经扫过机身碰撞盒的短航段，主人移动或障碍变化会令它失效。 */
    private Vec3 approach(ReconBirdEntity bird,Vec3 goal){
        Vec3 here=bird.position();
        if(leg!=null&&checks-->0&&lastOwner.distanceToSqr(goal)<4&&here.distanceToSqr(leg)>2.56
                &&PatrolDetourPlanner.corridor(bird,here,leg)==PatrolDetourPlanner.Status.CLEAR)return leg;
        lastOwner=goal;checks=5;
        var end=here.distanceToSqr(goal)>1024?here.add(goal.subtract(here).normalize().scale(32)):goal;
        leg=PatrolDetourPlanner.plan(bird,here,end).waypoint();
        return leg;
    }
    private void waitHere(ReconBirdEntity bird){
        leg=null;
        bird.getBirdModules().require("navigation",NavigationModule.class).clearTarget();
        var flight=bird.getBirdModules().require("flight",FlightModule.class);
        if(flight.state()==FlightState.FLYING||flight.state()==FlightState.GLIDING)flight.requestState(FlightState.HOVERING);
    }
    private boolean empty(ReconBirdEntity bird){
        return bird.getBirdModules().require("energy",dev.arglasses.reconbird.module.power.EnergyModule.class).empty();
    }
    private int cooldown;
    private boolean arrived;
    @Override public String id() { return "owner_recall"; }
    /** 记录所属实体，用于恢复旧存档时清除原召回坐标。 */
    @Override public void onAttach(ReconBirdEntity bird) {
        this.bird = bird;
    }
    public boolean active() { return active; }
    public boolean arrived() { return arrived; }
    /** 指令层必须先校验玩家是主人。 */
    public boolean start(ReconBirdEntity bird) {
        if (empty(bird)||bird.level().isClientSide() || bird.getOwnerId() == null) return false;
        // 已停靠时不重复启动召回，避免导航与肩部位置约束互相覆盖。
        if (bird.getBirdModules().require("shoulder_perch", ShoulderPerchModule.class).isPerched()) return true;
        bird.getBirdModules().require("owner_follow", OwnerFollowModule.class).setEnabled(bird, false);
        bird.getBirdModules().require("patrol_return", PatrolReturnModule.class).stop(bird);
        leg=null;active = true; arrived = false; elapsed = 0; cooldown = 0;
        return true;
    }
    public void cancel(ReconBirdEntity bird) {
        if (active) bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
        active = false; arrived = false; elapsed = 0; cooldown = 0;
    }
    @Override public void serverTick(ReconBirdEntity bird) {
        if (!active) return;
        if (empty(bird)||++elapsed > MAX_TICKS || bird.getServer() == null) { cancel(bird); return; }
        UUID id = bird.getBirdModules().require("ownership", OwnershipModule.class).ownerId();
        ServerPlayer owner = id == null ? null : bird.getServer().getPlayerList().getPlayer(id);
        if (!BirdCommandService.availableOwner(owner, bird)
                || bird.distanceToSqr(owner) > MAX_DISTANCE * MAX_DISTANCE) { waitHere(bird);return; }

        ShoulderPerchModule perch = bird.getBirdModules().require("shoulder_perch", ShoulderPerchModule.class);
        Vec3 target = perch.approachPosition(bird, owner);
        FlightModule flight = bird.getBirdModules().require("flight", FlightModule.class);
        if (!bird.onGround() && bird.position().distanceToSqr(target) <= APPROACH_DISTANCE_SQUARED
                && perch.isAttachmentPathClear(bird, target)) {
            if (flight.state() == FlightState.FLYING || flight.state() == FlightState.GLIDING) {
                flight.requestState(FlightState.HOVERING);
            }
            // 真正附着成功才标记完成；失败时继续追踪。
            if (perch.attach(bird, owner)) {
                arrived = true;
                active = false;
                return;
            }
        }
        if (cooldown-- > 0) return;
        cooldown = UPDATE_INTERVAL;
        Vec3 next=approach(bird,target);
        if (next!=null&&flight.flyTo(bird,next)) {
            bird.getBirdModules().require("navigation", NavigationModule.class).markTransientTarget();
        } else {
            waitHere(bird);cooldown=12;
        }
    }
    @Override public void save(CompoundTag tag) {
        tag.putBoolean("Active", active);
        tag.putInt("RecallElapsed",elapsed);
        tag.putBoolean("Arrived", arrived);
    }
    @Override public void load(CompoundTag tag) {
        // 旧版本会同时保存召回标记和目标，先清理导航模块已加载的旧坐标。
        if (tag.getBoolean("Active") && bird != null) {
            bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
        }
        // 重连时只恢复意图，旧坐标不可信。首个有效逻辑帧重新检查主人与净空。
        active=tag.getBoolean("Active");elapsed=Math.clamp(tag.getInt("RecallElapsed"),0,MAX_TICKS);
        arrived=false;cooldown=0;leg=null;
    }
}
