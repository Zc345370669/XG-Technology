package dev.arglasses.sandbox;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.logging.LogUtils;
import dev.arglasses.ARGlasses;
import dev.arglasses.client.map.MapAtlas;
import dev.arglasses.core.permission.DevicePermission;
import dev.arglasses.core.scheduler.PerformanceCoordinator;
import dev.arglasses.arsenal.client.ArsenalClient;
import dev.arglasses.client.camera.ReconCameraRenderer;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.*;
import net.minecraft.core.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.joml.Matrix4f;
import java.util.*;
import static java.lang.Math.*;

@EventBusSubscriber(modid=ARGlasses.ID,value=Dist.CLIENT)
public final class TableScene {
    static final Minecraft mc=Minecraft.getInstance();
    static final Map<UUID,Sheet> sheets=new HashMap<>();
    static final List<Desk.Node> nearby=new ArrayList<>();
    static final Set<Long> dirty=new HashSet<>();
    static final PerformanceCoordinator budget=new PerformanceCoordinator();
    static ShaderInstance shader;
    static ClientLevel level;
    static int ticks,quality,draws,particles,rank;
    static boolean failed;
    static class View {
        Archive.Frame frame;Matrix4f inverse;
        int thickness=6,x,z,width,cut=0,mode=0,lod=-1;
        float size,yaw,up=1.21f,exaggeration=1,offset,depth,alpha=.95f,glow=.83f,tilt;
        boolean half,mini,locked;
        int section;
        /** 与 relief.fsh 使用相同的局部切平面。模式 4 截取中心四分之一面积。 */
        boolean retained(double dx,double dz){
            if(!half)return true;
            return switch(section){
                case 1->dz<=0;
                case 2->dx+dz<=0;
                case 3->Math.abs(dx)<=width*.25&&Math.abs(dz)<=width*.25;
                default->dx<=0;
            };
        }
        Desk.Rim rim=Desk.Rim.ZERO;
        int spanX(){return width+rim.west()+rim.east();}
        int spanZ(){return width+rim.north()+rim.south();}
        int left(){return -width/2-rim.west();}
        int back(){return -width/2-rim.north();}
        boolean inside(double dx,double dz){
            return retained(dx,dz)&&dx>=left()&&dx<left()+spanX()&&dz>=back()&&dz<back()+spanZ();
        }
        double focusX,focusZ;
        void focus(Desk.Node n,Vec3 eye){
            var local=transform(n,eye).invert().transformPosition(0,0,0,new org.joml.Vector3f());
            // Quantized eye position prevents constant rebuilds when walking around a table.
            if(abs(local.x-focusX)>14)focusX=16*rint(local.x/16);
            if(abs(local.z-focusZ)>14)focusZ=16*rint(local.z/16);
        }
        int lodAt(Part p){
            if(frame!=null||lod<0)return max(lod,0);
            if((mode==4||cut!=0)&&width<=128+32*rank&&p.distance<128)return 0;
            int cap=64+rank*16;
            // Keep the central and inspected volume detailed. Distant strips share cheaper tiles.
            double near=hypot(p.x*16+8-x-focusX,p.z*16+8-z-focusZ);
            if(near<32&&scale()>.025)return 0;
            double dist=min(p.distance,near);
            if(dist<cap*.5)return lod;
            return max(lod,dist<cap?1:dist<cap*2?2:3);
        }
        int known,historic,lo,hi,oldMode,lastMode,swap=-100;
        float foldScale=1; int expansion=-100;
        int floorLock=Integer.MIN_VALUE;
        double scale(){return size*foldScale/width;}
        int bottom(Desk.Node n){
            if(mode==4)return max(level.getMinBuildHeight(),n.center.getY()+cut-thickness+1);
            if(floorLock!=Integer.MIN_VALUE&&cut==0)return floorLock;
            return max(level.getMinBuildHeight(),n.center.getY()+min(0,cut)-max(9+rank*4,min(128+rank*32,width/5)));
        }
        int ceiling(Desk.Node n){
            return cut==0&&mode!=4?level.getMaxBuildHeight()-1:clamp(n.center.getY()+cut,level.getMinBuildHeight(),level.getMaxBuildHeight()-1);
        }
        Vec3 anchor(Desk.Node n){return Vec3.atBottomCenterOf(n.getBlockPos()).add(offset,up,depth);}
        Matrix4f transform(Desk.Node n,Vec3 camera){
            var p=anchor(n).subtract(camera);
            return new Matrix4f().translation((float)p.x,(float)p.y,(float)p.z).rotateX(tilt).rotateY(yaw)
                .scale((float)scale(),(float)scale()*exaggeration,(float)scale()).translate(0,-bottom(n),0);
        }
        int tier(Desk.Node n,Vec3 eye){
            double pixels=scale()*mc.getWindow().getHeight()/max(1,anchor(n).distanceTo(eye));
            double factor=quality==0?.72:quality>=2?1.2:1;
            if(((cut!=0||mode==4)&&width<=128+32*rank)||width<=64+16*rank)return lod=0;
            double[] ends={12,4,1.6};
            if(lod<0)lod=0;
            while(lod<3&&pixels*factor<ends[lod]*.9)lod++;
            while(lod>0&&pixels*factor>ends[lod-1]*1.12)lod--;
            return lod;
        }
    }
    static class Sheet {
        final View main=new View();
        final List<View> children=new ArrayList<>();
        BlockPos center,measure,selected;
        int span,fold=-100;float size;boolean loaded;
        View active=main;
        void sync(Desk.Node n){
            if(main.frame!=null)return;
            if(!main.rim.equals(n.rim)){
                main.rim=n.rim;
                if(!main.rim.fits(main.width,n.size,65536,64))main.width=n.span;
            }
            if(!n.center.equals(center)){main.floorLock=Integer.MIN_VALUE;center=n.center;main.x=center.getX();main.z=center.getZ();}
            if(span!=n.span){
                if(span>0&&n.span==span*2&&size*2==n.size&&main.width==span){
                    main.floorLock=main.bottom(n);main.expansion=ticks;
                }else main.floorLock=Integer.MIN_VALUE;
                main.width=span=n.span;
            }
            if(size!=n.size)main.size=size=n.size;
        }
        void expand(BlockPos p){
            if(children.size()==3)return;
            View child=new View();child.x=p.getX();child.z=p.getZ();child.width=max(16,min(64,main.width/4));
            child.size=1.85f;child.offset=(float)(main.scale()*(main.width*.5f+main.rim.extra())+1.16f)*(children.size()==1?-1:1);
            if(children.size()==2){child.offset=0;child.depth=(float)(main.scale()*(main.width*.5f+main.rim.extra())+1.16f);}
            children.add(child);active=child;
        }
    }
    static Sheet sheet(Desk.Node n){
        var v=sheets.computeIfAbsent(n.id,k->new Sheet());v.sync(n);
        if(!v.loaded)Bookmarks.read(n,v);
        return v;
    }
    @EventBusSubscriber(modid=ARGlasses.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static class Mod {
        @SubscribeEvent public static void shaders(RegisterShadersEvent e){
            Road.program=null;
            try{e.registerShader(new ShaderInstance(e.getResourceProvider(),ARGlasses.id("road"),DefaultVertexFormat.POSITION_TEX_COLOR),v->Road.program=v);}
            catch(Exception ex){LogUtils.getLogger().warn("全息道路着色器不可用，保留基础路面",ex);}
            shader=null;failed=false;Relief.reset();
            try{e.registerShader(new ShaderInstance(e.getResourceProvider(),ARGlasses.id("relief"),DefaultVertexFormat.POSITION_TEX_COLOR),s->shader=s);}
            catch(Exception ex){LogUtils.getLogger().warn("Table shader unavailable",ex);}
        }
    }
    public static void change(ClientLevel l,BlockPos pos){
        if(l==level){Trail.changed(pos);FieldGuide.environmentChanged(pos);}
        if(l==level&&!nearby.isEmpty())dirty.add(ChunkPos.asLong(pos));
    }
    public static void observed(ClientLevel source,int bx,int bz){
        if(level!=source||nearby.isEmpty())return;
        // Live meshes use the block event. Only refresh historical fallback on changed atlas cells.
        if(!source.hasChunk(bx>>4,bz>>4))dirty.add(ChunkPos.asLong(bx>>4,bz>>4));
        for(var plan:plans.values())if(plan.frame==null&&ticks-plan.tick>=6)plan.tick=-100;
    }
    @SubscribeEvent public static void unload(ChunkEvent.Unload e){
        if(e.getLevel()==level&&Trail.goal!=null)Trail.dirty=true;
        if(e.getLevel()==level)Relief.changed(e.getChunk().getPos().x,e.getChunk().getPos().z,true);
    }
    @SubscribeEvent public static void load(ChunkEvent.Load e){
        if(e.getLevel()==level){
            var p=e.getChunk().getPos();dirty.add(p.toLong());
            if(Trail.partial&&Trail.goal!=null&&mc.player!=null&&Math.abs(p.x-mc.player.chunkPosition().x)<4&&Math.abs(p.z-mc.player.chunkPosition().z)<4)Trail.dirty=true;
        }
    }
    static void clear(){
        if(level!=null)dev.arglasses.ui.ClientEvents.selectMapWaypoint(null);
        FieldGuide.clear();Trail.clear();plans.clear();Relief.reset();sheets.clear();nearby.clear();dirty.clear();budget.reset();ticks=0;
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){clear();level=null;}
    @SubscribeEvent public static void tick(ClientTickEvent.Post e){
        if(level!=mc.level){clear();level=mc.level;}
        if(level==null||mc.player==null)return;
        rank=Desk.tier(mc.player);Trail.tick();FieldGuide.updateSession();
        if(++ticks%6==1){
            nearby.clear();
            var here=mc.player.chunkPosition();
            for(int z=-5;z<=5;z++)for(int x=-5;x<=5;x++){
                var c=level.getChunkSource().getChunkNow(here.x+x,here.z+z);
                if(c!=null)for(var be:c.getBlockEntities().values())if(be instanceof Desk.Node n&&!n.isRemoved()
                    && n.getBlockPos().closerToCenterThan(mc.player.position(),Math.max(32,n.size*(1.+(double)n.rim.extra()/n.span)+12))&&n.can(mc.player,DevicePermission.VIEW))nearby.add(n);
            }
            nearby.sort(Comparator.comparingDouble(n->mc.player.distanceToSqr(Vec3.atCenterOf(n.getBlockPos()))));
            sheets.keySet().removeIf(id->nearby.stream().noneMatch(n->n.id.equals(id)));
            if(nearby.stream().noneMatch(Desk.Node::active)&&!Relief.tiles.isEmpty())Relief.reset();
        }
        if(ticks%4==0){
            if(!Relief.tiles.isEmpty()&&!dirty.isEmpty())Relief.update(dirty);
            dirty.clear();
        }
    }
    // Sparse tile plan: enumerate only client chunks plus F8 observations, not a square of unknown cells.
    record Part(int x,int z,double distance){}
    static final class Plan {
        final ArrayList<Part> parts=new ArrayList<>();
        Archive.Frame frame;int x,z,width,tick=-100;
        Desk.Rim edges;
        // Per-view birth is recorded only after upload. LOD swaps and edits retain the visible surface.
        final Map<Long,Integer> visible=new HashMap<>();
        int first(long key){
            Integer start=visible.get(key);
            if(start!=null)return start;
            visible.put(key,ticks);return ticks;
        }
        void update(View v){
            if(frame==v.frame&&x==v.x&&z==v.z&&width==v.width&&v.rim.equals(edges)&&ticks-tick<18)return;
            x=v.x;z=v.z;width=v.width;tick=ticks;
            if(frame!=v.frame||visible.size()>6800)visible.clear();
            parts.clear();frame=v.frame;edges=v.rim;
            visible.keySet().removeIf(id->{
                int dx=(int)(id>>32)*16-v.x,dz=(int)(long)id*16-v.z;
                return dx>=v.left()+v.spanX()||dz>=v.back()+v.spanZ()||dx+16<=v.left()||dz+16<=v.back();
            });
            var keys=new HashSet<Long>();
            int r=min(35,mc.options.renderDistance().get()+3);
            var p=mc.player.chunkPosition();
            for(int j=p.z-r;j<=p.z+r;j++)for(int i=p.x-r;i<=p.x+r;i++)
                if(level.hasChunk(i,j))keys.add(MapAtlas.key(i,j));
            var a=MapAtlas.current();if(a!=null&&a.ready())keys.addAll(a.observedChunks());
            for(long key:frame==null?keys:frame.pages().keySet()){
                int cx=(int)(key>>32),cz=(int)key;
                int dx=cx*16+8-x,dz=cz*16+8-z;
                if(dx+8>v.left()&&dz+8>v.back()&&dx-8<v.left()+v.spanX()&&dz-8<v.back()+v.spanZ())parts.add(new Part(cx,cz,hypot(dx,dz)));
            }
            parts.sort(Comparator.comparingDouble(Part::distance));
        }
    }
    static final Map<View,Plan> plans=new WeakHashMap<>();
    static double ease(double t){t=clamp(t,0,1);return t*t*(3-2*t);}
    static double progress(double age,int width){return ease((age-28)/(105+log(width)*5));}
    @SubscribeEvent public static void draw(RenderLevelStageEvent event){
        if(event.getStage()==RenderLevelStageEvent.Stage.AFTER_PARTICLES&&level!=null&&level==mc.level&&ReconCameraRenderer.captureTarget()==null&&!FieldGuide.hidden){Trail.draw(event);FieldGuide.draw(event);}
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES||nearby.isEmpty()||level==null||level!=mc.level||failed)return;
        boolean main=ReconCameraRenderer.captureTarget()==null;
        quality=switch(dev.arglasses.arsenal.ArsenalConfig.QUALITY.get()){case QUALITY->2;case PERFORMANCE->0;default->1;};
        int detail=dev.arglasses.arsenal.ArsenalConfig.DETAIL.get();
        if(detail>0)quality=detail-1;
        long begin=System.nanoTime();
        boolean work=main&&budget.frameDue(begin,15<<quality);
        if(work){
            Relief.begin(level,mc.getFps()>0&&mc.getFps()<14?4:5+quality*2);
            // Submit pending tile work before any blocking draws. Rotate first choice under contention.
            List<Runnable> updates=new ArrayList<>();
            for(var n:nearby){
                if(n.isRemoved()||!n.active()||!n.can(mc.player,DevicePermission.VIEW))continue;
                var sheet=sheet(n);
                updates.add(()->prepare(n,sheet.main,event.getCamera().getPosition()));
                for(var child:sheet.children)if(!child.mini)updates.add(()->prepare(n,child,event.getCamera().getPosition()));
                if(updates.size()>=24)break;
            }
            for(int i=0;i<updates.size();i++)updates.get((int)((Relief.epoch+i)%updates.size())).run();
        }
        draws=particles=0;
        var cam=event.getCamera().getPosition();
        var base=event.getPoseStack().last().pose();
        int old=RenderSystem.getShaderTexture(0);
        var previous=RenderSystem.getShader();
        try{
            RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.enableDepthTest();RenderSystem.disableCull();
            RenderSystem.setShaderTexture(0,InventoryMenu.BLOCK_ATLAS);
            int visible=0;
            for(var n:nearby){
                if(n.isRemoved()||!n.active()||!n.can(mc.player,DevicePermission.VIEW))continue;
                var sheet=sheet(n);
                double age=level.getGameTime()-n.start+event.getPartialTick().getGameTimeDeltaPartialTick(false);
                if(!event.getFrustum().isVisible(new AABB(n.getBlockPos()).inflate(n.size*(1.+(double)n.rim.extra()/n.span)+12)) && age>200)continue;
                if(++visible>6)break;
                double ft=ticks-sheet.fold;
                sheet.main.foldScale=(float)(1-.87*ease(ft/10)*(1-ease((ft-12)/16)));
                for(var v:sheet.children)if(!v.mini)terrain(n,v,base,cam,age,work,false);
                terrain(n,sheet.main,base,cam,age,work,true);
                signals(n,sheet,event,cam,age);
            }
        }catch(RuntimeException ex){
            failed=true;Relief.reset();LogUtils.getLogger().error("Table rendering suspended",ex);
        }finally{
            VertexBuffer.unbind();RenderSystem.setShaderTexture(0,old);
            RenderSystem.setShader(()->previous);RenderSystem.setShaderColor(1,1,1,1);
            RenderSystem.enableCull();RenderSystem.depthMask(true);RenderSystem.disableBlend();
            if(work)budget.account(begin,System.nanoTime(),.35);
        }
    }
    static void prepare(Desk.Node n,View v,Vec3 cam){
        var plan=plans.computeIfAbsent(v,k->new Plan());plan.update(v);
        v.focus(n,cam);v.tier(n,cam);int bottom=v.bottom(n),top=v.ceiling(n);
        if(v.lod>=2)Relief.grantCoarse();
        int visited=0;
        for(Part p:plan.parts){
            if(++visited>1500+rank*400||System.nanoTime()>=Relief.deadline||Relief.reads<=0&&Relief.uploads<=0)break;
            Relief.request(new Relief.Key(p.x,p.z,v.lodAt(p),bottom,top,v.frame),true);
        }
    }
    static void terrain(Desk.Node n,View v,Matrix4f base,Vec3 cam,double age,boolean work,boolean main){
        var plan=plans.computeIfAbsent(v,k->new Plan());plan.update(v);
        var table=new Matrix4f(RenderSystem.getModelViewMatrix()).mul(base).mul(v.transform(n,cam));
        var real=new Matrix4f(RenderSystem.getModelViewMatrix()).mul(base);
        int lod=v.lod<0?v.tier(n,cam):v.lod,floor=v.bottom(n),ceil=v.ceiling(n);
        int known=0,history=0,lo=Integer.MAX_VALUE,hi=Integer.MIN_VALUE;
        if(ReconCameraRenderer.captureTarget()==null)v.inverse=new Matrix4f(RenderSystem.getProjectionMatrix()).mul(table).invert();
        float radius=(float)(progress(age,n.span)*(v.width*.96+1.62*v.rim.extra()));
        float fade=(float)(1-ease((age-28-105-log(n.span)*5)/24));
        var program=shader!=null?shader:GameRenderer.getPositionTexColorShader();
        var frustum=new org.joml.FrustumIntersection(new Matrix4f(RenderSystem.getProjectionMatrix()).mul(table));
        // 现实覆盖层的裁剪空间和桌面不同。两次绘制共享 GPU 数据，第二次仅提交波前附近的可见分片。
        var realFrustum=main&&fade>0?new org.joml.FrustumIntersection(new Matrix4f(RenderSystem.getProjectionMatrix()).mul(real)):null;
        float realRadius=(float)(progress(age,n.span)*n.span*.72);
        int visited=0;
        for(Part p:plan.parts){
            if(++visited>1500+rank*400)break;
            var k=new Relief.Key(p.x,p.z,v.lodAt(p),floor,ceil,v.frame);
            var t=Relief.tiles.get(k);if(t!=null)t.used=Relief.epoch;
            if(t==null||t.heights==null){
                for(int i=0;i<=3;i++){
                    var alt=Relief.tiles.get(new Relief.Key(p.x,p.z,i,floor,ceil,v.frame));
                    if(alt!=null&&alt.heights!=null){t=alt;break;}
                }
            }
            if(t==null||t.heights==null)continue;
            int x=p.x*16-v.x,z=p.z*16-v.z;
            int cols=max(0,min(x+16,v.left()+v.spanX())-max(x,v.left()))*max(0,min(z+16,v.back()+v.spanZ())-max(z,v.back()));
            if(t.old)history+=min(cols,t.columns);else known+=cols;
            lo=min(lo,t.low);hi=max(hi,t.high);
            if(t.gpu==null||radius<=0||p.distance>radius+12)continue;
            boolean visible=frustum.testAab(x-1,floor-1,z-1,x+17,t.high+2,z+17);
            if(v.half){
                int x0=x-1,z0=z-1,x1=x+17,z1=z+17;
                if(!v.retained(x0,z0)&&!v.retained(x0,z1)&&!v.retained(x1,z0)&&!v.retained(x1,z1)
                    &&(v.section!=3||x0>v.width*.25||z0>v.width*.25||x1< -v.width*.25||z1< -v.width*.25))visible=false;
            }
            float rx=(float)(p.x*16-cam.x),rz=(float)(p.z*16-cam.z);
            boolean overlay=realFrustum!=null&&shader!=null&&!t.old&&abs(rx)<100&&abs(rz)<100
                &&hypot(p.x*16+8-n.center.getX(),p.z*16+8-n.center.getZ())<=realRadius+12
                &&realFrustum.testAab(rx-1,(float)(floor-cam.y-1),rz-1,rx+17,(float)(t.high+2-cam.y),rz+17);
            if(!visible&&!overlay)continue;
            if(shader!=null){
                float built=(float)ease((ticks-plan.first(MapAtlas.key(p.x,p.z))+.5)/19.);
                program.getUniform("Assembly").set((float)v.left(),(float)v.back(),(float)(v.left()+v.spanX()),(float)(v.back()+v.spanZ()));
                if(v.lastMode!=v.mode){v.oldMode=v.lastMode;v.lastMode=v.mode;v.swap=ticks;}
                program.getUniform("Stage").set((float)v.oldMode,(float)v.mode,(float)ease((ticks-v.swap)/9.),built);
                program.getUniform("Field").set((float)x,(float)z,radius,t.old?.64f:1f);
                program.getUniform("Bounds").set(v.width*.5f,v.half?v.section+1f:0f,(float)floor,v.glow);
                program.getUniform("Style").set(v.mode==1?1f:v.mode==2?.49f:0f,v.alpha*(v.mode==1?.8f:1f),(float)age*.05f,0f);
            }else if(p.distance>radius)continue;
            t.gpu.bind();
            if(visible){t.gpu.drawWithShader(new Matrix4f(table).translate(x,0,z),RenderSystem.getProjectionMatrix(),program);draws++;}
            if(overlay){
                RenderSystem.depthMask(false);RenderSystem.enablePolygonOffset();RenderSystem.polygonOffset(-1,-3);
                try{
                    program.getUniform("Field").set((float)(p.x*16-n.center.getX()),(float)(p.z*16-n.center.getZ()),(float)(progress(age,n.span)*n.span*.72),1f);
                    program.getUniform("Bounds").set(n.span*.5f,0f,(float)floor,v.glow);
                    program.getUniform("Style").set(1f,fade,(float)age*.05f,1f);
                    t.gpu.drawWithShader(new Matrix4f(real).translate((float)(p.x*16-cam.x),(float)-cam.y,(float)(p.z*16-cam.z)),RenderSystem.getProjectionMatrix(),program);
                }finally{RenderSystem.disablePolygonOffset();RenderSystem.depthMask(true);}
            }
        }
        VertexBuffer.unbind();v.known=known;v.historic=history;v.lo=lo;v.hi=hi;
    }
    static void signals(Desk.Node n,Sheet s,RenderLevelStageEvent e,Vec3 eye,double age){
        Matrix4f base=e.getPoseStack().last().pose();
        var right=new Vec3(e.getCamera().getLeftVector()).scale(-1);
        var up=new Vec3(e.getCamera().getUpVector());
        var out=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
        var origin=Vec3.atCenterOf(n.getBlockPos()).add(0,.48,0).subtract(eye);
        dot(out,base,origin,right,up,.055+.04*sin(age*.14),0xfa77eeff);
        double fade=1-ease((age-133-log(n.span)*5)/24);
        var v=s.main;
        if(fade>0){
            int count=(int)((quality==3?840:quality==2?640:quality==1?320:128)*fade);
            double progress=progress(age,n.span);
            double core=ease(age/19)*(1-ease((age-33)/55));
            var target=Vec3.atCenterOf(n.center).subtract(eye);
            dot(out,base,origin.add(0,.55,0),right,up,.24*core,0xddcaffff);
            for(int i=0;i<count&&particles<1024;i++,particles++){
                double k=(i*.6180339887)%1,phase=i*2.39996+age*(.066+.07*k)*(1-.45*progress);
                double r=(1-ease(age/22))*(.36+k)*.78+.05+(v.size*.7*progress)*(.4+k*.6);
                double dx=cos(phase),dz=sin(phase),rise=.3+.33*sin(phase*.64+i)+.8*k*(1-progress);
                int rgb=i%13==0?0xc9aca2ff:i%4==0?0xf5d6ffff:0xcb24dcff;
                dot(out,base,origin.add(r*dx,rise,r*dz),right,up,.006+.012*k,rgb);
                if(i%2==0){
                    double range=min(n.span*.71*progress,86)*(.7+.29*k);
                    double xx=range*dx,zz=range*dz;
                    if(abs(xx)>=n.span*.5||abs(zz)>=n.span*.5)continue;
                    int y=height(v,n,n.center.getX()+(int)floor(xx),n.center.getZ()+(int)floor(zz));
                    if(y==Integer.MIN_VALUE)continue;
                    dot(out,base,target.add(xx,y-n.center.getY()+rise*1.8-.45,zz),right,up,.021+.039*k,rgb);
                }
            }
        }
        var views=new ArrayList<>(s.children);views.add(v);
        for(View view:views)if(!view.mini&&view.frame==null){
            Matrix4f m=view.transform(n,eye);
            for(var step:Trail.path)if(step.y>=view.bottom(n)&&step.y<=view.ceiling(n)+1){
                var loc=m.transformPosition((float)(step.x-view.x),(float)step.y,(float)(step.z-view.z),new org.joml.Vector3f());
                if(view.inside(step.x-view.x,step.z-view.z))
                    dot(out,base,new Vec3(loc).add(0,.017,0),right,up,.012,0xef84ffff);
            }
            pin(out,base,m,view,mc.player.position(),right,up,0xffffc157);
            var bird=dev.arglasses.client.camera.ReconWindow.selected(mc);
            if(bird!=null)pin(out,base,m,view,bird.position(),right,up,0xff74ffad);
            var atlas=MapAtlas.current();
            if(atlas!=null)for(var mark:atlas.marks())pin(out,base,m,view,Vec3.atCenterOf(mark.pos()),right,up,0xffef75ff);
            if(FieldGuide.layer&&!FieldGuide.hidden&&Trail.equipped())for(var blip:FieldGuide.mapPins())if(blip.pos().y>=view.bottom(n)&&blip.pos().y<=view.ceiling(n)+1)
                pin(out,base,m,view,blip.pos(),right,up,blip.rgb()|0xff000000);
            if(s.selected!=null)pin(out,base,m,view,Vec3.atCenterOf(s.selected),right,up,0xffffffff);
            for(var track:ArsenalClient.missions()){
                var c=Vec3.atCenterOf(track.state().center());
                pin(out,base,m,view,c,right,up,0xffff7168);
                for(var u:track.state().units()){
                    double t=track.age(0);
                    if(t>=u.start()&&t<u.doneFiring()+22)pin(out,base,m,view,c.add(u.position(t,track.state().stopAt())),right,up,0xffff9950);
                }
            }
            if(view==v)for(var sub:s.children)pin(out,base,m,v,new Vec3(sub.x,n.center.getY(),sub.z),right,up,0xff46f3ff);
        }
        RenderSystem.setShader(GameRenderer::getPositionColorShader);RenderSystem.depthMask(false);
        BufferUploader.drawWithShader(out.buildOrThrow());RenderSystem.depthMask(true);
    }
    static void pin(BufferBuilder b,Matrix4f base,Matrix4f m,View v,Vec3 p,Vec3 right,Vec3 up,int rgb){
        if(!v.inside(p.x-v.x,p.z-v.z))return;
        var a=m.transformPosition((float)(p.x-v.x),(float)p.y,(float)(p.z-v.z),new org.joml.Vector3f());
        dot(b,base,new Vec3(a).add(0,.06,0),right,up,.034,rgb);
    }
    static void dot(BufferBuilder b,Matrix4f m,Vec3 p,Vec3 right,Vec3 up,double r,int c){
        for(int i=0;i<4;i++){
            double x=i==0||i==3?-r:r,y=i<2?-r:r;
            b.addVertex(m,(float)(p.x+x*right.x+y*up.x),(float)(p.y+x*right.y+y*up.y),(float)(p.z+x*right.z+y*up.z)).setColor(c);
        }
    }
    static int height(View v,Desk.Node n,int x,int z){
        var t=Relief.tiles.get(new Relief.Key(x>>4,z>>4,v.lodAt(new Part(x>>4,z>>4,hypot((x&~15)+8-v.x,(z&~15)+8-v.z))),v.bottom(n),v.ceiling(n),v.frame));
        return t==null||t.heights==null?Integer.MIN_VALUE:t.heights[(x&15)+16*(z&15)];
    }
}
