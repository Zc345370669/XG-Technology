package dev.arglasses.reconbird.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.arglasses.client.camera.ReconWindow;
import dev.arglasses.client.map.MapMeshes;
import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.core.scheduler.MapPerformance;
import dev.arglasses.client.map.MapAtlas;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.ui.ClientEvents;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/** 全息地图使用地表样本网格和透视射线命中。路线与全部标记通过同一个三维相机投影。 */
public final class HologramMapScreen extends Screen {
    public enum Command { OPEN, TOP, PLAYER, BIRD }
    private record Surface(HologramProjection.Point a,HologramProjection.Point b,
                           HologramProjection.Point c,HologramProjection.Point d,int color,boolean legacy) {}
    private record Face(HologramProjection.Projected a,HologramProjection.Projected b,
                        HologramProjection.Projected c,HologramProjection.Projected d,int color,double depth) {}
    private static final int[] COLORS={0xff7cffff,0xffffc46e,0xffff7396,0xff9ef193,0xffb1adff,0xffffffff};
    private static final String[] ICONS={"◇","□","⚑","↑","⊕","△"};

    private final ClientLevel world;
    private final MapAtlas atlas;
    private Command initial;
    private double x,y,z, yaw,pitch,zoom,heightScale;
    private int layers;
    private boolean follow, initialized, rotating, panning, moveMark, infoBird;
    private int selected=-1, style;
    private int viewRight, side, buttonWidth, scrollTop;
    private EditBox name;
    private Component status=Component.empty();
    private final List<Surface> surfaces=new ArrayList<>();
    private final List<Face> faces=new ArrayList<>();
    private HologramProjection projection;
    private VertexBuffer terrainBuffer, gridBuffer;
    private boolean terrainReady,gridReady;
    private record ViewKey(HologramProjection projection,double x,double y,double z,int radius,int layers,int stage,
                           long revision,int settings) {}
    private ViewKey buffered;
    private int uploads, observed;
    private long nextMeshScan;
    private MapMeshes.Cell[] coverage=new MapMeshes.Cell[0];
    private final int[] lodCounts=new int[5];
    private final LinkedHashMap<Long,Integer> previousLods=new LinkedHashMap<>(64,.75f,true);
    private double velocityX,velocityZ,velocityYaw,velocityPitch;
    private long motionAt;
    private static final List<int[]> CHUNK_ORDER=chunkOrder();
    private static List<int[]> chunkOrder() {
        var offsets=new ArrayList<int[]>();
        for (int z=-17;z<=17;z++) for (int x=-17;x<=17;x++) offsets.add(new int[]{x,z});
        offsets.sort(Comparator.comparingInt(p -> p[0]*p[0]+p[1]*p[1]));
        return List.copyOf(offsets);
    }

    public HologramMapScreen(Command initial) {
        super(label("title"));
        var mc=Minecraft.getInstance();
        this.world=mc.level;
        this.atlas=MapAtlas.current();
        this.initial=initial;
    }

    private static Component label(String name) { return Component.translatable("map.arglasses."+name); }

    @Override protected void init() {
        viewRight=width>=360?width-135:width-103;
        side=viewRight+5;
        buttonWidth=width-side-5;
        scrollTop=height<240?23:37;
        name=new EditBox(font,side,scrollTop+116,buttonWidth,16,label("name"));
        name.setMaxLength(48);
        name.setHint(label("name"));
        if (selected>=0 && atlas!=null && selected<atlas.marks().size()) name.setValue(atlas.marks().get(selected).name());
        addRenderableWidget(name);
        row("player","bird",0,b -> focusPlayer(),b -> focusBird());
        row("top","reset",1,b -> pitch=pitch>1.55?.78:Math.PI/2,b -> { yaw=.66; pitch=.78; zoom=heightScale=1; focusPlayer(); });
        row("low","high",2,b -> heightScale=Math.max(.3,heightScale-.2),b -> heightScale=Math.min(2.6,heightScale+.2));
        row("water","structures",3,b -> layers^=1,b -> layers^=2);
        row("path","trace",4,b -> layers^=4,b -> layers^=8);
        row("units","erase",5,b -> layers^=16,b -> clearMap());
        row("rename","style",8,b -> updateMark(),b -> { style=(style+1)%COLORS.length; updateMark(); });
        row("move","delete",9,b -> moveMark=selected>=0,b -> { if(atlas!=null) atlas.removeMark(selected); selected=-1; name.setValue(""); });
        row("guide","send",10,b -> guide(),b -> route(false));
        row("route","stop",11,b -> route(true),b -> {
            ClientEvents.selectMapWaypoint(null);
            BirdCameraView.command(minecraft,dev.arglasses.reconbird.network.WheelCommandPayload.HOVER);
        });
        row("settings","close",12,b -> minecraft.setScreen(new MapSettingsScreen(this)),b -> onClose());
    }

    private void row(String first,String second,int i,Consumer<Button> a,Consumer<Button> b) {
        int h=Math.clamp((height-scrollTop-6)/13,12,18), half=(buttonWidth-2)/2, ty=scrollTop+i*h;
        addRenderableWidget(Button.builder(label(first),a::accept).bounds(side,ty,half,h-1).build());
        addRenderableWidget(Button.builder(label(second),b::accept).bounds(side+half+2,ty,buttonWidth-half-2,h-1).build());
        if (i==5) name.setY(ty+h+2);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float t) {
        int opacity=(int)(FusionConfig.MAP_BACKGROUND.get()*255);
        g.fill(0,0,width,height,opacity<<24|0x071b24);
        g.fill(3,3,viewRight,height-3,opacity<<24|0x112430);
        if (MapPerformance.stage()==0)
            for (int k=17;k<height;k+=8) g.fill(4,k,viewRight-1,k+1,0x126693a9);
    }

    @Override public void tick() {
        if (world!=minecraft.level || minecraft.player==null || !minecraft.player.isAlive()
                || Equipment.kind(Equipment.worn(minecraft.player))==null) {
            onClose();
            return;
        }
        if (atlas==null || !atlas.ready()) return;
        if (!initialized) {
            var view=atlas.view();
            yaw=view.yaw(); pitch=view.pitch(); zoom=view.zoom(); heightScale=view.height(); layers=view.layers(); follow=view.follow();
            var p=minecraft.player.position();
            x=p.x; y=p.y; z=p.z;
            initialized=true;
            switch(initial) {
                case TOP -> pitch=Math.PI/2;
                case PLAYER -> focusPlayer();
                case BIRD -> focusBird();
                default -> { }
            }
        }
        if (follow) {
            var p=minecraft.player.position();
            x=follow(x,p.x,.34); y=follow(y,p.y,.19); z=follow(z,p.z,.34);
        }
    }

    private static double follow(double from,double to,double speed) {
        return Math.abs(from-to)<.025 ? to : from+(to-from)*speed;
    }

    @Override public void render(GuiGraphics g,int mx,int my,float dt) {
        long start=System.nanoTime();
        super.render(g,mx,my,dt);
        g.drawString(font,getTitle(),9,10,0xff9ef4ff,false);
        if (!initialized || minecraft.level==null) {
            g.drawString(font,label("loading"),10,25,0xff95cbd8,false);
            return;
        }
        var player=minecraft.player;
        var bird=BirdCameraView.ownedBird(minecraft);
        g.drawString(font,String.format(Locale.ROOT,"%s  %d / %d / %d",world.dimension().location(),
                player.getBlockX(),player.getBlockY(),player.getBlockZ()),9,height-38,0xffb8eced,false);
        g.drawString(font,status,9,height-25,0xfff9d894,false);
        g.drawString(font,label("hint"),9,height-13,0xff79aebb,false);
        updateMotion(start);
        double opening=Math.min(1,(start-entered)/2e8);
        projection=new HologramProjection(viewRight*.5,(height-12)*.5, Math.min(viewRight,height)*2.35,
                122/zoom/Math.max(.72,opening),yaw,pitch,heightScale*FusionConfig.MAP_HEIGHT.get());
        mesh();
        g.enableScissor(4,25,viewRight-2,height-42);
        drawMesh(g);
        if ((layers&8)!=0 && FusionConfig.MAP_TRAIL.get()) {
            drawLine(g,atlas.history(),0x8876d9ff);
            if (bird!=null) {
                drawLine(g,bird.trackedPatrolRoute(),0xddf0bb64);
                bird.telemetryWaypoint().ifPresent(dst -> drawLine(g,List.of(bird.position(),dst),0xfff8d27a));
            }
        }
        var partial=minecraft.getTimer().getGameTimeDeltaPartialTick(false);
        playerMarker(g,player.getPosition(partial),player.getViewYRot(partial),0xff78ffd1,false);
        if (bird!=null) playerMarker(g,bird.getPosition(partial),bird.getViewYRot(partial),0xffa2e9ff,true);
        if ((layers&16)!=0) renderUnits(g);
        List<MapAtlas.Mark> marks=atlas.marks();
        for (int i=0;i<marks.size();i++) {
            var mark=marks.get(i);
            var point=projection.project(local(Vec3.atBottomCenterOf(mark.pos())));
            if (valid(point)) {
                g.drawCenteredString(font,ICONS[mark.style()],(int)point.x(),(int)point.y()-9,COLORS[mark.style()]);
                g.drawCenteredString(font,mark.name(),(int)point.x(),(int)point.y()+3,i==selected?0xfffff6ae:COLORS[mark.style()]);
            }
        }
        g.disableScissor();
        ReconWindow.drawMapInset(g,viewRight,height);
        if (selected>=0 && selected<marks.size()) {
            var point=marks.get(selected).pos();
            g.drawString(font,String.format(Locale.ROOT,"%d / %d / %d  ·  %.0fm",point.getX(),point.getY(),point.getZ(),
                    player.position().distanceTo(Vec3.atCenterOf(point))),
                    9,height-51,0xfffce4a3,false);
        }
        g.drawString(font,String.format(Locale.ROOT,"LOD %d/%d/%d/%d/%d   %s %d",lodCounts[0],lodCounts[1],lodCounts[2],
                lodCounts[3],lodCounts[4],label("budget").getString(),MapPerformance.stage()),9,24,0xff9cc6ce,false);
        MapPerformance.map(start,System.nanoTime(),faces.size(),uploads,observed,atlas.meshes().workMillis(),atlas.meshes().backlog());
        if (mx>4 && mx<viewRight-4 && my>40 && my<height-44) {
            for (var mark:marks) {
                var pos=mark.pos();
                var point=projection.project(local(Vec3.atBottomCenterOf(pos)));
                if (Math.hypot(point.x()-mx,point.y()-my)>12) continue;
                var coordinates=String.format(Locale.ROOT,"%d / %d / %d  ·  %.1fm",pos.getX(),pos.getY(),pos.getZ(),
                        player.position().distanceTo(Vec3.atBottomCenterOf(pos)));
                g.renderTooltip(font,List.of(Component.literal(mark.name()).getVisualOrderText(),Component.literal(coordinates).getVisualOrderText()),mx,my);
                break;
            }
        }
        if (infoBird && bird!=null) {
            var text=Component.translatable("map.arglasses.task."+bird.telemetryTask().toLowerCase(Locale.ROOT))
                    .append(String.format(Locale.ROOT,"  Y%.0f / %.0fm",bird.getY(),player.distanceTo(bird)))
                    .append(bird.telemetryEnergy()>=0? " · "+bird.telemetryEnergy()+"%":"");
            g.drawString(font,text,10,37,0xffaff9f1,false);
        }
    }
    private final long entered=System.nanoTime();

    private void updateMotion(long now) {
        double elapsed=Math.clamp((now-motionAt)/1e9,0,.045);
        motionAt=now;
        if (rotating || panning) return;
        double decay=Math.pow(.015,elapsed/(.45+FusionConfig.MAP_INERTIA.get()));
        if (Math.abs(velocityX)+Math.abs(velocityZ)+Math.abs(velocityYaw)+Math.abs(velocityPitch)<.025) {
            clearMotion();
            return;
        }
        if (!follow) { x+=velocityX*elapsed; z+=velocityZ*elapsed; }
        yaw=Math.IEEEremainder(yaw+velocityYaw*elapsed,2*Math.PI);
        pitch=Math.clamp(pitch+velocityPitch*elapsed,.16,Math.PI/2);
        velocityX*=decay; velocityZ*=decay; velocityYaw*=decay; velocityPitch*=decay;
    }

    private void clearMotion() { velocityX=velocityZ=velocityYaw=velocityPitch=0; }

    private static int regionStart(int index,int offset) { return (index+offset)*16; }

    private void mesh() {
        long now=System.nanoTime();
        var config=FusionConfig.MAP_QUALITY.get();
        int stage=config==FusionConfig.MapQuality.ULTRA?0:MapPerformance.stage();
        int radius=Math.min(FusionConfig.MAP_MAX_RANGE.get(),Math.clamp((int)(69/zoom),18,248));
        if (stage>=7) radius=Math.max(18,(int)(radius*(stage==8?.63:.81)));
        int settings=java.util.Objects.hash(config,FusionConfig.MAP_NEAR.get(),FusionConfig.MAP_MID.get(),FusionConfig.MAP_FAR.get(),
                FusionConfig.MAP_DISTANT.get(),FusionConfig.MAP_DETAIL_RANGE.get(),FusionConfig.MAP_WATER.get(),
                FusionConfig.MAP_COLOR.get(),FusionConfig.MAP_SHELL.get(),FusionConfig.MAP_SMOOTH.get(),FusionConfig.MAP_GRID.get(),
                FusionConfig.MAP_GLOW.get());
        var meshes=atlas.meshes();
        meshes.begin(now,stage>=6?4:10,stage>=4?140:65);
        var key=new ViewKey(projection,x,y,z,radius,layers,stage,meshes.sequence(),settings);
        uploads=0;
        boolean rebuild=!key.equals(buffered);
        if (!rebuild && now<nextMeshScan) return;
        nextMeshScan=now+(stage>=4?140_000_000L:65_000_000L);
        int bx=Mth.floor(x)>>4, bz=Mth.floor(z)>>4;
        var active=new ArrayList<MapMeshes.Chunk>();
        var lods=new ArrayList<Integer>();
        for (var offset:CHUNK_ORDER) {
            int offX=offset[0],offZ=offset[1];
            int cx=bx+offX, cz=bz+offZ;
            double dx=regionStart(bx,offX)+8-x, dz=regionStart(bz,offZ)+8-z;
            double distance=Math.hypot(dx,dz);
            if (distance>radius+10) continue;
            var chunk=meshes.get(cx,cz);
            if (chunk==null) continue;
            active.add(chunk);
            lods.add(lod(MapAtlas.key(cx,cz),dx,dz,distance,stage,config));
        }
        while (previousLods.size()>384) previousLods.pollFirstEntry();
        if (!rebuild) return;
        buffered=key;
        surfaces.clear();
        faces.clear();
        observed=0;
        java.util.Arrays.fill(lodCounts,0);
        int span=Math.min(17,(radius+39)/16);
        int minimumX=(bx-span)*16, minimumZ=(bz-span)*16, dimension=(span*2+1)*16;
        int area=dimension*dimension;
        if (coverage.length<area) coverage=new MapMeshes.Cell[area];
        else java.util.Arrays.fill(coverage,null);
        var occupancy=coverage;
        var cells=new ArrayList<MapMeshes.Cell>();
        for (int i=0;i<active.size();i++) {
            int lod=lods.get(i);
            lodCounts[lod]++;
            for (var cell:active.get(i).level(lod)) {
                double vx=cell.x()+cell.step()*.5-x, vz=cell.z()+cell.step()*.5-z;
                if (vx*vx+vz*vz>(radius+cell.step())*(radius+cell.step())) continue;
                var center=projection.project(local(cell.x()+cell.step()*.5,cell.y(),cell.z()+cell.step()*.5));
                double margin=20+projection.focal()*cell.step()/Math.max(12,center.depth());
                if (valid(center) && (center.x()<-margin || center.x()>viewRight+margin
                        || center.y()<-margin || center.y()>height+margin)) continue;
                cells.add(cell);
                for (int z=0;z<cell.step();z++) for (int x=0;x<cell.step();x++)
                    occupancy[(cell.z()+z-minimumZ)*dimension+cell.x()+x-minimumX]=cell;
            }
        }
        int edge=Mth.floor(y)-5;
        addFace(local(x-radius,edge,z-radius),local(x+radius,edge,z-radius),
                local(x+radius,edge,z+radius),local(x-radius,edge,z+radius),0x88471d48);
        boolean smooth=FusionConfig.MAP_SMOOTH.get();
        for (var cell:cells) {
            int ax=cell.x(),az=cell.z(), ay=cell.y(), step=cell.step(), color=color(cell,stage);
            var a=local(ax,corner(occupancy,dimension,minimumX,minimumZ,cell,ax,az,smooth),az);
            var b=local(ax+step,corner(occupancy,dimension,minimumX,minimumZ,cell,ax+step,az,smooth),az);
            var c=local(ax+step,corner(occupancy,dimension,minimumX,minimumZ,cell,ax+step,az+step,smooth),az+step);
            var d=local(ax,corner(occupancy,dimension,minimumX,minimumZ,cell,ax,az+step,smooth),az+step);
            surfaces.add(new Surface(a,b,c,d,color,cell.legacy()));
            addFace(a,b,c,d,color);
            observed+=step*step;
            if (cell.legacy()) continue;
            stitch(occupancy,dimension,minimumX,minimumZ,ax,az,1,0,0,-1,step,ay,color);
            stitch(occupancy,dimension,minimumX,minimumZ,ax+step,az,0,1,0,0,step,ay,color);
            stitch(occupancy,dimension,minimumX,minimumZ,ax,az+step,1,0,0,0,step,ay,color);
            stitch(occupancy,dimension,minimumX,minimumZ,ax,az,0,1,-1,0,step,ay,color);
            if ((layers&2)!=0 && FusionConfig.MAP_SHELL.get() && stage<8 && (stage<3 ||
                    Math.hypot(ax-x,az-z)<FusionConfig.MAP_DETAIL_RANGE.get()*.66))
                for (var side:cell.exterior()) exterior(ax,az,side,color);
        }
        faces.sort(Comparator.comparingDouble(Face::depth).reversed());
        upload();
    }

    private int lod(long key,double dx,double dz,double distance,int stage,FusionConfig.MapQuality config) {
        if (config==FusionConfig.MapQuality.ULTRA) return 0;
        var point=projection.project(new HologramProjection.Point(dx,0,dz));
        double px=projection.focal()/Math.max(1,point.depth());
        double near=FusionConfig.MAP_DETAIL_RANGE.get()*(stage>=7?.72:1);
        int slot=distance<near?0:distance<near*1.65?1:distance<near*2.55?2:3;
        int desired=switch(config) {
            case LOW -> Math.min(4,slot+2);
            case MEDIUM -> Math.min(4,slot+1);
            case HIGH -> slot;
            case CUSTOM -> switch(slot) {
                case 0 -> FusionConfig.MAP_NEAR.get();
                case 1 -> FusionConfig.MAP_MID.get();
                case 2 -> FusionConfig.MAP_FAR.get();
                default -> FusionConfig.MAP_DISTANT.get();
            };
            default -> Math.max(slot,px>3.7?0:px>1.9?1:px>1.05?2:px>.63?3:4);
        };
        if (slot>=2 && stage>=2) desired=Math.min(4,desired+(stage>=8?2:1));
        if (stage>=8 && zoom<1.25 && distance>20) desired=Math.max(1,desired);
        Integer last=previousLods.get(key);
        if (last!=null && last!=desired && (Math.abs(distance-near)<1.4 || Math.abs(distance-near*1.65)<1.4 ||
                Math.abs(distance-near*2.55)<1.4)) return last;
        previousLods.put(key,desired);
        return desired;
    }

    private static MapMeshes.Cell cellAt(MapMeshes.Cell[] cells,int size,int minX,int minZ,int x,int z) {
        int i=x-minX,j=z-minZ;
        return i<0||j<0||i>=size||j>=size?null:cells[j*size+i];
    }

    private static double corner(MapMeshes.Cell[] cells,int size,int minX,int minZ,MapMeshes.Cell base,int x,int z,boolean smooth) {
        if (!smooth || base.legacy() || base.step()!=1) return base.y();
        int low=Integer.MAX_VALUE,high=Integer.MIN_VALUE,total=0;
        for (int dz=-1;dz<=0;dz++) for (int dx=-1;dx<=0;dx++) {
            var cell=cellAt(cells,size,minX,minZ,x+dx,z+dz);
            if (cell==null || cell.step()!=1 || cell.legacy() || cell.material()==MapAtlas.WATER) return base.y();
            low=Math.min(low,cell.y()); high=Math.max(high,cell.y()); total+=cell.y();
        }
        return high-low<=1?total*.25:base.y();
    }

    private void stitch(MapMeshes.Cell[] cells,int size,int minX,int minZ,int x,int z,int dx,int dz,int nx,int nz,
                        int step,int top,int color) {
        int floor=top,start=0;
        for (int i=0;i<=step;i++) {
            var neighbor=i==step?null:cellAt(cells,size,minX,minZ,x+i*dx+nx,z+i*dz+nz);
            int next=neighbor==null || neighbor.legacy()?top:Math.min(top,neighbor.y());
            if (i!=0 && next!=floor && floor<top) addFace(local(x+start*dx,top,z+start*dz),local(x+i*dx,top,z+i*dz),
                    local(x+i*dx,floor,z+i*dz),local(x+start*dx,floor,z+start*dz),0xd1000000|((color&0x00fefefe)>>>1));
            if (next!=floor) { start=i; floor=next; }
        }
    }

    private void exterior(int x,int z,MapAtlas.Facade side,int color) {
        int y=side.y(), shade=0xe7000000|mix(color,side.color(),.6);
        switch (side.direction()) {
            case 4 -> addFace(local(x,y,z),local(x+1,y,z),local(x+1,y,z+1),local(x,y,z+1),shade);
            case 0 -> addFace(local(x,y,z),local(x+1,y,z),local(x+1,y+1,z),local(x,y+1,z),shade);
            case 2 -> addFace(local(x,y,z+1),local(x+1,y,z+1),local(x+1,y+1,z+1),local(x,y+1,z+1),shade);
            case 3 -> addFace(local(x,y,z),local(x,y,z+1),local(x,y+1,z+1),local(x,y+1,z),shade);
            case 1 -> addFace(local(x+1,y,z),local(x+1,y,z+1),local(x+1,y+1,z+1),local(x+1,y+1,z),shade);
            default -> { }
        }
    }

    private int color(MapMeshes.Cell cell,int stage) {
        if (cell.legacy()) return 0xd5735a43;
        if (cell.material()==MapAtlas.WATER && (layers&1)!=0 && FusionConfig.MAP_WATER.get()) return 0xe22766a9;
        int shade=cell.discovery()==MapAtlas.BIRD?0x378293:0x286376;
        if (cell.material()==MapAtlas.STRUCTURE && (layers&2)!=0) shade=0x408a88;
        if (cell.material()==MapAtlas.PATH && (layers&4)!=0) shade=0x709685;
        if (FusionConfig.MAP_COLOR.get()) shade=mix(shade,cell.rgb(),stage>0?.51:.49+FusionConfig.MAP_GLOW.get()*.11);
        return 0xee000000|shade;
    }

    private static int mix(int first,int second,double amount) {
        int result=0;
        for (int shift=0;shift<=16;shift+=8) {
            int a=first>>shift&255, b=second>>shift&255;
            result|=(int)(a+(b-a)*amount)<<shift;
        }
        return result;
    }

    private void addFace(HologramProjection.Point a,HologramProjection.Point b,HologramProjection.Point c,
                         HologramProjection.Point d,int color) {
        var pa=projection.project(a);var pb=projection.project(b);var pc=projection.project(c);var pd=projection.project(d);
        if (valid(pa)&&valid(pb)&&valid(pc)&&valid(pd))
            faces.add(new Face(pa,pb,pc,pd,color,(pa.depth()+pb.depth()+pc.depth()+pd.depth())*.25));
    }

    private void upload() {
        BufferUploader.reset();
        var identity=new Matrix4f();
        var mesh=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
        for (Face f:faces) {
            vertex(mesh,identity,f.a(),f.color()); vertex(mesh,identity,f.b(),f.color());
            vertex(mesh,identity,f.c(),f.color()); vertex(mesh,identity,f.d(),f.color());
        }
        var built=mesh.build();
        terrainReady=built!=null;
        if (built!=null) {
            if (terrainBuffer==null) terrainBuffer=new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
            terrainBuffer.bind();
            terrainBuffer.upload(built);
            uploads++;
        }
        gridReady=false;
        double opacity=FusionConfig.MAP_GRID.get();
        if (opacity>0) {
            var grid=Tesselator.getInstance().begin(VertexFormat.Mode.DEBUG_LINES,DefaultVertexFormat.POSITION_COLOR);
            for (Surface s:surfaces) {
                var a=projection.project(s.a);var b=projection.project(s.b);var c=projection.project(s.c);var d=projection.project(s.d);
                int ink=(int)((s.legacy?96:150)*opacity)<<24|(s.legacy?0xdcac7c:0x68cedb);
                segment(grid,identity,a,b,ink); segment(grid,identity,b,c,ink);
                segment(grid,identity,c,d,ink); segment(grid,identity,d,a,ink);
            }
            var lines=grid.build();
            if (lines!=null) {
                if (gridBuffer==null) gridBuffer=new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
                gridReady=true;
                gridBuffer.bind();
                gridBuffer.upload(lines);
                uploads++;
            }
        }
        VertexBuffer.unbind();
    }

    private void drawMesh(GuiGraphics g) {
        g.flush();
        BufferUploader.reset();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        try {
            var pose=new Matrix4f(RenderSystem.getModelViewMatrix()).mul(g.pose().last().pose());
            if (terrainReady) {
                terrainBuffer.bind();
                terrainBuffer.drawWithShader(pose,RenderSystem.getProjectionMatrix(),GameRenderer.getPositionColorShader());
            }
            if (gridReady) {
                gridBuffer.bind();
                gridBuffer.drawWithShader(pose,RenderSystem.getProjectionMatrix(),GameRenderer.getPositionColorShader());
            }
        } finally {
            BufferUploader.reset();
            VertexBuffer.unbind();
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    private void drawLine(GuiGraphics g,List<Vec3> points,int color) {
        if (points.size()<2) return;
        g.flush();
        RenderSystem.enableBlend(); RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var lines=Tesselator.getInstance().begin(VertexFormat.Mode.DEBUG_LINES,DefaultVertexFormat.POSITION_COLOR);
        var mat=g.pose().last().pose();
        for(int i=1;i<points.size();i++)
            segment(lines,mat,projection.project(local(points.get(i-1))),projection.project(local(points.get(i))),color);
        var built=lines.build(); if(built!=null) BufferUploader.drawWithShader(built);
        RenderSystem.disableBlend();
    }

    private static void segment(BufferBuilder b,Matrix4f m,HologramProjection.Projected a,HologramProjection.Projected c,int color) {
        if (valid(a)&&valid(c)) { vertex(b,m,a,color); vertex(b,m,c,color); }
    }
    private static boolean valid(HologramProjection.Projected a) { return Double.isFinite(a.x()) && Double.isFinite(a.y()); }
    private static void vertex(BufferBuilder b,Matrix4f m,HologramProjection.Projected p,int color) {
        b.addVertex(m,(float)p.x(),(float)p.y(),0).setColor(color);
    }

    private void playerMarker(GuiGraphics g,Vec3 point,float heading,int color,boolean bird) {
        var p=projection.project(local(point));
        if (!valid(p)) return;
        var q=projection.project(local(point.add(Vec3.directionFromRotation(0,heading).scale(2.4))));
        g.drawCenteredString(font,bird?"◇":"▲",(int)p.x(),(int)p.y()-4,color);
        if (valid(q)) drawLine(g,List.of(point,point.add(Vec3.directionFromRotation(0,heading).scale(2.4))),color);
        var entity=bird?BirdCameraView.ownedBird(minecraft):minecraft.player;
        if (entity!=null && entity.getDeltaMovement().horizontalDistanceSqr()>.009 && MapPerformance.stage()<7) {
            var velocity=entity.getDeltaMovement().scale(9);
            drawLine(g,List.of(point,point.add(velocity)),bird?0x99f0b369:0x9988caff);
        }
    }

    private void renderUnits(GuiGraphics g) {
        for (var unit:atlas.units()) {
            var p=projection.project(local(unit.position()));
            if (valid(p)) g.drawCenteredString(font,unit.label(),(int)p.x(),(int)p.y()-5,unit.color());
        }
    }

    private HologramProjection.Point local(double px,double py,double pz) { return new HologramProjection.Point(px-x,py-y,pz-z); }
    private HologramProjection.Point local(Vec3 p) { return local(p.x,p.y,p.z); }

    private BlockPos at(double mx,double my) {
        if (projection==null) return null;
        var ray=projection.ray(mx,my);
        double best=Double.POSITIVE_INFINITY;
        boolean known=false;
        for (Surface s:surfaces) {
            double t=Math.min(ray.triangle(s.a,s.b,s.c),ray.triangle(s.a,s.c,s.d));
            if (t<best) { best=t; known=!s.legacy; }
        }
        if (!known || !Double.isFinite(best)) return null;
        var hit=ray.at(best);
        var tile=atlas.tile(Mth.floor(hit.x()+x),Mth.floor(hit.z()+z));
        return tile==null?null:new BlockPos(tile.x(),tile.y(),tile.z());
    }

    @Override public boolean mouseClicked(double mx,double my,int button) {
        if (super.mouseClicked(mx,my,button)) return true;
        if (projection==null || mx>viewRight || my<24 || my>height-41) return false;
        if (button==1) { clearMotion(); rotating=true; return true; }
        if (button==2) { clearMotion(); panning=true; follow=false; return true; }
        if (button!=0) return false;
        if (hasShiftDown() || moveMark) {
            var point=at(mx,my);
            if (point==null) { status=label("unknown"); return true; }
            var current=atlas.marks();
            if (!moveMark) {
                if (atlas.putMark(new MapAtlas.Mark(point,label("waypoint").getString()+" "+(current.size()+1),0),-1)) select(current.size());
            } else if (selected>=0 && selected<current.size()) {
                var mark=current.get(selected); atlas.putMark(new MapAtlas.Mark(point,mark.name(),mark.style()),selected);
                moveMark=false;
            }
            return true;
        }
        var bird=BirdCameraView.ownedBird(minecraft);
        if (bird!=null) {
            var projected=projection.project(local(bird.position()));
            if (Math.hypot(mx-projected.x(),my-projected.y())<9) { infoBird=!infoBird; return true; }
        }
        var marks=atlas.marks();
        for (int i=0;i<marks.size();i++) {
            var p=projection.project(local(Vec3.atBottomCenterOf(marks.get(i).pos())));
            if (Math.hypot(mx-p.x(),my-p.y())<12) { select(i); return true; }
        }
        return false;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if (rotating) {
            yaw=Math.IEEEremainder(yaw+dx*.013,2*Math.PI); pitch=Math.clamp(pitch+dy*.012,.16,Math.PI/2);
            velocityYaw=dx*.10*FusionConfig.MAP_INERTIA.get();
            velocityPitch=dy*.08*FusionConfig.MAP_INERTIA.get();
            return true;
        }
        if (panning) {
            double rate=.38/zoom;
            double moveX=(-Math.cos(yaw)*dx-Math.sin(yaw)*dy)*rate;
            double moveZ=(Math.sin(yaw)*dx-Math.cos(yaw)*dy)*rate;
            this.x+=moveX; this.z+=moveZ;
            velocityX=moveX*8*FusionConfig.MAP_INERTIA.get();
            velocityZ=moveZ*8*FusionConfig.MAP_INERTIA.get();
            return true;
        }
        return super.mouseDragged(x,y,button,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button) {
        if (button==1) rotating=false;
        if (button==2) panning=false;
        return super.mouseReleased(x,y,button);
    }
    @Override public boolean mouseScrolled(double mx,double my,double sx,double sy) {
        if (mx>viewRight) return super.mouseScrolled(mx,my,sx,sy);
        zoom=Math.clamp(zoom*Math.pow(1.12,sy),.26,4.0); return true;
    }

    private void select(int index) {
        selected=index; var mark=atlas.marks().get(index); name.setValue(mark.name()); style=mark.style();
    }
    private void updateMark() {
        if (atlas==null || selected<0 || selected>=atlas.marks().size()) return;
        var mark=atlas.marks().get(selected);
        String text=name.getValue().strip();
        if (!text.isEmpty()) atlas.putMark(new MapAtlas.Mark(mark.pos(),text,style),selected);
    }
    private void guide() {
        if (atlas!=null && selected>=0 && selected<atlas.marks().size()) {
            var position=atlas.marks().get(selected).pos();
            ClientEvents.selectMapWaypoint(position);
            status=Component.translatable("map.arglasses.guide_set",Math.round(minecraft.player.position().distanceTo(Vec3.atBottomCenterOf(position))));
        }
    }
    private void route(boolean multiple) {
        if (atlas==null || BirdCameraView.ownedBird(minecraft)==null) { status=label("no_bird"); return; }
        var marks=atlas.marks();
        if (marks.isEmpty() || !multiple && (selected<0 || selected>=marks.size())) return;
        var chosen=multiple?marks.subList(0,Math.min(16,marks.size())):List.of(marks.get(selected));
        var points=chosen.stream().map(mark->Vec3.atBottomCenterOf(mark.pos()).add(0,6,0)).toList();
        if (multiple) BirdCameraView.assignRoute(minecraft,points);
        else BirdCameraView.navigateTo(minecraft,points.getFirst());
        status=label("sent");
    }

    private void focusPlayer() { clearMotion(); follow=true; if(minecraft.player!=null) {var p=minecraft.player.position();x=p.x;y=p.y;z=p.z;} }
    private void focusBird() {
        var bird=BirdCameraView.ownedBird(minecraft);
        if (bird==null) { status=label("no_bird"); return; }
        clearMotion(); follow=false; x=bird.getX(); y=bird.getY()-5; z=bird.getZ(); infoBird=true;
    }
    private void clearMap() {
        if(atlas==null || !atlas.ready()) return;
        minecraft.setScreen(new ConfirmScreen(accepted -> {
            if(accepted) { atlas.clear(); selected=-1; }
            minecraft.setScreen(this);
        },label("erase"),label("erase_confirm")));
    }
    @Override public void removed() {
        if (terrainBuffer!=null) terrainBuffer.close();
        if (gridBuffer!=null) gridBuffer.close();
        terrainBuffer=gridBuffer=null;
        terrainReady=gridReady=false;
        buffered=null;
        previousLods.clear();
        coverage=new MapMeshes.Cell[0];
    }
    @Override public void onClose() {
        if(atlas!=null && initialized) {
            atlas.setView(new MapAtlas.View(yaw,pitch,zoom,heightScale,layers,follow));
            atlas.flush();
        }
        super.onClose();
    }
}
