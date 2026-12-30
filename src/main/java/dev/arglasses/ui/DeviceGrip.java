package dev.arglasses.ui;

import com.mojang.math.Axis;
import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.reconbird.client.BirdCameraView;
import dev.arglasses.reconbird.registry.BirdItems;
import dev.arglasses.sandbox.Desk;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHandEvent;

/**
 * 第一人称设备托举。只处理真实手中物品，皮肤和设备仍由各自的游戏渲染器提供。
 * 沿用原版换槽进度，动画没有独立计时器，也不提交使用、部署或放置事务。
 */
@EventBusSubscriber(modid=ARGlasses.ID,value=Dist.CLIENT)
public final class DeviceGrip {
    private DeviceGrip(){}
    /** 镜腿和同侧电路共用铰点；替换模型缺件时退回物品原生渲染。 */
    private static boolean hinges(RenderHandEvent e,float tuck,float act){
        var mc=Minecraft.getInstance();var item=e.getItemStack();
        var ir=mc.getItemRenderer();
        if(!(ir.getModel(item,mc.level,mc.player,0) instanceof net.neoforged.neoforge.client.model.CompositeModel.Baked model))return false;
        for(String name:OpticBench.PARTS)if(model.getPart(name)==null)return false;
        var pose=e.getPoseStack();
        var builder=e.getMultiBufferSource().getBuffer(net.minecraft.client.renderer.RenderType.entityTranslucent(
            net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS));
        for(int i=0;i<OpticBench.PARTS.length;i++){
            pose.pushPose();
            try{
                if(i>=4&&i<8){
                    int side=i%2==0?-1:1;
                    double x=side*.4625;
                    pose.translate(x,0,-.122);
                    pose.mulPose(Axis.YP.rotationDegrees(-side*72*OpticBench.ramp(tuck)));
                    pose.translate(-x,0,.122);
                }else if(i==8||i==9)pose.translate(0,.04*act,-.06*act);
                pose.translate(-.5,-.5,-.5);
                ir.renderModelLists(model.getPart(OpticBench.PARTS[i]),item,i==3&&act>.5?0xf000f0:e.getPackedLight(),
                        OverlayTexture.NO_OVERLAY,pose,builder);
            }finally{pose.popPose();}
        }
        return true;
    }


    /** 仅移动独立物品模型上的四个角投影头、滑轨与镜片。已放置的方块仍由方块模型绘制。 */
    private static boolean projectors(RenderHandEvent e,float drawn,float act){
        var mc=Minecraft.getInstance();var item=e.getItemStack();
        var ir=mc.getItemRenderer();
        if(!(ir.getModel(item,mc.level,mc.player,0) instanceof net.neoforged.neoforge.client.model.CompositeModel.Baked model))return false;
        for(String name:UNITS)if(model.getPart(name)==null)return false;
        var pose=e.getPoseStack();
        var builder=e.getMultiBufferSource().getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(
            net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS));
        for(int i=0;i<UNITS.length;i++){
            pose.pushPose();
            try{
                float open=OpticBench.ramp((drawn-.035f*i)*1.48f);
                float slide=.065f*open+.052f*act;
                if(i>=1&&i<=4){
                    int x=i<3?-1:1,z=(i%2==1?-1:1);
                    pose.translate(x*slide,.086*open+.063*act,z*slide);
                    pose.translate(x*.41,.34,z*.41);
                    pose.mulPose(Axis.XP.rotationDegrees(z*(12*open+16*act)));
                    pose.translate(-x*.41,-.34,-z*.41);
                }else if(i==9)pose.translate(0,.048*open+.14*act,0);
                else if(i>4)pose.translate(i==5?-slide:i==7?slide:0,0,i==6?-slide:i==8?slide:0);
                pose.translate(-.5,-.5,-.5);
                ir.renderModelLists(model.getPart(UNITS[i]),item,i==0?e.getPackedLight():0xf000f0,OverlayTexture.NO_OVERLAY,pose,builder);
            }finally{pose.popPose();}
        }
        return true;
    }
    private static final String[] UNITS={"base","head0","head1","head2","head3","rail0","rail1","rail2","rail3","optic"};

    /** 优先让兼容模组接管手部。观察鸟、使用其他物品、隐身时保留默认路径。 */
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void render(RenderHandEvent event){
        var mc=Minecraft.getInstance();
        var actor=mc.player;
        // GUI 已经画出一双握镜手臂时，阻止原版再画一套。只影响这一帧的手部渲染。
        if(actor!=null&&Calibration.holding(mc)&&!actor.swinging&&!actor.isUsingItem()){
            event.setCanceled(true);return;
        }
        if(actor==null||actor.isInvisible()||actor.isUsingItem()||actor.isScoping()
                ||event.getHand()!=InteractionHand.MAIN_HAND||BirdCameraView.hasBirdCamera(mc))return;
        var item=event.getItemStack();
        if(item.isEmpty())return;
        boolean bird=item.is(BirdItems.RECON_BIRD.get()), desk=item.is(Desk.ITEM.get());
        if(!bird&&!desk&&Equipment.kind(item)==null)return;
        if(!(mc.getEntityRenderDispatcher().getRenderer(actor) instanceof PlayerRenderer skin))return;
        boolean right=actor.getMainArm()==HumanoidArm.RIGHT;
        int side=right?1:-1;
        var p=event.getPoseStack();
        var out=event.getMultiBufferSource();
        float tuck=event.getEquipProgress(),act=(float)Math.sin(Math.PI*event.getSwingProgress());
        float forward=bird?.175f*act*act:desk?.094f*act:.061f*act;
        float pitch=bird?13*act-6*tuck:desk?-9*act:18*tuck-6*act;
        float tilt=bird?-6*act:desk?4*act:-13*tuck;
        int light=event.getPackedLight();
        p.pushPose();
        try{
            p.translate(side*(.35-.08*act),-.31-.55*tuck+.065*act,-.77-forward);
            p.mulPose(Axis.ZP.rotationDegrees(side*(8*tuck-3*act)));
            p.pushPose();
            try{
                // 玩家模型的原点在肩部，先把局部腕骨移至托举点，再沿负 Z 伸手。
                // 反向绕 X 旋转会让肩膀进入近裁剪面，遮住整个设备。
                p.translate(.018*side,-.060,.025);
                p.mulPose(Axis.XP.rotationDegrees(-46-7*act));
                p.mulPose(Axis.ZP.rotationDegrees(side*12));
                p.scale(.59f,.59f,.59f);
                p.translate(.34*side,-.84,0);
                if(right)skin.renderRightHand(p,out,light,actor);
                else skin.renderLeftHand(p,out,light,actor);
            }finally{p.popPose();}
            p.mulPose(Axis.YP.rotationDegrees(side*tilt));
            p.mulPose(Axis.XP.rotationDegrees(pitch));
            p.translate(-.045*side,desk?.102:.076,-.038);
            p.mulPose(Axis.XP.rotationDegrees(bird?12-24*act:desk?19+12*act:-6-15*act));
            p.mulPose(Axis.YP.rotationDegrees(side*(bird?17:desk?-26:-22+20*act)));
            float scale=bird?.37f:desk?.32f:.45f;
            p.scale(scale,scale,scale);
            Runnable paint=()->mc.getItemRenderer().renderStatic(item,ItemDisplayContext.FIXED,light,
                OverlayTexture.NO_OVERLAY,p,out,actor.level(),actor.getId());
            if(bird)dev.arglasses.reconbird.client.ReconBirdItemRenderer.inHand(1-.48f*act-.12f*(1-tuck),paint);
            else if(!(desk?projectors(event,1-tuck,act):hinges(event,tuck,act)))paint.run();
            event.setCanceled(true);
        }finally{p.popPose();}
    }
}
