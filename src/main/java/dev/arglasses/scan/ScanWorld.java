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

/** 由已批准的扫描实例绘制数据流柱。瞄准射线仍使用独立缓冲。 */
public final class ScanWorld {
    private static final ByteBufferBuilder MEMORY = new ByteBufferBuilder(131072);
    private ScanWorld() {}

    public static void draw(RenderLevelStageEvent event, Minecraft mc, ProjectionSettings config, Transform style, boolean aiming) {
        var sweep = Targets.sweep();
        if (dev.arglasses.sandbox.FieldGuide.hidden() || sweep == null && !aiming) return;
        var pose=event.getPoseStack();
        Vec3 view=event.getCamera().getPosition();
        var out=new BufferBuilder(MEMORY,VertexFormat.Mode.TRIANGLES,DefaultVertexFormat.POSITION_COLOR);
        pose.pushPose();
        try {
            pose.translate(-view.x,-view.y,-view.z);
            var matrix=pose.last().pose();
            if (sweep != null) {
                double time=sweep.elapsed(event.getPartialTick().getGameTimeDeltaPartialTick(false));
                sweep.feedback(time);
                sweep.ingress.draw(sweep,time,matrix,view,event,config,style.opacity());
            }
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
            if (c.skin(dev.arglasses.projection.HudStyle.Part.SCAN)==dev.arglasses.projection.HudStyle.ARMOR) {
                for (int sx:new int[]{-1,1}) for (int sz:new int[]{-1,1}) {
                    var corner=at.add(.22*sx,.01,.22*sz);
                    quad(out,m,corner,corner.add(-.09*sx,0,0),corner.add(-.09*sx,0,-.015*sz),
                            corner.add(0,0,-.015*sz),rgb,opacity);
                    quad(out,m,corner,corner.add(-.015*sx,0,0),corner.add(-.015*sx,0,-.09*sz),
                            corner.add(0,0,-.09*sz),rgb,opacity);
                }
            }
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
