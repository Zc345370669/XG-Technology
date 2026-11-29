package dev.arglasses.scan;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.ui.LayoutSettings.Transform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/** 单波前和网格共享到达时间。世界深度参与测试，半透明网格不写入深度。 */
public final class ScanWorld {
    private static final ByteBufferBuilder MEMORY = new ByteBufferBuilder(131072);
    private static final double[] X = new double[4], Y = new double[4], Z = new double[4], D = new double[4];
    private static final double[][] CLIP = {new double[32],new double[32]};
    private ScanWorld() {}

    public static void draw(RenderLevelStageEvent event, Minecraft mc, ProjectionSettings config, Transform style, boolean aiming) {
        var sweep = Targets.sweep();
        if (sweep == null && !aiming) return;
        var pose=event.getPoseStack();
        Vec3 view=event.getCamera().getPosition();
        var out=new BufferBuilder(MEMORY,VertexFormat.Mode.TRIANGLES,DefaultVertexFormat.POSITION_COLOR);
        pose.pushPose();
        try {
            pose.translate(-view.x,-view.y,-view.z);
            var matrix=pose.last().pose();
            if (sweep != null) terrain(out,matrix,sweep,view,event,config,style);
            if (aiming) ray(out,matrix,SurfaceSweep.aim(mc,config),config);
        } finally {
            pose.popPose();
        }
        var mesh=out.build();
        if (mesh == null) return;
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        try {
            BufferUploader.drawWithShader(mesh);
        } finally {
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
        }
    }

    private static void terrain(BufferBuilder out, Matrix4f m, SurfaceSweep sweep, Vec3 view,
                                RenderLevelStageEvent event, ProjectionSettings c, Transform style) {
        double time=sweep.age(event.getPartialTick().getGameTimeDeltaPartialTick(false));
        double radius=sweep.radius(time), fade=sweep.fade(time);
        double width=c.scanWaveWidth*(.25+.75*fade);
        int max=Math.min(c.scanVertexBudget, switch(c.quality) {case LOW -> 6000; case MEDIUM -> 18000; default -> 42000;});
        int stride = c.scanVisualDensity == 1 || c.quality == ProjectionSettings.Quality.LOW ? 2 : 1;
        double waveAlpha=Math.min(1,c.scanBrightness*c.scanOpacity)*style.opacity();
        // 绘制顺序优先波前，避免旧网格耗尽活动区域的顶点预算。
        int used=0;
        if (fade > .01 && waveAlpha > 0) {
            var tiles=sweep.front.tiles();
            for(int i=tiles.size()-1;i>=0 && used+108<=max;i--) {
                var node=tiles.get(i);
                if(node.path() < radius-width-1.35) break;
                if(node.path() > radius+1.35 || node.path()>sweep.maxRange()) continue;
                surface(node,sweep);
                used+=band(out,m,sweep.front,node.face().normal(),radius-width,radius,time,fade,c.scanWaveHeight,c.scanWaveColor,waveAlpha);
            }
        }
        if (!c.scanGrid || c.scanGridAlpha <= 0) return;
        var tiles=sweep.front.tiles();
        for(int i=tiles.size()-1;i>=0 && used+48<=max;i--) {
            var node=tiles.get(i);
            double age=time-node.path()/sweep.speed;
            if(age > sweep.gridLife()+2) break;
            if(age < -1.8) continue;
            if(node.path()>sweep.maxRange()) continue;
            var p=node.face();
            boolean coarse=stride==2 || view.distanceToSqr(p.x(),p.y(),p.z())>22*22;
            surface(node,sweep);
            used+=grid(out,m,sweep.front,time,sweep.speed,sweep.gridLife(),c,style,coarse,p);
        }
    }

    private static void surface(TerrainFront.Node node,SurfaceSweep sweep) {
        var face=node.face();
        var normal=face.normal();
        for (int i=0;i<4;i++) {
            double a=i==0 || i==3 ? -.25:.25;
            double b=i<2 ? -.25:.25;
            X[i]=face.x()+(normal.x==0?a:0);
            Y[i]=face.y()+(normal.y!=0?0:normal.x!=0?a:b);
            Z[i]=face.z()+(normal.z==0?b:0);
            D[i]=sweep.front.distance(node,X[i],Y[i],Z[i]);
        }
    }

    private static int band(BufferBuilder out, Matrix4f m,TerrainFront terrain,TerrainFront.Axis normal,double low,double high,
                            double time,double fade,double height,int rgb,double alpha) {
        int used=0;
        for(int stripe=0;stripe<3;stripe++){
            var poly=CLIP[0];
            for(int i=0;i<4;i++){
                int j=i*4; poly[j]=X[i];poly[j+1]=Y[i];poly[j+2]=Z[i];poly[j+3]=D[i];
            }
            double start=low+(high-low)*stripe/3, end=low+(high-low)*(stripe+1)/3;
            int n=clip(CLIP[0],4,CLIP[1],start,true);
            n=clip(CLIP[1],n,CLIP[0],end,false);
            boolean contained=true;
            for(int i=0;i<n;i++){
                int j=i*4;
                if(!terrain.inside(poly[j],poly[j+1],poly[j+2])) {contained=false;break;}
            }
            if(!contained)continue;
            for(int i=1;i<n-1;i++){
                bandVertex(out,m,poly,normal,0,low,high,time,fade,height,rgb,alpha);
                bandVertex(out,m,poly,normal,i,low,high,time,fade,height,rgb,alpha);
                bandVertex(out,m,poly,normal,i+1,low,high,time,fade,height,rgb,alpha);
            }
            used+=Math.max(0,(n-2)*3);
        }
        return used;
    }

    private static int clip(double[] in,int count,double[] out,double threshold,boolean keepAbove){
        int n=0;
        for(int i=0;i<count;i++){
            int a=((i+count-1)%count)*4,b=i*4;
            boolean left=keepAbove?in[a+3]>=threshold:in[a+3]<=threshold;
            boolean right=keepAbove?in[b+3]>=threshold:in[b+3]<=threshold;
            if(left!=right){
                double t=(threshold-in[a+3])/(in[b+3]-in[a+3]);
                for(int k=0;k<4;k++)out[n*4+k]=in[a+k]+t*(in[b+k]-in[a+k]);
                n++;
            }
            if(right){System.arraycopy(in,b,out,n*4,4);n++;}
        }
        return n;
    }

    private static void bandVertex(BufferBuilder out,Matrix4f m,double[] p,TerrainFront.Axis normal,int i,double low,double high,
                                   double time,double fade,double height,int rgb,double alpha){
        int k=i*4;
        double u=(p[k+3]-low)/Math.max(.001,high-low);
        double phase=.5+.5*Math.sin(p[k]*3.2+p[k+2]*2.6-time*.73+u*1.7);
        double envelope=Math.sin(Math.PI * Math.clamp(u,0,1));
        double top=.012+height*fade*envelope*(.32+.68*phase);
        vertex(out,m,p[k]+normal.x*top,p[k+1]+normal.y*top,p[k+2]+normal.z*top,rgb,alpha*fade*(.075+u*.17+envelope*(.26+.31*phase)));
    }

    private static int grid(BufferBuilder out,Matrix4f m,TerrainFront front,double time,double speed,int life,
                            ProjectionSettings c,Transform style,boolean coarse,TerrainFront.Face face) {
        int used=0;
        for(int a=0;a<4;a++){
            int b=(a+1)&3;
            double dx=X[b]-X[a], dy=Y[b]-Y[a], dz=Z[b]-Z[a];
            if(coarse && (a==1 || a==3) && ((face.solid().x()+face.solid().y()+face.solid().z())&1)!=0) continue;
            double alphaA=c.scanGridAlpha*style.opacity()*ScanVisuals.grid(time-D[a]/speed,life);
            double alphaB=c.scanGridAlpha*style.opacity()*ScanVisuals.grid(time-D[b]/speed,life);
            if(Math.max(alphaA,alphaB)<.006)continue;
            double len=Math.sqrt(dx*dx+dy*dy+dz*dz);
            double w=c.scanGridWidth/Math.max(.01,len)*.5;
            var n=face.normal();
            double ux=(n.y*dz-n.z*dy)*w, uy=(n.z*dx-n.x*dz)*w, uz=(n.x*dy-n.y*dx)*w;
            if (!front.inside(X[a]+ux,Y[a]+uy,Z[a]+uz) || !front.inside(X[a]-ux,Y[a]-uy,Z[a]-uz)
                    || !front.inside(X[b]+ux,Y[b]+uy,Z[b]+uz) || !front.inside(X[b]-ux,Y[b]-uy,Z[b]-uz)) continue;
            double ox=n.x*.016, oy=n.y*.016, oz=n.z*.016;
            int col=c.scanGridColor;
            double progressA=.84+.16*Math.cos(time*.32-D[a]*.51);
            double progressB=.84+.16*Math.cos(time*.32-D[b]*.51);
            alphaA*=progressA;
            alphaB*=progressB;
            vertex(out,m,X[a]+ux+ox,Y[a]+uy+oy,Z[a]+uz+oz,col,alphaA);
            vertex(out,m,X[b]+ux+ox,Y[b]+uy+oy,Z[b]+uz+oz,col,alphaB);
            vertex(out,m,X[b]-ux+ox,Y[b]-uy+oy,Z[b]-uz+oz,col,alphaB);
            vertex(out,m,X[a]+ux+ox,Y[a]+uy+oy,Z[a]+uz+oz,col,alphaA);
            vertex(out,m,X[b]-ux+ox,Y[b]-uy+oy,Z[b]-uz+oz,col,alphaB);
            vertex(out,m,X[a]-ux+ox,Y[a]-uy+oy,Z[a]-uz+oz,col,alphaA);
            used+=6;
        }
        return used;
    }

    private static void ray(BufferBuilder out,Matrix4f m,SurfaceSweep.Aim aim,ProjectionSettings c) {
        Vec3 to=aim.to(), delta=to.subtract(aim.from());
        double length=delta.length();
        if(length<.05 || c.scanRayAlpha<=0)return;
        Vec3 direction=delta.scale(1/length);
        Vec3 from=aim.from().add(direction.scale(Math.min(.62,length*.5))).add(0,-.09,0);
        Vec3 side=direction.cross(new Vec3(0,1,0)).normalize().scale(.011);
        if(side.lengthSqr()<.00001)side=new Vec3(.011,0,0);
        int rgb=aim.valid()?c.scanRayColor:0xffbf66;
        double opacity=c.scanRayAlpha*(aim.valid()?1:.5);
        quad(out,m,from.subtract(side),from.add(side),to.add(side),to.subtract(side),rgb,opacity*.48);
        double phase=(net.minecraft.Util.getMillis()%900)/900.0;
        var glow=from.lerp(to,phase);var next=from.lerp(to,Math.min(1,phase+.11));
        quad(out,m,glow.subtract(side.scale(1.8)),glow.add(side.scale(1.8)),
                next.add(side.scale(1.8)),next.subtract(side.scale(1.8)),rgb,opacity);
        if(aim.valid()){
            Vec3 at=to.add(0,.023,0);
            quad(out,m,at.add(-.095,0,0),at.add(0,0,-.095),at.add(.095,0,0),at.add(0,0,.095),rgb,opacity);
        }
    }

    private static void quad(BufferBuilder out,Matrix4f m,Vec3 a,Vec3 b,Vec3 c,Vec3 d,int tint,double opacity) {
        vertex(out,m,a.x,a.y,a.z,tint,opacity);vertex(out,m,b.x,b.y,b.z,tint,opacity);vertex(out,m,c.x,c.y,c.z,tint,opacity);
        vertex(out,m,a.x,a.y,a.z,tint,opacity);vertex(out,m,c.x,c.y,c.z,tint,opacity);vertex(out,m,d.x,d.y,d.z,tint,opacity);
    }

    private static void vertex(BufferBuilder out, Matrix4f m,double x,double y,double z,int rgb,double alpha) {
        int color=(Math.clamp((int)(alpha*255),0,255)<<24)|rgb;
        out.addVertex(m,(float)x,(float)y,(float)z).setColor(color);
    }
}
