package dev.arglasses.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.reconbird.client.BirdCameraView;
import com.mojang.math.Axis;

/** 监听同步后的佩戴槽，不消费鼠标、不向服务器发送装备请求。动画可被世界切换打断。 */
public final class Calibration {
    private static ItemStack current=ItemStack.EMPTY,image=ItemStack.EMPTY;
    private static long start;
    private static boolean on,clicked;
    private static int slot;
    static boolean holding(Minecraft mc){
        if(image.isEmpty()||mc.screen!=null||mc.options.hideGui||BirdCameraView.hasBirdCamera(mc)
            ||!mc.options.getCameraType().isFirstPerson()||mc.player.isInvisible())return false;
        float u=(net.minecraft.Util.getMillis()-start)/(on?1570f:1080f);
        return u>=0&&u<1&&(on?u:1-u)<.61f;
    }
    /** 给第三人称手臂提供与本地光学槽一致的抓持包络，不写回服务端姿态。 */
    public static float grip(){
        if(start==0||image.isEmpty())return 0;
        float t=(net.minecraft.Util.getMillis()-start)/(on?1570f:1080f);
        return OpticBench.ramp(t/.22f)*(1-OpticBench.ramp((t-.5f)/.29f));
    }
    static void tick(Minecraft mc,boolean reset){
        if(reset||mc.player==null||!mc.player.isAlive()){
            current=image=ItemStack.EMPTY;start=0;on=false;return;
        }
        var worn=Equipment.worn(mc.player);
        if(Equipment.kind(current)==Equipment.kind(worn)){
            if(slot!=mc.player.getInventory().selected||mc.player.isUsingItem()||mc.player.swinging){
                image=ItemStack.EMPTY;start=0;
            }
            return;
        }
        slot=mc.player.getInventory().selected;clicked=false;
        on=Equipment.kind(worn)!=null;
        image=on?worn.copy():current;
        current=worn.copy();
        start=net.minecraft.Util.getMillis();
        OpticAudio.play(on?"wear":"off");
    }
    /** 只在眼镜状态改变后短时影响 AR 面板。暂停游戏、切物品均无需接管真实输入。 */
    static float deploy(int layer){
        if(!on||start==0)return 1;
        float t=Math.clamp((net.minecraft.Util.getMillis()-start-900-(layer%5)*54)/340f,0,1);
        return t*t*(3-2*t);
    }
    public static float lift(){
        if(!on)return Math.clamp((net.minecraft.Util.getMillis()-start-275)/705f,0,1);
        float x=Math.clamp((net.minecraft.Util.getMillis()-start)/884f,0,1);
        return 1-x*x*(3-2*x);
    }
    /** 本地摘除时暂存原来的镜框，只参与短暂绘制，不写回装备槽。 */
    public static ItemStack departing(){
        return !on&&start>0&&net.minecraft.Util.getMillis()-start<980?image:ItemStack.EMPTY;
    }
    /** 实际佩戴款式沿斜上方靠近眼点，随后转入双侧对准刻度。 */
    static void draw(GuiGraphics g,Minecraft mc){
        if(image.isEmpty()||mc.screen!=null||mc.player==null||!mc.options.getCameraType().isFirstPerson()
                ||mc.options.hideGui||BirdCameraView.hasBirdCamera(mc))return;
        float u=(net.minecraft.Util.getMillis()-start)/(on?1570f:1080f);
        if(u>=1){image=ItemStack.EMPTY;return;}
        float a=on?u:1-u;
        int cx=g.guiWidth()/2,cy=g.guiHeight()/2;
        float k=Math.clamp(a/.61f,0,1);k=k*k*(3-2*k);
        if(k<1){
            float grip=(float)Math.sin(k*Math.PI);
            float side=mc.player.getMainArm()==net.minecraft.world.entity.HumanoidArm.RIGHT?1:-1;
            // 两腕沿镜腿转轴合拢。锁扣随佩戴进度启闭，摘除时逆向收拢。
            float size=cy*(.68f+.31f*k+.86f*k*k*k);
            float x=cx+side*(1-k)*cx*.28f,y=cy*(2.24f-1.07f*k-.36f*grip);
            float yaw=side*(-31*(1-k)+grip*12);
            float fold=1-OpticBench.ramp((k-.03f)/.39f);
            if(!clicked&&k>.5&&on){clicked=true;OpticAudio.play("seat");}
            hands(g,mc,x,y,size,grip,yaw);
            OpticBench.show(g,image,Math.round(x),Math.round(y),yaw,10+15*grip,size,1,false,fold);
        }
        // 镜片通电从镜框两侧逐步推到视野中部，只在转场期间覆盖极低亮度。
        if(a>.33&&a<.9){
            int intensity=(int)(Math.sin((a-.33)/.57*Math.PI)*54);
            g.fillGradient(0,0,cx*2,cy*2,(intensity<<24)|0x14a4d2,0x00116483);
        }
        if(a>.4){
            float v=(a-.4f)/.6f;
            int alpha=(int)(Math.sin(v*Math.PI)*154);
            int reach=(int)(cx*(.09+.8*v));
            for(int side:new int[]{-1,1}){
                int x=cx+reach*side;
                for(int j=-9;j<=9;j++){
                    int w=j%3==0?10:4;
                    g.fill(x,cy+j*4,x-side*w,cy+j*4+1,(alpha<<24)|0xa8ffff);
                }
                g.fill(x-1,cy-54,x+1,cy+54,(alpha/2<<24)|0x62cdff);
            }
        }
    }
    /** 沿用本地玩家皮肤。隐身或玩家模型被其他渲染器完全接管时只画光学设备。 */
    private static void hands(GuiGraphics g,Minecraft mc,float x,float y,float size,float reach,float yaw){
        var player=mc.player;
        if(player.isInvisible()||!(mc.getEntityRenderDispatcher().getRenderer(player)
            instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer skin))return;
        var p=g.pose();var out=mc.renderBuffers().bufferSource();
        g.flush();
        for(int sign:new int[]{-1,1}){
            p.pushPose();
            try{
                float scale=size*.64f;
                p.translate(x+sign*size*(.488+.042*(1-reach)),y+size*(.021+.06*(1-reach)),250);
                p.scale(scale,-scale*1.57f,scale);
                p.mulPose(Axis.ZP.rotationDegrees(sign*(24+13*reach)));
                p.mulPose(Axis.YP.rotationDegrees(yaw+sign*23));
                p.mulPose(Axis.XP.rotationDegrees(23-12*reach));
                p.translate(.32*sign,-.64,0);
                if(sign>0)skin.renderRightHand(p,out,15728880,player);
                else skin.renderLeftHand(p,out,15728880,player);
                out.endBatch();
            }finally{p.popPose();}
        }
    }
    static void preview(GuiGraphics g,ItemStack lens,float x,float y,float scale,float yaw){
        var pose=g.pose();pose.pushPose();
        try{
            pose.translate(x,y,0);pose.scale(scale,scale,1);
            pose.mulPose(Axis.YP.rotationDegrees(yaw));
            pose.mulPose(Axis.ZP.rotationDegrees(yaw*.26f));
            g.renderItem(lens,-8,-8);
        }finally{pose.popPose();}
    }
}
