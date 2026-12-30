package dev.arglasses.client.camera;

import dev.arglasses.compat.entity.EntityRelations;
import dev.arglasses.compat.entity.EntityRelations.Relation;
import dev.arglasses.core.config.IdentificationConfig;
import dev.arglasses.core.scheduler.MapPerformance;
import dev.arglasses.integration.connection.CameraContacts;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** 三个鸟摄像通道按鸟 UUID 共享时间线，按可见头部位置投影。 */
public final class HeadDetection {
    public static final HeadDetection SHARED=new HeadDetection();
    private static final int CANDIDATES=40, HISTORY=128;
    private static final long SECOND=1_000_000_000L;
    private ClientLevel world;
    private final LinkedHashMap<UUID,ViewState> views=new LinkedHashMap<>(4,.75f,true);
    private record Authority(Relation relation,long time) {}
    private record Sight(long tick,Vec3 eye,Vec3 head,boolean visible) {}
    private record Ranked(LivingEntity entity,double score) {}
    private static final class Contact {
        final int id;
        final IdentificationTrack track=new IdentificationTrack();
        Relation local=Relation.UNKNOWN;
        long tick=Long.MIN_VALUE;
        Contact(int id) { this.id=id; }
    }
    private static final class ViewState {
        long sampled=Long.MIN_VALUE, queried=-10;
        Vec3 direction=Vec3.ZERO;
        List<LivingEntity> candidates=List.of();
        final LinkedHashMap<UUID,Contact> contacts=new LinkedHashMap<>(32,.75f,true);
        final HashMap<UUID,Authority> authority=new HashMap<>();
        final HashMap<UUID,Sight> sight=new HashMap<>();
    }

    public static void accept(CameraContacts.Result message) {
        if (SHARED.world!=Minecraft.getInstance().level) return;
        var view=SHARED.views.get(message.bird());
        if (view==null) return;
        long now=System.nanoTime();
        for (var entry:message.relations())
            if(view.contacts.containsKey(entry.entity()))
                view.authority.put(entry.entity(),new Authority(entry.relation(),now));
    }

    public List<Marker> project(CameraContext channel,ReconBirdEntity bird,Camera camera,
                                Matrix4f projection,float partial,UUID locked) {
        if (!channel.permitsDetection() || camera.getEntity()!=bird || !IdentificationConfig.ENABLED.get()) return List.of();
        var mc=Minecraft.getInstance();
        if (mc.level==null || mc.player==null || bird.level()!=mc.level) return List.of();
        long begin=System.nanoTime();
        if (world!=mc.level) { clear(); world=mc.level; }
        var state=views.computeIfAbsent(bird.getUUID(),id -> new ViewState());
        while(views.size()>4) views.pollFirstEntry();
        var eye=camera.getPosition();
        var direction=new Vec3(camera.getLookVector());
        long tick=world.getGameTime();
        int range=range(mc.player),budget=IdentificationConfig.MAX.get();
        if (state.sampled==Long.MIN_VALUE || tick<state.sampled || tick-state.sampled>=(MapPerformance.stage()>=5?5:3)
                || direction.dot(state.direction)<.91)
            sample(bird,state,tick,begin,eye,direction,range);
        var timing=timing();
        var markers=new ArrayList<Marker>(budget);
        var query=new ArrayList<UUID>(budget);
        int checked=0;
        for (var entity:state.candidates) {
            if (query.size()>=budget || checked>=Math.min(CANDIDATES,budget*2+4)) break;
            if (!valid(bird,entity)) continue;
            var head=HeadAnchors.locate(entity,partial);
            Vec3 delta=head.center().subtract(eye);
            if (delta.lengthSqr()>range*range || delta.dot(direction)<=0) continue;
            var bounds=projectHead(delta,head.radius(),projection,0);
            if (bounds==null) continue;
            checked++;
            UUID id=entity.getUUID();
            if (!visible(state,bird,id,tick,eye,head.center())) continue;
            var contact=state.contacts.get(id);
            if (contact==null || contact.id!=entity.getId()) {
                contact=new Contact(entity.getId());
                state.contacts.put(id,contact);
            }
            if (tick!=contact.tick) {
                contact.tick=tick;
                contact.local=EntityRelations.identify(entity,mc.player,bird.getOwnerId(),bird);
            }
            var server=state.authority.get(id);
            var relation=server!=null && begin-server.time()<SECOND?server.relation():contact.local;
            contact.track.observe(begin,relation,timing.cache());
            query.add(id);
            var frame=contact.track.frame(begin,timing,keep(relation),true,true);
            if (frame.phase()!=IdentificationTrack.Phase.FADE || frame.progress()<1)
                markers.add(new Marker(bounds.x0,bounds.y0,bounds.x1,bounds.y1,0,contact.track,id,entity.getId(),
                        (int)Math.round(delta.length()),id.equals(locked)));
        }
        if (!query.isEmpty() && (tick<state.queried || tick-state.queried>=7) && mc.getConnection()!=null
                && NetworkRegistry.hasChannel(mc.getConnection(),CameraContacts.Query.TYPE.id())) {
            state.queried=tick;
            PacketDistributor.sendToServer(new CameraContacts.Query(bird.getUUID(),List.copyOf(query)));
        }
        MapPerformance.identification(begin,System.nanoTime(),false);
        return List.copyOf(markers);
    }

    private void sample(ReconBirdEntity bird,ViewState state,long tick,long now,Vec3 eye,Vec3 direction,int range) {
        state.sampled=tick;
        state.direction=direction;
        var order=new ArrayList<Ranked>();
        for (var entity:ReconContacts.nearby(Minecraft.getInstance(), bird, range + 1)) {
            if (!valid(bird,entity)) continue;
            var delta=entity.getEyePosition().subtract(eye);
            double distance=delta.length();
            if (distance<.05 || distance>range+1) continue;
            double cosine=delta.dot(direction)/distance;
            if (cosine<.12) continue;
            var server=state.authority.get(entity.getUUID());
            double priority=server!=null && server.relation()==Relation.HOSTILE?.83:1;
            order.add(new Ranked(entity,(distance+28*(1-cosine))*priority));
        }
        order.sort(Comparator.comparingDouble(Ranked::score).thenComparingInt(r -> r.entity().getId()));
        state.candidates=order.stream().limit(CANDIDATES).map(Ranked::entity).toList();
        long cache=nanos(IdentificationConfig.CACHE.get());
        var entries=state.contacts.entrySet().iterator();
        while(entries.hasNext()) {
            var entry=entries.next();
            var id=entry.getKey();
            var value=entry.getValue();
            if (state.contacts.size()>HISTORY || value.track.expired(now,cache)
                    || !(world.getEntity(value.id) instanceof LivingEntity entity)
                    || !entity.isAlive() || !entity.getUUID().equals(id)) {
                entries.remove();
                state.authority.remove(id);
                state.sight.remove(id);
            }
        }
        state.sight.entrySet().removeIf(e -> tick<e.getValue().tick()||tick-e.getValue().tick()>6);
    }

    private static boolean valid(ReconBirdEntity bird,LivingEntity entity) {
        var player=Minecraft.getInstance().player;
        return entity!=bird && entity!=player && entity.isAlive() && !entity.isRemoved() && !entity.isSpectator()
                && entity.level()==bird.level() && !entity.getUUID().equals(bird.getOwnerId())
                && (player==null || !entity.isInvisibleTo(player));
    }

    private static boolean visible(ViewState state,ReconBirdEntity bird,UUID id,long tick,Vec3 eye,Vec3 head) {
        var sample=state.sight.get(id);
        double spread=IdentificationConfig.DETAIL_OCCLUSION.get()?.025:.12;
        if (sample!=null && sample.tick()==tick && sample.eye().distanceToSqr(eye)<=spread*spread
                && sample.head().distanceToSqr(head)<=spread*spread) return sample.visible();
        boolean seen=CameraContacts.visible(bird,eye,head);
        if (state.sight.size()>=2*HISTORY) state.sight.clear();
        state.sight.put(id,new Sight(tick,eye,head,seen));
        return seen;
    }

    public record Marker(float x0,float y0,float x1,float y1,int color,IdentificationTrack track,UUID identity,
                         int entityId,int distance,boolean tracked) {}
    /** 投影摄像坐标中的头部包围盒。视界外和相机背面不绘制角框。 */
    static Marker projectHead(Vec3 head, double extent, Matrix4f viewProjection, int color) {
        float minX = 1, minY = 1, maxX = 0, maxY = 0;
        for (int i = 0; i < 8; i++) {
            var point = new Vector4f((float)(head.x + ((i & 1) == 0 ? -extent : extent)),
                    (float)(head.y + ((i & 2) == 0 ? -extent : extent)),
                    (float)(head.z + ((i & 4) == 0 ? -extent : extent)), 1);
            viewProjection.transform(point);
            if (point.w <= .05f) return null;
            float x = .5f + point.x / point.w * .5f, y = .5f - point.y / point.w * .5f;
            minX = Math.min(minX, x); maxX = Math.max(maxX, x);
            minY = Math.min(minY, y); maxY = Math.max(maxY, y);
        }
        if (minX < 0 || minY < 0 || maxX > 1 || maxY > 1) return null;
        return new Marker(minX,minY,maxX,maxY,color,null,null,-1,0,false);
    }

    private static IdentificationTrack.Timing timing() {
        double total=IdentificationConfig.TOTAL.get();
        double scan=IdentificationConfig.SCAN.get()?IdentificationConfig.SCAN_FRACTION.get():0;
        double alert=IdentificationConfig.ALERT.get()?IdentificationConfig.ALERT_FRACTION.get():0;
        double divisor=Math.max(1,(scan+alert)/.93);
        return new IdentificationTrack.Timing(nanos(total*scan/divisor),nanos(total*alert/divisor),
                nanos(total*(1-(scan+alert)/divisor)),nanos(IdentificationConfig.FADE.get()),nanos(IdentificationConfig.CACHE.get()));
    }

    private static long nanos(double seconds) { return (long)(SECOND*seconds); }
    private static boolean keep(Relation relation) {
        return switch(relation) {
            case HOSTILE -> IdentificationConfig.HOSTILE.get();
            case FRIEND -> IdentificationConfig.FRIEND.get();
            case NEUTRAL -> IdentificationConfig.NEUTRAL.get();
            default -> false;
        };
    }

    public static void draw(GuiGraphics g,CameraContext channel,List<Marker> markers,int x,int y,int w,int h,float alpha) {
        draw(g,channel,markers,FeedViewport.nativeView(x,y,w,h),alpha);
    }

    static void draw(GuiGraphics g,CameraContext channel,List<Marker> markers,FeedViewport view,float alpha) {
        if (!channel.permitsDetection() || !IdentificationConfig.ENABLED.get() || markers.isEmpty()) return;
        long start=System.nanoTime();
        var mc=Minecraft.getInstance();
        if (mc.level==null) return;
        var timing=timing();
        for (var m:markers) {
            if (!(mc.level.getEntity(m.entityId) instanceof LivingEntity entity) || !entity.isAlive()
                    || !entity.getUUID().equals(m.identity) || m.distance>range(mc.player)) continue;
            if (m.x0<view.u0() || m.x1>view.u1() || m.y0<view.v0() || m.y1>view.v1()) continue;
            int left=view.mapX(m.x0),right=view.mapX(m.x1),top=view.mapY(m.y0),bottom=view.mapY(m.y1);
            int minimum=IdentificationConfig.MIN.get().intValue(),maximum=IdentificationConfig.MAX_SIZE.get().intValue();
            boolean scaled=IdentificationConfig.DISTANCE.get();
            int w=Math.clamp(scaled?right-left:18,minimum,maximum),h=Math.clamp(scaled?bottom-top:18,minimum,maximum);
            var state=m.track.frame(start,timing,keep(m.track.relation()),true,true);
            paint(g,view,state,(left+right)/2,(top+bottom)/2,w,h,alpha);
            if (m.tracked && state.phase()==IdentificationTrack.Phase.HOSTILE && state.progress()==1
                    && IdentificationConfig.HOSTILE.get() && top>=view.y()+10) {
                String range=m.distance+" m";
                int labelX=Math.clamp((left+right-mc.font.width(range))/2,view.x(),
                        Math.max(view.x(),view.x()+view.width()-mc.font.width(range)));
                g.drawString(mc.font,range,labelX,top-9,0xff000000|color(IdentificationConfig.HOSTILE_COLOR),true);
            }
        }
        MapPerformance.identification(start,System.nanoTime(),true);
    }

    static void preview(GuiGraphics g,int x,int y,int width,int height,long elapsed,Relation relation) {
        var timing=timing();
        var track=new IdentificationTrack();
        track.observe(0,relation,timing.cache());
        long cycle=timing.scan()+timing.alert()+timing.confirm()+timing.fade()+450_000_000;
        long phase=Math.floorMod(elapsed,cycle);
        var frame=track.frame(phase,new IdentificationTrack.Timing(timing.scan(),timing.alert(),timing.confirm(),timing.fade(),Long.MAX_VALUE),
                keep(relation),true,true);
        paint(g,FeedViewport.nativeView(x,y,width,height),frame,x+width/2,y+height/2,22,22,1);
    }

    private record Appearance(int rgb,double scale,double alpha,double scan) {}
    private static Appearance appearance(IdentificationTrack.Frame f) {
        double p=f.progress(),s=ease(p);
        int scan=color(IdentificationConfig.SCAN_COLOR),alert=color(IdentificationConfig.ALERT_COLOR);
        int end=switch(f.relation()) {
            case HOSTILE -> color(IdentificationConfig.HOSTILE_COLOR);
            case FRIEND -> color(IdentificationConfig.FRIEND_COLOR);
            case NEUTRAL -> color(IdentificationConfig.NEUTRAL_COLOR);
            default -> alert;
        };
        return switch(f.phase()) {
            case SCAN -> new Appearance(scan,1.4-.4*s,ease(p+.16),p);
            case ALERT -> new Appearance(mix(scan,alert,ease(p*2.7)),1-.12*s,
                    .94+Math.sin(3*Math.PI*p)*.12*IdentificationConfig.PULSE.get(),p*.72);
            case HOSTILE,FRIEND,NEUTRAL,UNKNOWN -> new Appearance(
                    mix(mix(alert,end,s),0xffffff,Math.sin(Math.PI*s)*IdentificationConfig.HIGHLIGHT.get()*.55),
                    .88+.12*s,1,-1);
            case FADE -> new Appearance(end,1+.36*s,1-s,-1);
            default -> new Appearance(end,1,0,-1);
        };
    }

    private record CachedColor(String input,int rgb) {}
    private static final java.util.IdentityHashMap<net.neoforged.neoforge.common.ModConfigSpec.ConfigValue<String>,CachedColor>
            COLORS=new java.util.IdentityHashMap<>(5);
    private static int color(net.neoforged.neoforge.common.ModConfigSpec.ConfigValue<String> value) {
        String input=value.get();
        var previous=COLORS.get(value);
        if (previous!=null && input.equals(previous.input)) return previous.rgb;
        int parsed=IdentificationConfig.parse(input);
        int rgb=parsed>=0?parsed:IdentificationConfig.parse(value.getDefault());
        COLORS.put(value,new CachedColor(input,rgb));
        return rgb;
    }

    private static double ease(double p) { p=Math.clamp(p,0,1); return p*p*(3-2*p); }
    private static int mix(int a,int b,double f) {
        int rgb=0;
        for (int shift=0;shift<=16;shift+=8) {
            int from=a>>shift&255,to=b>>shift&255;
            rgb|=(int)Math.round(from+(to-from)*f)<<shift;
        }
        return rgb;
    }

    private static void paint(GuiGraphics g,FeedViewport view,IdentificationTrack.Frame frame,
                              int x,int y,int w,int h,float fade) {
        var look=appearance(frame);
        int alpha=(int)Math.round(Math.clamp(look.alpha*fade*IdentificationConfig.ALPHA.get(),0,1)*255);
        if (alpha<4) return;
        int rx=(int)Math.round(w*look.scale/2),ry=(int)Math.round(h*look.scale/2);
        int left=x-rx,top=y-ry,right=x+rx,bottom=y+ry;
        if (left<view.x() || top<view.y() || right>view.x()+view.width() || bottom>view.y()+view.height()) return;
        int stroke=Math.max(1,(int)Math.round(IdentificationConfig.WIDTH.get()));
        int along=Math.max(2,(int)Math.round((right-left)*IdentificationConfig.CORNERS.get()));
        int down=Math.max(2,(int)Math.round((bottom-top)*IdentificationConfig.CORNERS.get()));
        int color=alpha<<24|look.rgb;
        g.fill(left,top,left+along,top+stroke,color);
        g.fill(right-along,top,right,top+stroke,color);
        g.fill(left,bottom-stroke,left+along,bottom,color);
        g.fill(right-along,bottom-stroke,right,bottom,color);
        g.fill(left,top,left+stroke,top+down,color);
        g.fill(right-stroke,top,right,top+down,color);
        g.fill(left,bottom-down,left+stroke,bottom,color);
        g.fill(right-stroke,bottom-down,right,bottom,color);
        if (look.scan>=0) {
            int yLine=top+(int)Math.round(look.scan*(bottom-top-1));
            g.fill(left+stroke,yLine,right-stroke,yLine+1,(alpha/3)<<24|look.rgb);
        }
    }

    private static int range(net.minecraft.world.entity.player.Player player) {
        return Math.min(64,IdentificationConfig.RANGE.get()+(int)dev.arglasses.core.smart.PlayerTech.bonus(player,dev.arglasses.core.smart.PlayerTech.Module.IDENTIFICATION));
    }

    public void clear() { views.clear(); world=null; }
}
