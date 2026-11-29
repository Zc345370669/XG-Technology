package dev.arglasses.display;

import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.ModList;

/** 仅显示当前本地驾驶/占座的已同步载具数据。原生武器 HUD 不由仪表代替。 */
public final class MountedReadout {
    public record Reading(String source,String weapon,boolean pilot,double speed,double altitude,float yaw,float pitch,Float roll) {}
    private static Entity observed;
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
        if (entity!=observed || player.tickCount!=tick) {
            observed=entity;
            tick=player.tickCount;
            if (mount==null) current=telemetry(player,"Minecraft / Elytra",null,true,null);
            else if (BuiltInRegistries.ENTITY_TYPE.getKey(mount.getType()).getNamespace().equals("doggiesnewvehicle"))
                current=null; // DNV 单独保留原装仪表，不假定由 SBW 的座位约定控制。
            else current=Superb.read(player,mount);
        }
        return current;
    }

    public static void clear() { observed=null;current=null;tick=Integer.MIN_VALUE; }

    private static Reading telemetry(Entity entity,String source,String weapon,boolean pilot,Float roll) {
        double speed=entity.getDeltaMovement().length()*20;
        float yaw=(entity.getYRot()%360+360)%360, pitch=-entity.getXRot();
        if (!Double.isFinite(speed)||!Double.isFinite(entity.getY())||!Float.isFinite(yaw)||!Float.isFinite(pitch)) return null;
        return new Reading(source,weapon,pilot,speed,entity.getY(),yaw,pitch,roll);
    }

    public static String superbStatus() { return Superb.ACCESS==null?"unavailable":"public-read-only"; }

    private static final class Superb {
        private record Access(Class<?> vehicle,Method type,Method seat,Method weapon,Method roll) {}
        private static final Access ACCESS=verify();

        private static Reading read(Entity player,Entity mount) {
            if(ACCESS==null || !ACCESS.vehicle.isInstance(mount)
                    || !BuiltInRegistries.ENTITY_TYPE.getKey(mount.getType()).getNamespace().equals("superbwarfare")) return null;
            try {
                int seat=(int)ACCESS.seat.invoke(mount,player);
                if(seat<0) return null;
                String type=((Enum<?>)ACCESS.type.invoke(mount)).name();
                if(!type.equals("AIRPLANE")&&!type.equals("HELICOPTER")&&!type.equals("AIRSHIP")&&!type.equals("DRONE"))return null;
                String weapon=(String)ACCESS.weapon.invoke(mount,seat);
                float roll=(float)ACCESS.roll.invoke(mount);
                return telemetry(mount,"Superb Warfare",weapon,mount.getControllingPassenger()==player,
                        Float.isFinite(roll)?roll:null);
            } catch(ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                return null;
            }
        }

        private static Access verify() {
            var info=ModList.get().getModContainerById("superbwarfare");
            if(info.isEmpty() || !info.get().getModInfo().getVersion().toString().equals("0.8.9.2"))return null;
            try {
                var c=Class.forName("com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity",false,
                        MountedReadout.class.getClassLoader());
                return new Access(c,c.getMethod("getVehicleType"),c.getMethod("getSeatIndex",Entity.class),
                        c.getMethod("getGunName",int.class),c.getMethod("getRoll"));
            } catch(ReflectiveOperationException | LinkageError ignored){return null;}
        }
    }
}
