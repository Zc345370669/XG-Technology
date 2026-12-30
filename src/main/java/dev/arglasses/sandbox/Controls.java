package dev.arglasses.sandbox;

import com.mojang.blaze3d.platform.InputConstants;
import dev.arglasses.arsenal.client.ArsenalClient;
import dev.arglasses.client.camera.*;
import dev.arglasses.client.map.MapAtlas;
import dev.arglasses.reconbird.client.BirdCameraView;
import dev.arglasses.reconbird.network.WheelCommandPayload;
import dev.arglasses.core.permission.DevicePermission;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.*;
import org.lwjgl.glfw.GLFW;
import java.lang.Math;
import java.util.Locale;
import static dev.arglasses.sandbox.TableScene.*;

@EventBusSubscriber(modid="arglasses",value=Dist.CLIENT)
public final class Controls extends Screen {
    static final KeyMapping KEY=new KeyMapping("xg.desk.key",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_B,"key.categories.arglasses");
    @EventBusSubscriber(modid="arglasses",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static class Bind {
        @SubscribeEvent public static void register(RegisterKeyMappingsEvent e){e.register(KEY);}
    }
    /** 只在眼镜主视角显示一行有效导航信息。不要在图传窗口重复读写会话。 */
    @SubscribeEvent public static void guideHud(RenderGuiEvent.Post e){
        if(mc.player==null||mc.screen!=null||FieldGuide.hidden||mc.options.hideGui||!dev.arglasses.ui.ClientEvents.visible())return;
        if(Trail.goal==null&&!FieldGuide.assist)return;
        var g=e.getGuiGraphics();
        String text=FieldGuide.assist?tr("noexit").getString():
            tr("travel"+Trail.mode).getString()+"   "+Trail.goal.toShortString()+"    "+Math.round(mc.player.position().distanceTo(Vec3.atBottomCenterOf(Trail.goal)))+" m   ΔY "+(Trail.goal.getY()-mc.player.getBlockY())+
            (Trail.status.isEmpty()?"":"   "+tr(Trail.status).getString());
        g.drawCenteredString(mc.font,text,g.guiWidth()/2,g.guiHeight()-62,FieldGuide.assist?0xffffa647:0xff8bebff);
    }
    @SubscribeEvent public static void tooltip(net.neoforged.neoforge.event.entity.player.ItemTooltipEvent e){
        var item=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(e.getItemStack().getItem());
        if(!item.getNamespace().equals("arglasses"))return;
        String key=switch(item.getPath()){
            case "dual_glasses","left_glasses","right_glasses"->"lensTip";
            case "recon_bird"->"birdTip";
            case "sandbox"->"tableTip";
            default->"";
        };
        if(!key.isEmpty())e.getToolTip().add(tr(key).copy().withStyle(net.minecraft.ChatFormatting.AQUA));
    }
    static Desk.Node closest(){
        if(mc.player==null)return null;
        for(var n:nearby)if(!n.isRemoved()&&n.getBlockPos().closerToCenterThan(mc.player.position(),12)
            &&mc.hitResult instanceof BlockHitResult hit&&hit.getBlockPos().equals(n.getBlockPos()))return n;
        for(var n:nearby)if(!n.isRemoved()&&n.getBlockPos().closerToCenterThan(mc.player.position(),12))return n;
        return null;
    }
    static void send(Desk.Node n,Desk.Action a,int value,BlockPos point){
        PacketDistributor.sendToServer(new Desk.Edit(n.getBlockPos(),n.id,a,value,point));
    }
    public static boolean fromMap(BlockPos p){
        var n=closest();
        if(n==null||p==null)return false;
        send(n,Desk.Action.RESCAN,0,p.below());return true;
    }
    @SubscribeEvent public static void open(ClientTickEvent.Post event){
        while(KEY.consumeClick())if(mc.screen==null&&mc.player!=null){
            var node=closest();
            if(node==null)mc.player.displayClientMessage(tr("near"),true);
            else {dev.arglasses.ui.OpticAudio.play("table");mc.setScreen(new Controls(node));}
        }
    }
    public static void openTable(){
        var n=closest();
        if(n!=null){dev.arglasses.ui.OpticAudio.play("table");mc.setScreen(new Controls(n));}else if(mc.player!=null)mc.player.displayClientMessage(tr("near"),true);
    }
    final Desk.Node node;
    final Sheet sheet;
    String message="";
    long lastClick;
    int page;
    static final String[][] MENU={
        {"power","rescan","span","size","mode","lift","vertical","slice","half","tilt","alpha","glow","share","thickness"},
        {"add","next","min","close","measure","mark","unmark","guide","scan","birdview","ar","save","history"},
        {"feed","follow","orbit","return","route","task","cancel","center","reset","forget","grow","leg","travel","stopnav"}
    };
    Controls(Desk.Node n){
        super(tr("key"));node=n;sheet=sheet(n);
    }
    static Component tr(String s,Object... args){return Component.translatable("xg.desk."+s,args);}
    @Override public void removed(){Trail.abandon();Bookmarks.write(node,sheet);super.removed();}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float dt){}
    @Override public void tick(){
        if(mc.player==null||node.isRemoved()||!node.can(mc.player,DevicePermission.VIEW)
                || !node.getBlockPos().closerToCenterThan(mc.player.position(),12))onClose();
    }
    int line(){return Math.clamp((height-46)/14,11,17);}
    int side(){return Math.min(144,width/3);}
    String val(String key){
        View v=sheet.active;
        return switch(key){
            case "thickness" -> ""+v.thickness;
            case "travel" -> tr("travel"+Trail.mode).getString();
            case "leg" -> ""+Trail.queue.size();
            case "mode" -> tr("mode"+v.mode).getString();
            case "span" -> ""+v.width;
            case "share" -> tr("access"+node.access).getString();
            case "size" -> fmt(v.size);
            case "lift" -> fmt(v.up);
            case "tilt" -> ""+Math.round(Math.toDegrees(v.tilt))+"°";
            case "vertical" -> fmt(v.exaggeration)+"×";
            case "slice" -> v.cut==0?"—":""+v.ceiling(node);
            case "alpha" -> fmt(v.alpha);
            case "glow" -> fmt(v.glow);
            case "next" -> (sheet.children.indexOf(v)+1)+"/"+sheet.children.size();
            case "power" -> node.active()?"●":"○";
            default -> "";
        };
    }
    static String fmt(double d){return String.format(Locale.ROOT,"%.2f",d);}
    @Override public void render(GuiGraphics g,int x,int y,float dt){
        View v=sheet.active;
        int w=side(),h=line();
        for(int i=0;i<3;i++){
            int l=4+w*i/3;
            g.fill(l,4,3+w*(i+1)/3,20,i==page?0xd30b6884:0xcf091724);
            g.drawCenteredString(font,tr("tab"+i),l+w/6,8,0xffc4faff);
        }
        String[] menu=MENU[page];
        for(int i=0;i<menu.length;i++){
            int top=22+i*h;
            String info=val(menu[i]);
            boolean hover=x>=4&&x<w+4&&y>=top&&y<top+h;
            g.fill(4,top,w+4,top+h-1,hover?0xe51c6482:0xcd061525);
            g.fill(4,top,6,top+h-1,hover?0xffacffff:0x9963c6dd);
            g.drawString(font,tr(menu[i]),9,top+(h-8)/2,0xffd4f7ff);
            g.drawString(font,info,w-font.width(info),top+(h-8)/2,0xff5de8ff);
        }
        String range=v.lo>v.hi?"?":v.lo+"…"+v.hi;
        String[] lines={v.frame==null?"":tr("history").getString()+" "+v.frame.time(),mc.level.dimension().location().toString()+"   "+v.x+" / "+node.center.getY()+" / "+v.z,
            v.spanX()+" × "+v.spanZ()+"   "+((long)v.spanX()*v.spanZ())+" m²   LOD "+Math.max(0,v.lod),
            tr("cover",fmt(100.*v.known/v.spanX()/v.spanZ()),fmt(100.*v.historic/v.spanX()/v.spanZ())).getString(),
            "Y "+range+"    "+tr("layer",v.bottom(node),v.ceiling(node)).getString(),
            "T"+(1+Desk.tier(mc.player))+"  "+Desk.extent(mc.player)+" / "+Desk.physical(mc.player)+"m   "+(Trail.status.isEmpty()?"":tr(Trail.status).getString()),sheet.selected==null?"":sheet.selected.toShortString(),Trail.preview?Trail.summary():"",message};
        int top=5;
        for(String text:lines)if(!text.isEmpty()){
            int left=width-12-font.width(text);
            g.fill(left,top,width-4,top+13,0xc4081926);g.drawString(font,text,left+4,top+3,0xff92eaff);top+=14;
        }
        var bird=ReconWindow.selected(mc);
        if(page==2&&bird!=null)g.drawString(font,bird.blockPosition().toShortString()+"  "+bird.telemetryTask(),w+14,height-35,0xff64ffb9);
        if(page==2&&ArsenalClient.own()!=null)g.drawString(font,ArsenalClient.status(),w+14,height-49,0xffffc579);
        g.drawCenteredString(font,tr(page==0?(v.locked?"fixed":"edges"):"help"),width/2,height-14,0xffdefaff);
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(x<=side()+4){
            if(y<21){page=Math.clamp((int)(x-4)*3/side(),0,2);return true;}
            int i=(int)(y-22)/line();if(i>=0&&i<MENU[page].length)act(MENU[page][i],button==1?-1:1);
            return true;
        }
        var v=sheet.active;
        var p=pick(v,node,x/width*2-1,1-y/height*2);
        if(p!=null){
            sheet.selected=p;message=p.toShortString();
            if(hasControlDown()&&FieldGuide.layer&&v.frame==null){
                var hit=Findings.groups.stream().map(Findings.Group::near)
                    .filter(h->h.block().distSqr(p)<6).min(java.util.Comparator.comparingDouble(h->h.block().distSqr(p)));
                if(hit.isPresent()){var h=hit.get();onClose();FieldGuide.target(h);return true;}
            }
            var bird=ReconWindow.selected(mc);
            long now=net.minecraft.Util.getMillis();
            if(now-lastClick<320){
                if(bird!=null&&p.distSqr(bird.blockPosition().atY(p.getY()))<Math.pow(Math.max(3,v.width*.03),2))act("feed",1);
                else if(v==sheet.main)act("add",1);
            }
            lastClick=now;
        }
        return true;
    }
    @Override public boolean keyPressed(int key,int scan,int modifiers){
        var v=sheet.active;
        if(key==76){v.locked=!v.locked;message=tr(v.locked?"fixed":"edges").getString();return true;}
        var action=switch(key){
            case 87 -> Desk.Action.NORTH; case 83 -> Desk.Action.SOUTH;
            case 65 -> Desk.Action.WEST; case 68 -> Desk.Action.EAST; default -> null;
        };
        if(action==null)return super.keyPressed(key,scan,modifiers);
        if(!v.locked&&v==sheet.main&&v.frame==null){
            if(v.width!=node.span){message=tr("center").getString();return true;}
            send(node,action,hasShiftDown()?-1:1,node.center);
        }
        return true;
    }
    @Override public boolean mouseScrolled(double x,double y,double sx,double dy){
        if(x<=side()+4&&y>=22){int i=(int)(y-22)/line();if(i<MENU[page].length){
            String key=MENU[page][i];if("span size lift vertical slice tilt alpha glow".contains(key))act(key,dy<0?-1:1);
        }}else{
            var v=sheet.active;
            int w=Math.clamp((int)Math.round(v.width*Math.pow(1.13,-dy)),16,Desk.extent(mc.player));
            if(!v.locked&&v.rim.fits(w,v.size,Desk.extent(mc.player),Desk.physical(mc.player)))v.width=w;
        }
        return true;
    }
    double rx,rz;
    @Override public boolean mouseDragged(double x,double y,int b,double dx,double dy){
        if(x<=side()+4||sheet.active.locked)return true;
        View v=sheet.active;
        if(b==0){v.yaw+=dx*.013f;v.tilt=Math.clamp(v.tilt+(float)dy*.008f,-1.1f,1.1f);}
        else if(b==2||hasShiftDown()){v.offset=Math.clamp(v.offset-(float)dx*.015f,-10f,10f);v.depth=Math.clamp(v.depth-(float)dy*.015f,-10f,10f);}
        else{
            double a=v.yaw+Math.toRadians(mc.player.getYRot());
            rx+=(dx*Math.cos(a)+dy*Math.sin(a))*v.width/210;
            rz+=(-dx*Math.sin(a)+dy*Math.cos(a))*v.width/210;
            v.x+=(int)rx;v.z+=(int)rz;rx-=(int)rx;rz-=(int)rz;
        }
        return true;
    }
    void act(String k,int dir){
        View v=sheet.active;var p=sheet.selected;var atlas=MapAtlas.current();
        message=tr(k).getString();
        if(v.locked&&java.util.Set.of("span","size","lift","vertical","tilt","grow","reset","center","rescan","scan","birdview","ar","history").contains(k)){
            message=tr("fixed").getString();return;
        }
        switch(k){
            case "power"->send(node,Desk.Action.POWER,0,node.center);
            case "rescan"->send(node,Desk.Action.RESCAN,0,new BlockPos(v.x,node.center.getY(),v.z));
            case "share"->send(node,Desk.Action.SHARE,0,node.center);
            case "span"->{
                int next=dir>0?Integer.highestOneBit(v.width)*2:Integer.highestOneBit(v.width-1);
                next=Math.clamp(next,16,Desk.extent(mc.player));
                if(v==sheet.main)send(node,Desk.Action.WIDTH,next,node.center);else v.width=next;
            }
            case "size"->{
                if(v==sheet.main)send(node,Desk.Action.SIZE,Math.round(v.size*10)+dir*5,node.center);
                else v.size=Math.clamp(v.size+dir*.25f,1f,12f);
            }
            case "mode"->v.mode=Math.floorMod(v.mode+dir,5);
            case "lift"->v.up=Math.clamp(v.up+dir*.25f,1,12);
            case "vertical"->v.exaggeration=Math.clamp(v.exaggeration+dir*.25f,.25f,5f);
            case "slice"->v.cut=Math.clamp(v.cut+dir*(hasShiftDown()?8:1),level.getMinBuildHeight()-node.center.getY(),level.getMaxBuildHeight()-1-node.center.getY());
            case "thickness"->v.thickness=Math.clamp(v.thickness+dir*(hasShiftDown()?8:1),1,96);
            case "half"->{
                if(hasShiftDown()){v.section=Math.floorMod(v.section+dir,4);v.half=true;}
                else v.half=!v.half;
                if(v.half)mc.player.displayClientMessage(Component.literal(new String[]{"X ≤ 0","Z ≤ 0","X + Z ≤ 0","± "+v.width/4+" m"}[v.section]),true);
            }
            case "tilt"->v.tilt=Math.clamp(v.tilt+.1f*dir,-1.1f,1.1f);
            case "alpha"->v.alpha=Math.clamp(v.alpha+.05f*dir,.25f,1f);
            case "glow"->v.glow=Math.clamp(v.glow+.15f*dir,0f,2f);
            case "add"->{if(p!=null&&sheet.children.size()<3)sheet.expand(p);else message=tr("pick").getString();}
            case "next"->{int next=sheet.children.indexOf(v)+1;sheet.active=next>=sheet.children.size()?sheet.main:sheet.children.get(next);}
            case "min"->{if(v!=sheet.main)v.mini=!v.mini;}
            case "close"->{if(v!=sheet.main){sheet.children.remove(v);sheet.active=sheet.main;}}
            case "measure"->{
                if(p==null){message=tr("pick").getString();break;}
                if(sheet.measure==null){sheet.measure=p;message="A  "+p.toShortString();}
                else{
                    var q=p.subtract(sheet.measure);message="XZ "+fmt(Math.hypot(q.getX(),q.getZ()))+"   ΔY "+q.getY()+"   3D "+fmt(Math.sqrt(p.distSqr(sheet.measure)));
                    sheet.measure=null;
                }
            }
            case "mark"->{if(p==null||atlas==null||!atlas.putMark(new MapAtlas.Mark(p,"XG "+p.toShortString(),2),-1))message=tr("pick").getString();}
            case "unmark"->{if(atlas!=null&&p!=null)for(int i=0;i<atlas.marks().size();i++)if(atlas.marks().get(i).pos().equals(p)){atlas.removeMark(i);break;}}
            case "grow"->{
                if(!node.rim.fits(node.span*2,node.size*2,Desk.extent(mc.player),Desk.physical(mc.player)))message=tr("limit").getString();
                else send(node,Desk.Action.GROW,0,node.center);
            }
            case "leg"->{if(dir<0)Trail.queue.pollLast();else if(p!=null&&Trail.queue.size()<16)Trail.queue.add(p);Trail.save();}
            case "stopnav"->{FieldGuide.resetTask();Trail.queue.clear();Trail.select(null,false);}
            case "travel"->{Trail.mode=Math.floorMod(Trail.mode+dir,4);Trail.dirty=true;Trail.save();}
            case "guide"->{
                if(p==null)message=tr("pick").getString();
                else if(Trail.preview&&p.equals(Trail.goal)){
                    if(Trail.path.size()<2)message=tr("blocked").getString();
                    else {FieldGuide.resetTask();if(Road.active!=null)Road.active.born=Trail.clock;Trail.preview=false;Trail.savedQueue=java.util.List.of();dev.arglasses.ui.ClientEvents.selectMapWaypoint(p);Trail.save();Trail.changedAt=Trail.clock;sheet.fold=ticks;onClose();}
                }else {Trail.select(p,true);message=tr("confirmroute").getString();}
            }
            case "scan","birdview","ar"->{
                var feed=ReconCameraRenderer.frame();
                BlockPos point=k.equals("scan")?p:k.equals("birdview")?(feed==null?null:feed.centerAim()):ArsenalClient.preview();
                if(point!=null)send(node,Desk.Action.RESCAN,0,point);else message=tr("pick").getString();
            }
            case "feed"->{
                onClose();
                if(dev.arglasses.core.config.FusionConfig.CAMERA_CLOSED.get()||dev.arglasses.core.config.FusionConfig.CAMERA_MINIMIZED.get())ReconWindow.toggleMinimized();
                ReconWindow.openPointer(mc);
            }
            case "follow"->BirdCameraView.command(mc,WheelCommandPayload.FOLLOW);
            case "orbit"->BirdCameraView.command(mc,WheelCommandPayload.ORBIT);
            case "return"->BirdCameraView.command(mc,WheelCommandPayload.RECALL);
            case "route"->{if(p!=null)BirdCameraView.navigateTo(mc,Vec3.atCenterOf(p).add(0,5,0));else message=tr("pick").getString();}
            case "task"->{
                if(p==null||ArsenalClient.own()!=null){message=tr("pick").getString();break;}
                if(ArsenalClient.aimingAtMap()&&p.below().equals(ArsenalClient.preview())){ArsenalClient.beginMap();message=ArsenalClient.action().getString();}
                else if(ArsenalClient.aimingAtMap()||ArsenalClient.beginMap()){ArsenalClient.selectMap(p);message=tr("confirm").getString();}
                else message=ArsenalClient.action().getString();
            }
            case "cancel"->{if(!ArsenalClient.cancelSelection())ArsenalClient.cancelMission();}
            case "center"->{v.x=node.center.getX();v.z=node.center.getZ();v.width=node.span;}
            case "reset"->{v.tilt=v.yaw=0;v.cut=0;v.half=false;v.section=0;v.up=1.21f;v.exaggeration=1;}
            case "save","history","forget"->message=Archive.action(node,v,k);
        }
    }
    static BlockPos pick(View v,Desk.Node n,double nx,double ny){
        if(v.inverse==null||v.mini)return null;
        var ray=new Vector3f();var start=new Vector3f();
        v.inverse.transformProject((float)nx,(float)ny,-1,start);
        v.inverse.transformProject((float)nx,(float)ny,1,ray).sub(start).normalize();
        var plan=plans.get(v);if(plan==null)return null;
        float best=Float.MAX_VALUE;
        var grid=new RayAabIntersection(start.x,start.y,start.z,ray.x,ray.y,ray.z);
        var a=new Vector3f();var b=new Vector3f();var c=new Vector3f();var d=new Vector3f();
        for(var part:plan.parts){
            int x=part.x()*16-v.x,z=part.z()*16-v.z;
            if(!grid.test(x,v.bottom(n),z,x+16,v.ceiling(n)+1,z+16))continue;
            var tile=Relief.tiles.get(new Relief.Key(part.x(),part.z(),v.lodAt(part),v.bottom(n),v.ceiling(n),v.frame));
            if(tile==null||tile.geometry==null)continue;
            float[] g=tile.geometry;
            for(int i=0;i<g.length;i+=24){
                a.set(g[i]+x,g[i+1],g[i+2]+z);b.set(g[i+6]+x,g[i+7],g[i+8]+z);
                c.set(g[i+12]+x,g[i+13],g[i+14]+z);d.set(g[i+18]+x,g[i+19],g[i+20]+z);
                float t=Intersectionf.intersectRayTriangle(start,ray,a,b,c,1e-6f);
                if(t<0)t=Intersectionf.intersectRayTriangle(start,ray,a,c,d,1e-6f);
                if(t<=0||t>=best)continue;
                float hx=start.x+t*ray.x,hz=start.z+t*ray.z;
                if(v.inside(hx,hz))best=t;
            }
        }
        if(best==Float.MAX_VALUE)return null;
        start.fma(best,ray);
        return BlockPos.containing(v.x+start.x,start.y+.01,v.z+start.z);
    }
}
