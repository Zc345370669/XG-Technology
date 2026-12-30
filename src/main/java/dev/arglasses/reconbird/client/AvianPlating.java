package dev.arglasses.reconbird.client;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * 随实体骨架移动的流线整流罩。截面以像素为单位沿本地 Z 放样，负向为头部。
 * 物品与实体共用截面描述，独立骨架防止 GUI 收翼改写世界姿势。
 */
final class AvianPlating extends RenderLayer<ReconBirdEntity,ReconBirdModel> {
    private static final ResourceLocation METAL=dev.arglasses.ARGlasses.id("textures/entity/titanium.png");
    private static final int DARK=0x243449,PEARL=0xc5ddeb,ACCENT=0xffb646,GLASS=0x15ecff,FULL=15728880;
    private static final float[] COS=new float[25],SIN=new float[25];
    static {for(int i=0;i<=24;i++){COS[i]=(float)Math.cos(i*Math.PI/12);SIN[i]=(float)Math.sin(i*Math.PI/12);}}
    AvianPlating(ReconBirdRenderer owner){super(owner);}
    @Override public void render(PoseStack pose,MultiBufferSource source,int light,ReconBirdEntity bird,float swing,
                                 float power,float partial,float age,float yaw,float pitch){
        draw(getParentModel(),pose,source,light,bird.fold(partial),bird.distanceToSqr(net.minecraft.client.Minecraft.getInstance().player)>400?8:24);
    }
    static void draw(ReconBirdModel model,PoseStack p,MultiBufferSource source,int light,float fold,int detail){
        var v=source.getBuffer(RenderType.entityCutoutNoCull(METAL));
        var root=model.root();var body=root.getChild("body_root");
        p.pushPose();
        root.translateAndRotate(p);body.translateAndRotate(p);
        p.pushPose();
        var neck=body.getChild("neck");neck.translateAndRotate(p);neck.getChild("head").translateAndRotate(p);
        p.scale(.0625f,.0625f,.0625f);
        int lit=fold<.62f?FULL:light;
        // 楔形喙分上、下颚，末端向下弯曲。
        tube(v,p,detail,light,PEARL,0,-1.5f,1,3.2f,2.75f,0,-1.7f,-3.55f,3.55f,2.84f);
        tube(v,p,detail,light,DARK,0,-1.7f,-3.55f,3.55f,2.84f,0,-1.1f,-5.5f,2.17f,1.72f);
        mandible(v,p,detail,light);
        tube(v,p,detail,light,DARK,0,-2.57f,-4.2f,.83f,.63f,0,-2.57f,-5.57f,.52f,.42f);
        tube(v,p,detail,lit,fold<.62?GLASS:DARK,0,-2.57f,-5.57f,.51f,.41f,0,-2.57f,-5.65f,.38f,.24f);
        for(int i=-1;i<=1;i+=2){
            float x=i*2.68f;
            tube(v,p,detail,light,DARK,x,-1.84f,-1,1.36f,1.33f,x,-1.84f,-5.4f,1.18f,1.16f);
            tube(v,p,detail,light,PEARL,x,-1.84f,-5.4f,1.18f,1.16f,x,-1.84f,-5.78f,.99f,.98f);
            tube(v,p,detail,lit,fold<.62?GLASS:DARK,x,-1.84f,-5.78f,.99f,.98f,x,-1.84f,-6.12f,.48f,.48f);
            tube(v,p,detail,lit,fold<.62?0xffffff:DARK,x,-1.84f,-6.12f,.48f,.48f,x,-1.84f,-6.25f,0,0);
        }
        p.popPose();
        // 肩部装甲、肘关节灯带和翼尖各继承自己的骨骼变换，避免收翼时穿过背甲。
        for(int i=-1;i<=1;i+=2){
            String key=i<0?"left_wing_":"right_wing_";
            var shoulder=body.getChild(key+"shoulder");
            var elbow=shoulder.getChild(key+"elbow");
            p.pushPose();
            shoulder.translateAndRotate(p);
            p.pushPose();p.scale(.0625f,.0625f,.0625f);
            tube(v,p,12,light,PEARL,2*i,-.5f,-1.8f,1.87f,.73f,2*i,-.4f,2,2.36f,1.34f);
            tube(v,p,12,light,DARK,2*i,-.4f,2,2.36f,1.34f,2*i,.23f,4,.08f,.32f);
            p.popPose();
            elbow.translateAndRotate(p);
            p.pushPose();p.scale(.0625f,.0625f,.0625f);
            tube(v,p,12,light,PEARL,2*i,-.84f,-1.55f,2.34f,.54f,3*i,-.57f,2,2.55f,1.31f);
            tube(v,p,12,lit,fold<.62?GLASS:DARK,3*i,-.57f,2,2.55f,1.31f,3*i,-.42f,2.36f,2.41f,1.16f);
            tube(v,p,12,light,DARK,3*i,-.42f,2.36f,2.41f,1.16f,3.6f*i,.7f,5,.2f,.28f);
            p.popPose();
            elbow.getChild(key+"tip").translateAndRotate(p);
            p.scale(.0625f,.0625f,.0625f);
            for(int j=0;j<3;j++){
                p.pushPose();
                // 翼根先开锁，外侧飞羽稍后展开。收纳按相反次序，绕翼尖枢轴转动。
                float u=Math.clamp((1-fold-j*.092f)/.81f,0,1);
                // 展开末段略微越过锁止点，归位时位移与角速度都归零。
                float fan=u*u*(3-2*u)+.067f*(float)Math.sin(2*Math.PI*(u-.48))*u*(1-u)*4;
                p.mulPose(com.mojang.math.Axis.YP.rotation(i*(.49f-.46f*fan+j*.036f*fan)));
                p.mulPose(com.mojang.math.Axis.XP.rotation((1-fan)*.27f));
                float x=i*(.4f+j*1.22f),y=.4f+j*.22f;
                tube(v,p,8,light,j==1?PEARL:DARK,x,y,j-.7f,.75f,.48f,x+i*1.6f,y+.4f,4.75f+j,.68f,.39f);
                tube(v,p,8,light,j==1?PEARL:DARK,x+i*1.6f,y+.4f,4.75f+j,.68f,.39f,x+i*2,y+.65f,6.9f+j,.01f,.01f);
                p.popPose();
            }
            p.popPose();
        }
        body.getChild("tail_root").translateAndRotate(p);
        p.scale(.0625f,.0625f,.0625f);
        for(int i=-1;i<=1;i+=2){
            // 尾部两片舵面沿独立轴向内折叠，根部锁扣在行程末端闭合。
            float lock=fold*fold*(3-2*fold);
            p.pushPose();
            p.translate(i,1,0);
            p.mulPose(com.mojang.math.Axis.ZP.rotation(-i*lock*.57f));
            p.translate(-i,-1,0);
            float x=i*(5.15f-3.9f*lock);
            tube(v,p,detail,light,PEARL,i,1,1,.56f,.39f,i*(2.76f-1.34f*lock),.47f,5.74f,.27f,.22f);
            tube(v,p,detail,light,DARK,i,1,0,1.72f,1,x,0,11,.9f,.58f);
            tube(v,p,detail,light,PEARL,i*2,1,3,.65f,.6f,x,-2.4f,10,.38f,2.72f);
            tube(v,p,detail,light,DARK,x,-2.4f,10,.38f,2.72f,x,-2.32f,11,.35f,2.52f);
            tube(v,p,detail,lit,fold<.62?0xff2536:DARK,x,-1.1f,11,.58f,1.75f,x,-1.1f,11.48f,.02f,.06f);
            p.popPose();
        }
        p.popPose();
    }
    /** 两种视角使用同一金属喙、背脊和嵌灯，不将屏幕箭头当作机体。 */
    static void mandible(VertexConsumer v,PoseStack p,int detail,int light){
        tube(v,p,detail,light,ACCENT,0,-.56f,-4,2.35f,1.35f,0,-.28f,-8.3f,.86f,.67f);
        tube(v,p,detail,light,ACCENT,0,-.28f,-8.3f,.86f,.67f,0,.92f,-9.75f,.06f,.08f);
        tube(v,p,detail,light,DARK,0,.72f,-4,1.8f,.65f,0,.58f,-8.3f,.2f,.12f);
        tube(v,p,detail,light,DARK,0,-1.52f,-5.7f,.85f,.36f,0,-.77f,-8.76f,.29f,.18f);
        tube(v,p,detail,light,PEARL,0,-1.82f,-5.7f,.57f,.19f,0,-.84f,-8.67f,.13f,.13f);
        for(int k:new int[]{-1,1}){
            tube(v,p,detail,light,DARK,k*1.28f,-1.1f,-5.85f,.43f,.27f,k*.34f,-.51f,-8.77f,.1f,.15f);
            tube(v,p,detail,FULL,GLASS,k*1.19f,-1.34f,-6.2f,.081f,.07f,k*.55f,-.87f,-8.09f,.04f,.042f);
        }
    }
    static void pilot(PoseStack pose,MultiBufferSource.BufferSource buffers){
        var type=RenderType.entityCutoutNoCull(METAL);
        mandible(buffers.getBuffer(type),pose,24,FULL);
        buffers.endBatch(type);
    }
    /** 两截面共享角参数和 UV，锥度法线按截面位移修正，尾灯和镜片单独传递光照。 */
    private static void tube(VertexConsumer v,PoseStack p,int n,int light,int color,
            float x,float y,float z,float w,float h,float X,float Y,float Z,float W,float H){
        int step=24/n;var mat=p.last();
        for(int i=0;i<24;i+=step)for(int j=0;j<4;j++){
            int k=i+(j==1||j==2?step:0);float c=COS[k],s=SIN[k];
            float nz=-((X-x+c*(W-w))*c+(Y-y+s*(H-h))*s)/(Z-z);
            float inv=(float)(1/Math.sqrt(1+nz*nz));
            boolean end=j>1;
            v.addVertex(mat.pose(),end?X+c*W:x+c*w,end?Y+s*H:y+s*h,end?Z:z)
             .setColor(color|0xff000000).setUv(.01f+.98f*k/24,end?.99f:.01f)
             .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(mat,c*inv,s*inv,nz*inv);
        }
    }
}
