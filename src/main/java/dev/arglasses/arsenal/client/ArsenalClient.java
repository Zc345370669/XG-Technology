package dev.arglasses.arsenal.client;

import dev.arglasses.ARGlasses;
import dev.arglasses.arsenal.ArsenalNetwork;
import dev.arglasses.arsenal.ArsenalNetwork.Action;
import dev.arglasses.arsenal.ArsenalNetwork.Source;
import dev.arglasses.arsenal.ArsenalNetwork.State;
import dev.arglasses.arsenal.ArsenalPlan;
import dev.arglasses.client.camera.ReconWindow;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.reconbird.client.HologramMapScreen;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.ui.window.HologramChrome;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import net.minecraft.sounds.SoundSource;
import dev.arglasses.arsenal.ArsenalConfig;
import java.util.UUID;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.lwjgl.glfw.GLFW;

/** 本地选择和快照。服务端回复前保持等待显示，客户端不创建伤害或弹丸。 */
@EventBusSubscriber(modid=ARGlasses.ID,value=Dist.CLIENT)
public final class ArsenalClient {
    private static final KeyMapping KEY = new KeyMapping("arsenal.arglasses.key", KeyConflictContext.UNIVERSAL,
            com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_K,"key.categories.arglasses");
    private static final Map<UUID,Snapshot> MISSIONS=new LinkedHashMap<>();
    private static final HologramChrome.Feedback NOTICE=new HologramChrome.Feedback();
    private static final Map<UUID,Long> CUES=new HashMap<>();
    private static ClientLevel world;
    private static boolean selecting,waiting;
    private static int debugNativeVolleys;
    private static long sentAt;
    private static BlockPos target;
    static void qaArea(){radius=Integer.getInteger("xg.qaRadius",30);}
    private static int radius=8, bird=-1;
    private static Source source=Source.WORLD;
    private static ArsenalPlan.Formation formation=ArsenalPlan.Formation.MIXED;

    public record Snapshot(State state,long tick) {
        public double age(double partial) { return state.age()+Math.max(0,tickNow()-tick)+partial; }
    }

    private ArsenalClient() {}

    @EventBusSubscriber(modid=ARGlasses.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static final class ModEvents {
        @SubscribeEvent public static void keys(RegisterKeyMappingsEvent event) {
            event.register(KEY);
            ArsenalNetwork.bindClient(ArsenalClient::accept);
            ArsenalNetwork.bindClientAim(ArsenalRenderer::aim);
            ArsenalNetwork.bindClientFire(fire->{
                if (Boolean.getBoolean("arglasses.arsenalFieldQa")) debugNativeVolleys++;
                ArsenalRenderer.fire(fire);
            });
        }
    }

    public static Component text(String key,Object... args) {
        return Component.translatable("arsenal.arglasses."+key,args);
    }

    private static long tickNow() {
        var level=Minecraft.getInstance().level;
        return level==null?0:level.getGameTime();
    }

    private static boolean canSend(Minecraft mc) {
        return mc.player!=null && !mc.player.isSpectator() && Equipment.canEquip(Equipment.worn(mc.player))
                && mc.getConnection()!=null && NetworkRegistry.hasChannel(mc.getConnection(),ArsenalNetwork.Request.TYPE.id());
    }

    private static void switchWorld(ClientLevel next){
        ArsenalRenderer.clear();TaczProjectionModels.invalidate();SuperbProjectionModels.invalidate();
        AreaFilm.reset();world=next;MISSIONS.clear();CUES.clear();selecting=false;waiting=false;target=null;
        bird=-1;sentAt=0;source=Source.WORLD;NOTICE.clear();
    }

    @SubscribeEvent
    public static void logout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event){
        switchWorld(null);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        if (world!=mc.level) switchWorld(mc.level);
        if (world==null || mc.player==null) return;
        MISSIONS.values().removeIf(frame->tickNow()-frame.tick()>65);
        CUES.keySet().retainAll(MISSIONS.keySet());
        sounds(mc);
        if (waiting && Util.getMillis()-sentAt>3000) { waiting=false;notice("timeout"); }
        if (selecting && !canSend(mc)) cancelSelection();
        boolean supported=mc.screen==null || mc.screen instanceof HologramMapScreen || ReconWindow.arsenalPointer(mc.screen);
        if (!supported && selecting) cancelSelection();
        while (KEY.consumeClick()) if (supported) {
            if (selecting) submit();
            else if (own()!=null && !Screen.hasShiftDown()) cancelMission();
            else if (!waiting) begin(mc.screen instanceof HologramMapScreen?Source.MAP:Source.WORLD);
        }
        if (selecting && mc.screen==null && source!=Source.MAP) {
            var cam=mc.gameRenderer.getMainCamera();
            var direction=cam.getLookVector();
            var origin=mc.getCameraEntity()==mc.player?mc.player.getEyePosition():cam.getPosition();
            var end=origin.add(new Vec3(direction).scale(ArsenalConfig.range(mc.getCameraEntity() instanceof ReconBirdEntity ? Source.BIRD : Source.WORLD)-.5));
            var hit=mc.level.clip(new ClipContext(origin,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,mc.player));
            target=hit.getType()==HitResult.Type.BLOCK?hit.getBlockPos():null;
            if (mc.getCameraEntity() instanceof ReconBirdEntity recon) {
                source=Source.BIRD;bird=recon.getId();
            } else { source=Source.WORLD;bird=-1; }
        }
    }

    private static final java.util.List<net.minecraft.sounds.SoundEvent> WARP_CUES=java.util.stream.Stream
            .of("fold_in","signal_lock","fold_out","breach","jet","servo","rotor","seal")
            .map(name->net.minecraft.sounds.SoundEvent.createVariableRangeEvent(ARGlasses.id("arsenal."+name))).toList();

    private static void sounds(Minecraft mc) {
        double volume=ArsenalConfig.VOLUME.get();
        if (volume<=0) return;
        int cuesPlayed=0;
        for (var snapshot:MISSIONS.values()) {
            var state=snapshot.state();
            var center=Vec3.atCenterOf(state.center());
            if (mc.player.distanceToSqr(center)>68*68) continue;
            long played=CUES.getOrDefault(state.id(),0L);
            double age=snapshot.age(0);
            for (int i=0;i<state.units().size();i++) {
                var unit=state.units().get(i);
                int exit=state.stopAt()<0?unit.doneFiring():Math.min(state.stopAt(),unit.doneFiring());
                int[] offsets={unit.start(),unit.start()+ArsenalPlan.ENTRY,exit,exit+ArsenalPlan.EXIT-4};
                for (int cue=0;cue<offsets.length;cue++) {
                    long flag=1L<<(i*4+cue);
                    if ((played & flag)!=0 || age<offsets[cue] || age>offsets[cue]+3
                            || state.stopAt()>=0 && state.stopAt()<unit.start()) continue;
                    if(cue<2 && age>=exit) continue;
                    var p=center.add(unit.position(age,state.stopAt()));
                    int soundIndex=switch(cue){
                        case 0 -> unit.type()==ArsenalPlan.Type.LIGHT?0:3;
                        case 1 -> unit.crossing()?4:unit.rotorcraft()?6:unit.type()==ArsenalPlan.Type.LIGHT?1:5;
                        case 2 -> 2;
                        default -> 7;
                    };
                    var sound=WARP_CUES.get(soundIndex);
                    boolean vehicle=unit.type()==ArsenalPlan.Type.AIR || unit.type()==ArsenalPlan.Type.GROUND;
                    if (cuesPlayed<3) {
                        // 同一刻进场的多台设备共享音量预算，首声保留完整动态。
                        double gain=volume*(vehicle?.82:.51)/++cuesPlayed;
                        mc.level.playLocalSound(p.x,p.y,p.z,sound,SoundSource.PLAYERS,(float)gain,
                                cue==1?1.08f:vehicle?.74f:1.02f,false);
                    }
                    played|=flag;
                }
            }
            CUES.put(state.id(),played);
        }
    }

    private static void accept(State state) {
        if (Boolean.getBoolean("arglasses.arsenalFieldQa") && state.reply()!=ArsenalNetwork.Reply.SNAPSHOT)
            com.mojang.logging.LogUtils.getLogger().info("STAGE40 response={} detail={}",state.reply(),state.age());
        switch (state.reply()) {
            case SNAPSHOT -> {
                var next=Minecraft.getInstance().level;
                if(next==null||!next.dimension().location().equals(state.dimension()))return;
                if(world!=next)switchWorld(next);
                var old=MISSIONS.get(state.id());
                // 延迟的执行快照不能重新激活正在退出的投影。
                if(old!=null&&(state.age()<old.state().age()||old.state().stopAt()>=0&&state.stopAt()<0))return;
                MISSIONS.put(state.id(),new Snapshot(state,tickNow()));
            }
            case REMOVED -> MISSIONS.remove(state.id());
            default -> {
                waiting=false;
                notice(state.reply().name().toLowerCase(Locale.ROOT),
                        state.reply()==ArsenalNetwork.Reply.COOLDOWN?(state.age()+19)/20:state.age());
            }
        }
    }

    public static boolean beginMap() {
        if (selecting && source==Source.MAP) { submit();return true; }
        if (own()!=null && !Screen.hasShiftDown()) { cancelMission();return true; }
        return begin(Source.MAP);
    }

    private static boolean begin(Source next) {
        if (!canSend(Minecraft.getInstance())) { notice("equipment");return false; }
        radius=Math.clamp(radius,ArsenalConfig.MIN_AREA.get(),ArsenalConfig.maxArea()); selecting=true;source=next;target=null;bird=-1;
        return true;
    }

    public static boolean selectMap(BlockPos point) {
        if (!selecting || source!=Source.MAP) return false;
        // 全息地图保存地表上边界，原版目标检查使用实际承托方块。
        if (point!=null) target=point.below(); else notice("region");
        return true;
    }

    public static boolean chooseBirdFeed(BlockPos point,int entityId) {
        if (selecting && source==Source.BIRD && bird==entityId && target!=null) {
            submit();return true;
        }
        if (point==null) { notice("region");return true; }
        if (begin(Source.BIRD)) { target=point;bird=entityId; }
        return true;
    }

    private static void submit() {
        var mc=Minecraft.getInstance();
        if (!canSend(mc)) { cancelSelection();notice("equipment");return; }
        if (target==null) { notice("region");return; }
        var models=new java.util.ArrayList<>(SuperbProjectionModels.available());
        models.addAll(TaczProjectionModels.available());
        ArsenalFieldTest.selectFixtureModels(models);
        PacketDistributor.sendToServer(new ArsenalNetwork.Request(Action.START,source,target,radius,formation,bird,
                models.subList(0,Math.min(512,models.size()))));
        selecting=false;waiting=true;sentAt=Util.getMillis();
    }

    public static void cancelMission() {
        if (canSend(Minecraft.getInstance())) PacketDistributor.sendToServer(
                new ArsenalNetwork.Request(Action.CANCEL,Source.WORLD,BlockPos.ZERO,0,formation,-1,java.util.List.of()));
    }

    public static boolean cancelSelection() {
        if (!selecting) return false;
        selecting=false;target=null;bird=-1;
        notice("selection_cleared");
        return true;
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        if (Minecraft.getInstance().screen==null && selecting && adjust(event.getScrollDeltaY())) event.setCanceled(true);
    }

    public static boolean scrollMap(double step) { return selecting && source==Source.MAP && adjust(step); }

    private static boolean adjust(double step) {
        if (step==0) return false;
        int direction=step>0?1:-1;
        if (Screen.hasShiftDown()) {
            var choices=ArsenalPlan.Formation.values();
            formation=choices[Math.floorMod(formation.ordinal()+direction,choices.length)];
        } else radius=Math.clamp(radius+direction*(radius>64?8:radius>20?4:1),ArsenalConfig.MIN_AREA.get(),ArsenalConfig.maxArea());
        return true;
    }

    static int debugNativeVolleys() { return debugNativeVolleys; }

    public static Collection<Snapshot> missions() { return MISSIONS.values(); }
    public static Snapshot own() {
        var player=Minecraft.getInstance().player;
        Snapshot latest=null;
        if (player!=null) for (var snapshot:MISSIONS.values())
            if (snapshot.state().owner().equals(player.getUUID())) latest=snapshot;
        return latest;
    }
    public static boolean selecting() { return selecting; }
    public static boolean aimingAtMap() { return selecting && source==Source.MAP; }
    public static BlockPos preview() { return selecting || waiting ? target : null; }
    public static int radius() { return radius; }
    public static Component action() {
        return text(aimingAtMap() && target!=null?"confirm":own()!=null && !Screen.hasShiftDown()?"cancel":"select");
    }

    private static void notice(String key,Object... args) { NOTICE.show(text(key,args),Util.getMillis()); }

    public static Component status() {
        if (selecting) return text("aim",radius,text("formation."+formation.name().toLowerCase(Locale.ROOT)),KEY.getTranslatedKeyMessage());
        if (waiting) return text("preparing");
        var own=own();
        if (own!=null) {
            double age=own.age(0);
            var state=own.state();
            int end=state.stopAt()<0?state.units().stream().mapToInt(ArsenalPlan.Unit::doneFiring).max().orElse(0):state.stopAt();
            var phase=phase(own,age);
            return text("progress",text("phase."+phase.name().toLowerCase(Locale.ROOT)),state.units().size(),
                    Math.max(0,(int)((end-age+ArsenalPlan.EXIT+19)/20)));
        }
        return NOTICE.opacity(Util.getMillis())>0?NOTICE.message():Component.empty();
    }

    private static ArsenalPlan.Phase phase(Snapshot snap,double age) {
        var state=snap.state();
        if (state.stopAt()>=0) return ArsenalPlan.Phase.EXIT;
        var phase=ArsenalPlan.Phase.WAITING;
        boolean dissolving=false;
        for (var unit:state.units()) {
            var next=unit.phase(age,-1);
            dissolving|=next==ArsenalPlan.Phase.EXIT;
            if (next.ordinal()>phase.ordinal() && next.ordinal()<ArsenalPlan.Phase.EXIT.ordinal()) phase=next;
        }
        return dissolving && phase==ArsenalPlan.Phase.WAITING?ArsenalPlan.Phase.EXIT:phase;
    }

    @SubscribeEvent public static void hud(RenderGuiEvent.Post event) {
        var mc=Minecraft.getInstance();
        if (mc.level==null || mc.options.hideGui || mc.screen instanceof HologramMapScreen) return;
        var message=status();
        if (message.getString().isEmpty()) return;
        GuiGraphics g=event.getGuiGraphics();
        int opacity=selecting || waiting || own()!=null?255:NOTICE.opacity(Util.getMillis());
        if (opacity<10) return;
        int textWidth=mc.font.width(message);
        int x=Math.max(4,(g.guiWidth()-textWidth)/2),y=16;
        g.fill(x-4,y-3,Math.min(g.guiWidth()-2,x+textWidth+4),y+11,0xa0092330);
        g.drawString(mc.font,message,x,y,opacity<<24|0xa7f4ff,false);
        if(selecting && target!=null){
            var pos=target;
            var eye=mc.gameRenderer.getMainCamera().getPosition();
            String detail=pos.toShortString()+"   Ø"+(radius*2)+"   "+Math.round(eye.distanceTo(Vec3.atCenterOf(pos)))+"m   "+mc.level.dimension().location().getPath()+"   "+(mc.level.hasChunkAt(pos)?"+":"?");
            g.drawCenteredString(mc.font,detail,g.guiWidth()/2,y+13,0xffa7f4ff);
        }
    }
}
