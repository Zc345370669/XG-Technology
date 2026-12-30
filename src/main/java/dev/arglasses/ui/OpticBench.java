package dev.arglasses.ui;

import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.model.CompositeModel;
import static java.lang.Math.*;

/** 直接按双眼镜模型的烘焙子件拆分，资源包未提供分件时只展示整体，避免捏造升级零件。 */
final class OpticBench {
    static final String[] PARTS={"frame","details","glass","light","left_frame","right_frame","left_light","right_light","sensors","carriage"};
    private static final float[] DEPTH={-.74f,.32f,.46f,-.28f,-.6f,-.6f,-.6f,-.6f,1.04f,.81f};
    static float ramp(float x){x=clamp(x,0,1);return x*x*(3-2*x);}
    static void show(GuiGraphics g,ItemStack stack,int cx,int cy,float yaw,float pitch,float size,float time,boolean inspect,float fold){
        show(g,stack,cx,cy,yaw,pitch,size,time,inspect,fold,null,0,0);
    }
    /** 在确认结果中展示原件离轨与校准后归位。科技点调整参数，设备本体不会被销毁。 */
    static void show(GuiGraphics g,ItemStack stack,int cx,int cy,float yaw,float pitch,float size,float time,
                     boolean inspect,float fold,dev.arglasses.core.smart.PlayerTech.Module module,int before,int after){
        int focus=module==null?-1:switch(module){
            case SCAN, IDENTIFICATION -> 9;
            case OPTICS -> 2;
            case COMMUNICATIONS, NAVIGATION -> 8;
            case POWER -> 3;
            default -> 1;
        };
        Minecraft mc=Minecraft.getInstance();
        var ir=mc.getItemRenderer();
        BakedModel model=ir.getModel(stack,mc.level,mc.player,0);
        if(!(model instanceof CompositeModel.Baked parts)){
            Calibration.preview(g,stack,cx,cy,size/16,yaw);return;
        }
        for(var name:PARTS)if(parts.getPart(name)==null){
            Calibration.preview(g,stack,cx,cy,size/16,yaw);return;
        }
        var p=g.pose();
        g.flush();p.pushPose();
        try{
            float separation=inspect?1:ramp(time/.32f)*(1-ramp((time-.61f)/.18f));
            float impulse=(float)exp(-pow((time-.79)/.038,2));
            p.translate(cx,cy,260);
            p.mulPose(Axis.XP.rotationDegrees(pitch+9*separation));
            p.mulPose(Axis.YP.rotationDegrees(180+yaw));
            size*=1+.027f*impulse;
            p.scale(size,-size,size);
            var buffers=mc.renderBuffers().bufferSource();
            var type=RenderType.entityTranslucent(InventoryMenu.BLOCK_ATLAS);
            var consumer=buffers.getBuffer(type);
            for(int i=0;i<PARTS.length;i++){
                // 旧件与新件分别走左右轨道，两条轨道在交接时错开高度。
                boolean swap=i==focus&&!inspect&&before!=after;
                for(int pass=0;pass<(swap?2:1);pass++){
                boolean incoming=pass==1;
                if(swap&&(incoming?time<.31f:time>.59f))continue;
                int grade=i==focus?Math.min(5,incoming?after:before):0;
                var piece=grade>0?parts.getPart(PARTS[i]+"_mk"+grade):null;
                if(piece==null)piece=parts.getPart(PARTS[i]);
                p.pushPose();
                try{
                    // 先沿光轴错开，再绕各自中心转动，避免镜片与框体在斜视下重叠。
                    float delay=i==8?.085f:i>=4?.025f:i*.025f;
                    float slide=inspect?1:ramp((time-delay)/.29f)*(1-ramp((time-.56f-delay)/.17f));
                    float z=DEPTH[i]*slide;
                    if(swap){
                        float away=incoming?1-ramp((time-.32f)/.33f):ramp((time-.27f)/.31f);
                        float rail=incoming?1:-1;
                        p.translate(rail*2.25*away,rail*.23*away,-.19*slide);
                        p.mulPose(Axis.YP.rotationDegrees(rail*away*54));
                        p.mulPose(Axis.ZP.rotationDegrees(rail*11*away));
                    }
                    boolean temple=i>=4&&i<8;
                    int side=i%2==0?-1:1;
                    p.translate(temple?side*.21*slide:z*.08,z*.34,z*.31);
                    // 两个轴承在原模型的 0.6 与 15.4 像素位置，电路片随同侧镜腿运动。
                    if(temple){
                        double x=side*7.4/16,axis=-1.95/16;
                        p.translate(x,0,axis);
                        p.mulPose(Axis.YP.rotationDegrees(side*(17*slide-72*fold)));
                        p.translate(-x,0,-axis);
                    }
                    p.mulPose(Axis.XP.rotationDegrees(-z*12));
                    p.mulPose(Axis.YP.rotationDegrees(-impulse*4+z*6));
                    p.translate(-.5,-.5,-.5);
                    int glow=i==focus||i==8||i==3?15:11+(int)(4*exp(-pow((time-.31-.034*i)/.124,2)));
                    ir.renderModelLists(piece,stack,glow<<20|glow<<4,
                        OverlayTexture.NO_OVERLAY,p,consumer);
                }finally{p.popPose();}
                }
            }
            buffers.endBatch(type);
        }finally{p.popPose();}
    }
}
