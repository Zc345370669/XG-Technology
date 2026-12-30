package dev.arglasses.arsenal.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import dev.arglasses.ARGlasses;
import dev.arglasses.arsenal.ArsenalConfig;
import dev.arglasses.client.camera.ReconCameraRenderer;
import java.io.IOException;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/** 用一次复用的帧缓冲颜色副本折射真实背景。每个跃迁中心仅绘制一个有深度测试的局部片。 */
final class WarpRefraction {
    record Lens(Vec3 center,Vec3 axis,float radius,float strength,float progress) {}

    private static final ByteBufferBuilder BUFFER=new ByteBufferBuilder(8192);
    private static final TextureTarget[] COPIES=new TextureTarget[2];
    private static ShaderInstance shader;
    private static boolean broken;
    private static final boolean[] REPORTED_DRAW=new boolean[2];

    private WarpRefraction() {}

    static void register(RegisterShadersEvent event) {
        clear();
        shader=null;
        broken=false;
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),ARGlasses.id("arsenal_refraction"),
                    DefaultVertexFormat.POSITION_COLOR),loaded->shader=loaded);
        } catch (IOException | RuntimeException failure) { failed(failure); }
    }

    static void clear() {
        for (int i=0;i<COPIES.length;i++) {
            if (COPIES[i]!=null) COPIES[i].destroyBuffers();
            COPIES[i]=null;
        }
    }

    private static void failed(Throwable failure) {
        if (!broken) LogUtils.getLogger().warn("Arsenal refraction disabled. Keeping transition geometry.",failure);
        broken=true;
        clear();
    }

    static void draw(List<Lens> lenses,PoseStack pose,Camera camera,ArsenalConfig.Quality quality) {
        if (lenses.isEmpty() || shader==null || broken) return;
        var capture=ReconCameraRenderer.captureTarget();
        int slot=capture==null?0:1;
        var main=capture==null?Minecraft.getInstance().getMainRenderTarget():capture;
        if (main.width<=0 || main.height<=0 || GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)!=main.frameBufferId) return;
        var before=RenderSystem.getShader();
        int texture=RenderSystem.getShaderTexture(0);
        try {
            int divisor=quality==ArsenalConfig.Quality.PERFORMANCE?3:slot==1 ? 2 : quality==ArsenalConfig.Quality.QUALITY ? 1 : 2;
            int w=Math.max(1,main.width/divisor),h=Math.max(1,main.height/divisor);
            int read=GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int draw=GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            var copy=COPIES[slot];
            try {
                if (copy==null) COPIES[slot]=copy=new TextureTarget(w,h,false,Minecraft.ON_OSX);
                else if (copy.width!=w || copy.height!=h) copy.resize(w,h,Minecraft.ON_OSX);
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,main.frameBufferId);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,copy.frameBufferId);
                GL30.glBlitFramebuffer(0,0,main.width,main.height,0,0,w,h,GL11.GL_COLOR_BUFFER_BIT,GL11.GL_LINEAR);
            } finally {
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,read);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,draw);
                RenderSystem.viewport(0,0,main.viewWidth,main.viewHeight);
            }
            var output=new BufferBuilder(BUFFER,VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
            var right=new Vec3(camera.getLeftVector()).scale(-1);
            var up=new Vec3(camera.getUpVector());
            var matrix=pose.last().pose();
            for (var lens:lenses) {
                double x=lens.axis.dot(right), y=lens.axis.dot(up);
                double len=Math.hypot(x,y);
                if (len<.001) { x=0; y=1; } else { x/=len; y/=len; }
                var vertical=right.scale(x).add(up.scale(y)).scale(lens.radius*(1+.45*len));
                var horizontal=right.scale(y).subtract(up.scale(x)).scale(lens.radius);
                vertex(output,matrix,lens.center.subtract(horizontal).subtract(vertical),0,0,lens);
                vertex(output,matrix,lens.center.add(horizontal).subtract(vertical),255,0,lens);
                vertex(output,matrix,lens.center.add(horizontal).add(vertical),255,255,lens);
                vertex(output,matrix,lens.center.subtract(horizontal).add(vertical),0,255,lens);
            }
            var mesh=output.build();
            if (mesh==null) return;
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();
            RenderSystem.setShader(()->shader);
            // VertexBuffer 在绘制前从 RenderSystem 的纹理槽设置 Sampler0。
            RenderSystem.setShaderTexture(0,copy.getColorTextureId());
            shader.safeGetUniform("Interference").set(ArsenalConfig.GLITCH.get() ? ArsenalConfig.INTERFERENCE.get().floatValue() : 0f);
            shader.safeGetUniform("ScreenSize").set((float)main.width,(float)main.height);
            BufferUploader.drawWithShader(mesh);
            if (!REPORTED_DRAW[slot] && Boolean.getBoolean("arglasses.arsenalFieldQa")) {
                REPORTED_DRAW[slot]=true;
                LogUtils.getLogger().info("STAGE40 refraction drew {} lens(es), scene copy {}x{} camera={}",lenses.size(),w,h,slot==0?"primary":"recon");
            }
        } catch (RuntimeException | LinkageError failure) {
            failed(failure);
        } finally {
            RenderSystem.setShaderTexture(0,texture);
            RenderSystem.setShader(()->before);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    private static void vertex(BufferBuilder output,org.joml.Matrix4f matrix,Vec3 p,int x,int y,Lens lens) {
        output.addVertex(matrix,(float)p.x,(float)p.y,(float)p.z).setColor(x,y,
                (int)(Math.clamp(lens.progress,0,1)*255),(int)(Math.clamp(lens.strength,0,1)*255));
    }
}
