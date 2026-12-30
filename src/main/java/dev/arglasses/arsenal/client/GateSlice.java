package dev.arglasses.arsenal.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * 为穿越中的宿主模型计算裂口平面的有向距离。坐标进入批次前已经过 PoseStack，
 * 因此用逆转置变换平面，不再逐顶点做矩阵求逆。仅在专用着色器有效时复用 UV2，
 * 让 GPU 连续裁切穿越边界的三角形，保持原模型 UV 和 UV1 事件编码。
 */
final class GateSlice implements MultiBufferSource {
    private final MultiBufferSource source;
    private final Vector4f plane;
    GateSlice(MultiBufferSource source,Matrix4f world,Vec3 position,Vec3 normal){
        this.source=source;
        plane=new Vector4f((float)normal.x,(float)normal.y,(float)normal.z,(float)-position.dot(normal));
        new Matrix4f(world).invert().transpose().transform(plane);
    }
    public VertexConsumer getBuffer(RenderType type){
        var next=source.getBuffer(type);
        if(!ProjectionMaterial.owns(type))return next;
        return new VertexConsumer(){
            int distance;
            public VertexConsumer addVertex(float x,float y,float z){
                distance=Math.clamp(Math.round((plane.x*x+plane.y*y+plane.z*z+plane.w)*256),-32767,32767);
                next.addVertex(x,y,z);return this;
            }
            public VertexConsumer setUv2(int u,int v){next.setUv2(distance,16383);return this;}
            public VertexConsumer setUv1(int u,int v){next.setUv1(u,v);return this;}
            public VertexConsumer setColor(int r,int g,int b,int a){next.setColor(r,g,b,a);return this;}
            public VertexConsumer setUv(float u,float v){next.setUv(u,v);return this;}
            public VertexConsumer setNormal(float x,float y,float z){next.setNormal(x,y,z);return this;}
        };
    }
}
