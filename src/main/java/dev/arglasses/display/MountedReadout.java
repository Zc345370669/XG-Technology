package dev.arglasses.display;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import dev.arglasses.vehicle.SuperbVehicleAdapter;

/** 仅显示当前本地驾驶/占座的已同步载具数据。原生武器 HUD 不由仪表代替。 */
public final class MountedReadout {
    public record Reading(String source,String weapon,boolean pilot,double speed,double altitude,float yaw,float pitch,Float roll) {}
    private static Entity observed, viewer;
    private static int tick=Integer.MIN_VALUE;
    private static Reading current;

    private MountedReadout() {}

    public static Reading read(Minecraft client) {
        var player=client.player;
        Entity mount=player==null?null:player.getVehicle();
        var entity=mount!=null?mount:player;
        if (entity==null || mount==null && !player.isFallFlying()) {
            clear();
            return null;
        }
        if (entity!=observed || player!=viewer || player.tickCount!=tick) {
            observed=entity;
            viewer=player;
            tick=player.tickCount;
            if (mount==null) current=telemetry(player,"Minecraft / Elytra",null,true,null);
            else if (BuiltInRegistries.ENTITY_TYPE.getKey(mount.getType()).getNamespace().equals("doggiesnewvehicle"))
                current=null; // DNV 单独保留原装仪表，不假定由 SBW 的座位约定控制。
            else if (BuiltInRegistries.ENTITY_TYPE.getKey(mount.getType()).getNamespace().equals("superbwarfare")) {
                var aircraft = SuperbVehicleAdapter.aircraft(player, mount);
                current = aircraft == null ? null : telemetry(mount, "Superb Warfare",
                        aircraft.weapon(), mount.getControllingPassenger() == player, aircraft.roll());
            } else current = null;
        }
        return current;
    }

    public static void clear() {
        observed=viewer=null;
        current=null;
        tick=Integer.MIN_VALUE;
    }

    private static Reading telemetry(Entity entity,String source,String weapon,boolean pilot,Float roll) {
        double speed=entity.getDeltaMovement().length()*20;
        float yaw=(entity.getYRot()%360+360)%360, pitch=-entity.getXRot();
        if (!Double.isFinite(speed)||!Double.isFinite(entity.getY())||!Float.isFinite(yaw)||!Float.isFinite(pitch)) return null;
        return new Reading(source,weapon,pilot,speed,entity.getY(),yaw,pitch,roll);
    }

    public static String superbStatus() {
        return SuperbVehicleAdapter.available() ? "public-read-only" : "unavailable";
    }
}
