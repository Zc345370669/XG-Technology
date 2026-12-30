package dev.arglasses.ui;

import dev.arglasses.client.optic.OpticHud;
import dev.arglasses.core.smart.SmartSettings;
import dev.arglasses.display.HudModule;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.storage.SmartInventory;
import dev.arglasses.vehicle.VehicleReading;
import java.util.ArrayDeque;
import java.util.HashMap;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import dev.arglasses.arsenal.client.ArsenalClient;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.BlockItem;
import net.neoforged.neoforge.network.PacketDistributor;

/** 从已同步的玩家、镜头与物品状态选择场景。场景仅影响临时画面。 */
public final class SmartCore {
    public enum Scene { EXPLORE, COMBAT, AIM, DRIVER, GUNNER, BUILD, WATER, EMERGENCY, IDLE }
    private static final ArrayDeque<Notice> MESSAGES=new ArrayDeque<>();
    public record Notice(String type,Component text,int priority,long time,int repeats) {}
    private static final HashMap<String,Long> RECENT=new HashMap<>();
    private static int direction;
    private static long directionUntil;
    private static Scene scene=Scene.EXPLORE,candidate=Scene.EXPLORE,locked;
    private static Object world,local;
    private static int policy=-1,still,healthAlert,toolAlert;
    private static boolean sensing;
    private static long changeAt,candidateSince,damageAt;
    private SmartCore() {}

    static Component key(String part,Object... args) {return Component.translatable("smart.arglasses."+part,args);}
    public static Scene scene() {return locked!=null && scene!=Scene.EMERGENCY?locked:scene;}
    public static void lock() {locked=locked==null?scene():null;}
    public static boolean locked() {return locked!=null;}

    public static void tick(Minecraft mc) {
        var player=mc.player;
        if(mc.level!=world || player!=local) {
            world=mc.level;local=player;policy=-1;still=healthAlert=toolAlert=0;
            candidate=scene=Scene.EXPLORE;locked=null;changeAt=candidateSince=damageAt=0;
            MESSAGES.clear();RECENT.clear();directionUntil=0;
        }
        if(player==null || mc.level==null || !player.isAlive()) return;
        int nextPolicy=SmartSettings.advanced()?(SmartSettings.PICKUP.get()?1:0)|(SmartSettings.REFILL.get()?2:0):0;
        if(nextPolicy!=policy && mc.getConnection()!=null) {
            policy=nextPolicy;
            PacketDistributor.sendToServer(new SmartInventory.Request(0,policy));
        }
        if(!Equipment.canEquip(Equipment.worn(player)) || !SmartSettings.active()) {
            if(sensing) {
                sensing=false;still=healthAlert=toolAlert=0;
                candidate=scene=Scene.EXPLORE;
                candidateSince=changeAt=damageAt=directionUntil=0;
            }
            return;
        }
        sensing=true;
        long now=Util.getMillis();
        if(player.hurtTime>0 && now-damageAt>700) damageAt=now;
        still=player.getDeltaMovement().horizontalDistanceSqr()<.0004 && !player.isUsingItem()?Math.min(1000,still+1):0;
        if(player.tickCount%SmartSettings.INTERVAL.get()!=0) return;
        float health=player.getHealth();
        if(health<=Math.min(6,player.getMaxHealth()*.3f)) {
            if(healthAlert==0) notice("health",key("low_health",Math.round(health)),4);
            healthAlert=1;
        } else if(health>8) healthAlert=0;
        var hand=player.getMainHandItem();
        int durability=hand.isDamageableItem()?hand.getMaxDamage()-hand.getDamageValue():Integer.MAX_VALUE;
        if(durability<=Math.max(1,hand.getMaxDamage()/12)) {
            if(toolAlert==0) notice("tool",key("durability",durability),3);
            toolAlert=1;
        } else toolAlert=0;
        if(SmartSettings.THREATS.get()) {
            if(player.isUnderWater() && player.getAirSupply()<=Math.min(50,player.getMaxAirSupply()/5))
                notice("oxygen",key("oxygen",Math.max(0,player.getAirSupply())),3);
            if(!player.onGround() && !player.isFallFlying() && !player.isPassenger() && !player.isInWater()
                    && player.fallDistance>=5 && player.getDeltaMovement().y<-.35)
                notice("fall",key("fall"),2);
            if(SmartSettings.advanced() && mc.crosshairPickEntity instanceof Mob mob
                    && mob.getTarget()==player && mob.distanceToSqr(player)<24*24 && player.hasLineOfSight(mob)) {
                notice("visible_threat",key("threat",mob.getDisplayName()),2);
                pointToward(player,mob.position(),now);
            }
            var bird=dev.arglasses.reconbird.client.BirdCameraView.ownedBird(mc);
            if(bird!=null) {
                int energy=bird.telemetryEnergy();
                if(energy>=0 && energy<=15) notice("bird_energy",key("bird_energy",energy),2);
                double range=dev.arglasses.core.smart.PlayerTech.communications(player);
                if(player.distanceToSqr(bird)>range*range*.88*.88) notice("bird_range",key("bird_range"),2);
            }
        }
        if(!SmartSettings.SCENES.get()) {scene=Scene.EXPLORE;return;}
        var riding=VehicleHud.riding(mc);
        var optic=OpticHud.view(mc);
        Scene sensed=healthAlert>0?Scene.EMERGENCY:player.isUnderWater()?Scene.WATER:
                riding!=null&&riding.role()==VehicleReading.Role.GUNNER?Scene.GUNNER:
                player.getVehicle()!=null?Scene.DRIVER:optic.mode()!=dev.arglasses.client.optic.OpticPolicy.Mode.NORMAL?Scene.AIM:
                damageAt>0&&now-damageAt<3900 || ClientEvents.display().combat(now)?Scene.COMBAT:
                hand.getItem() instanceof BlockItem?Scene.BUILD:still>=70?Scene.IDLE:Scene.EXPLORE;
        if(sensed!=candidate) {candidate=sensed;candidateSince=now;}
        if(scene!=candidate&&(sensed==Scene.EMERGENCY||now-candidateSince>=330&&now-changeAt>=750)) {
            scene=candidate;changeAt=now;
        }
    }

    private static void pointToward(net.minecraft.world.entity.player.Player player,Vec3 target,long now) {
        Vec3 offset=target.subtract(player.position());
        double yaw=Math.toDegrees(Math.atan2(-offset.x,offset.z));
        double angle=net.minecraft.util.Mth.wrapDegrees(yaw-player.getYRot());
        direction=Math.abs(angle)<18?0:angle<0?-1:1;
        directionUntil=now+1800;
    }

    public static void ammoWarning(int rounds,int capacity,boolean infinite) {
        if(SmartSettings.THREATS.get() && !infinite && rounds>=0 && capacity>0 && rounds<=Math.max(1,capacity/10))
            notice("ammo",key("low_ammo",rounds),rounds==0?3:2);
    }

    public static float visibility(HudModule module) {
        if(!SmartSettings.active() || !SmartSettings.AUTO_HUD.get() || module.steady() || module.primaryCombat()) return 1;
        var active=scene();
        if(module==HudModule.WARNING || module==HudModule.HEALTH || module==HudModule.HOTBAR) return 1;
        return (active==Scene.IDLE&&(module==HudModule.XP||module==HudModule.NAVIGATION||module==HudModule.SCANNER)
                || (active==Scene.COMBAT||active==Scene.AIM||active==Scene.EMERGENCY)&&module==HudModule.XP)?.58f:1f;
    }

    public static void notice(String type,Component text,int priority) {
        if(!SmartSettings.active()||!SmartSettings.NOTICES.get()) return;
        long now=Util.getMillis();
        if(now-RECENT.getOrDefault(type,-6001L)<=4500) return;
        if(RECENT.size()>128) RECENT.entrySet().removeIf(entry->now-entry.getValue()>30_000);
        if(RECENT.size()>256) RECENT.clear();
        RECENT.put(type,now);
        var newest=MESSAGES.peekLast();
        int repeats=1;
        if(newest!=null && newest.type.equals(type) && now-newest.time<=15_000) {
            repeats=newest.repeats+1;
            MESSAGES.removeLast();
        }
        MESSAGES.addLast(new Notice(type,text.copy(),priority,now,repeats));
        while(MESSAGES.size()>SmartSettings.HISTORY.get()) MESSAGES.removeFirst();
    }

    public static List<Notice> history() {return List.copyOf(MESSAGES.reversed());}
    public static void clearOrdinary() {MESSAGES.removeIf(item -> item.priority<3);}

    public static int color(int priority) {
        return switch(priority) {case 4 -> 0xffff6565;case 3 -> 0xffffa159;case 2 -> 0xffefd370;case 1 -> 0xffedf7fa;default -> 0xff87e6fb;};
    }

    public static void draw(GuiGraphics g,Minecraft mc) {
        if(!sensing || !SmartSettings.NOTICES.get() || !SmartSettings.POPUP.get() || mc.screen!=null || MESSAGES.isEmpty()) return;
        long now=Util.getMillis();
        Notice current=null;
        for(var message:MESSAGES.reversed()) {
            if(now-message.time>4200) break;
            if(current==null || message.priority>current.priority) current=message;
        }
        if(current==null) return;
        int available=Math.min(200,g.guiWidth()/3);
        // 武装进度占用顶部一行，选区时还会列出坐标。先让出这两行，再处理外部 HUD 避让。
        int x=g.guiWidth()/2,y=18;
        if (!ArsenalClient.status().getString().isEmpty()) {
            y = ArsenalClient.selecting() && ArsenalClient.preview()!=null ? 47 : 34;
        }
        String marker=current.type.equals("visible_threat") && now<directionUntil
                ?(direction<0?"←  ":direction>0?"→  ":"↑  "):"";
        String text=mc.font.plainSubstrByWidth(marker+current.text.getString(),available);
        var box=new dev.arglasses.display.HudSpace.Rectangle(x,y+4,Math.max(8,mc.font.width(text)/2f),8);
        var turn=ClientEvents.avoidExternal("notification",g,box,current.priority>=3);
        g.drawCenteredString(mc.font,text,x+Math.round(turn.x()),y+Math.round(turn.y()),color(current.priority));
    }

    static String sceneKey(Scene current) {return "scene."+current.name().toLowerCase(Locale.ROOT);}
}
