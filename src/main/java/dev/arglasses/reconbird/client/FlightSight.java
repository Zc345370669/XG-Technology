package dev.arglasses.reconbird.client;

import com.mojang.math.Axis;
import dev.arglasses.client.camera.BirdLensRig;
import dev.arglasses.client.camera.ReconCameraRenderer;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import static java.lang.Math.*;

/** 全屏光学瞄具。世界前向、观察轴、真实位移分别投影，不能把方向键当速度计。 */
final class FlightSight {
    private FlightSight(){}
    static void model(RenderLevelStageEvent e,ReconBirdEntity b){
        if(b==null||BirdLensRig.glass(b)||BirdLensRig.detached(b)||ReconCameraRenderer.capturing())return;
        var mc=Minecraft.getInstance();
        var p=e.getPoseStack();
        float dt=e.getPartialTick().getGameTimeDeltaPartialTick(false);
        float yaw=BirdLensRig.noseYaw(b,dt), pitch=BirdLensRig.nosePitch(b,dt);
        if(p==null||abs(Mth.wrapDegrees(yaw-e.getCamera().getYRot()))>92)return;
        p.pushPose();
        try{
            // 渲染原点在双目传感器。局部负 Z 为喙尖；视图变换已包含观察角，禁止再次减去自由观察量。
            p.mulPose(Axis.YP.rotationDegrees(180-yaw));
            p.mulPose(Axis.XP.rotationDegrees(-pitch));
            p.scale(-.0625f,-.0625f,.0625f);
            p.translate(0,2.66,5.65);
            AvianPlating.pilot(p,mc.renderBuffers().bufferSource());
        }finally{p.popPose();}
    }

    /** 取客户端实际插值位移，服务器限速或撞墙后不再按预测按键显示前进。 */
    static Vec3 motion(ReconBirdEntity b){
        var d=b.position().subtract(b.xo,b.yo,b.zo);
        return d.lengthSqr()>4?Vec3.ZERO:d;
    }
    /** 左侧水平速度，右侧世界高度。刻度在固定读数下连续滚动，零点不随摄像机漂移。 */
    private static void tape(GuiGraphics g,Minecraft mc,int side,double value,String name,String sub){
        int w=g.guiWidth(),cy=g.guiHeight()/2;
        int axis=side<0?62:w-62, x=axis+side*28;
        int span=min(56,cy-54);
        if(span<24)return;
        int base=(int)floor(value);
        for(int i=-7;i<=7;i++){
            int y=cy+(int)round((value-base-i)*8);
            if(abs(y-cy)>span)continue;
            int len=floorMod(base+i,5)==0?13:5;
            int a=round(194*(1-abs(y-cy)/(float)(span+12)));
            g.fill(axis,y,axis+side*len,y+1,a<<24|0xb4f6ff);
        }
        g.fillGradient(x-24,cy-10,x+24,cy+10,0xc3041727,0x80042032);
        g.fill(axis-1,cy-9,axis+1,cy+10,0xff78edff);
        g.drawCenteredString(mc.font,name,x,cy-23,0xff93e6fc);
        g.drawCenteredString(mc.font,String.format(java.util.Locale.ROOT,"%.1f",value),x,cy-4,0xfff0feff);
        g.drawCenteredString(mc.font,sub,x,cy+15,0xffc9faff);
    }

    /** LINK 表示标称通讯半径余量，不冒充实测信号强度。返航提示使用机头相对方位。 */
    static void telemetry(GuiGraphics g,Minecraft mc,ReconBirdEntity b,Vec3 speed,boolean danger,boolean control){
        int w=g.guiWidth(),h=g.guiHeight(),ice=0xffc1f6ff,warn=0xffff9460;
        var home=mc.player.position().subtract(b.position());
        float yaw=BirdLensRig.noseYaw(b,mc.getTimer().getGameTimeDeltaPartialTick(false));
        int heading=round(Mth.wrapDegrees((float)toDegrees(atan2(-home.x,home.z))-yaw));
        double link=1-home.length()/max(1.,dev.arglasses.core.smart.PlayerTech.communications(mc.player));
        int power=b.telemetryEnergy();
        String mode=!control?"OBS":BirdLensRig.free(b)?"FREE":BirdLensRig.tail(b)?"CHASE":BirdLensRig.glass(b)?"OPTIC":"NOSE";
        g.fillGradient(0,0,w,42,0x9607192d,0x00031420);
        g.fillGradient(0,h-41,w,h,0x00031420,0xa6081929);
        g.drawString(mc.font,mode,10,9,ice,true);
        for(int i=0;i<5;i++)g.fill(49+i*4,18-i*2,52+i*4,19,i<link*5?(link<.2?warn:ice):0x60334455);
        int tone=power>=0&&power<=15?warn:ice;
        g.drawString(mc.font,power<0?"--":power+"%",w-34,10,tone,true);
        for(int i=0;i<10;i++)g.fill(w-78+i*4,11,w-75+i*4,17,power>10*i?tone:0x60406577);
        tape(g,mc,-1,speed.horizontalDistance()*20,"SPD","m/s");
        tape(g,mc,1,b.getY(),"ALT",String.format(java.util.Locale.ROOT,"%+.1f",speed.y*20));
        if(danger)g.drawCenteredString(mc.font,"!  "+net.minecraft.network.chat.Component.translatable("flight.arglasses.obstacle").getString(),w/2,39,warn);
        g.drawString(mc.font,"HOME  "+round(home.length())+"m  "+(heading>0?"+":"")+heading+"°",10,h-18,ice,true);
        String label=b.activityLabel().getString();
        if(b.telemetryWaypointIndex()>=0)label+=" "+(b.telemetryWaypointIndex()+1)+"/"+b.telemetryWaypointCount();
        label=mc.font.plainSubstrByWidth(label,w/3);
        g.drawString(mc.font,label,w-10-mc.font.width(label),h-18,ice,true);
    }
    static void instruments(GuiGraphics g,Minecraft mc,ReconBirdEntity b,Vec3 v){
        var cam=mc.gameRenderer.getMainCamera();
        int w=g.guiWidth(),h=g.guiHeight(),cx=w/2,cy=h/2;
        float head=BirdLensRig.noseYaw(b,mc.getTimer().getGameTimeDeltaPartialTick(false));
        float look=cam.getYRot(), pitch=cam.getXRot();
        int ink=0xffa2f9ff, gold=0xffffc153;
        double focal=h*.5/tan(toRadians(BirdLensRig.fullscreenFov(mc,(double)w/h))*.5);
        var forward=Vec3.directionFromRotation(pitch,look);
        var right=Vec3.directionFromRotation(0,look+90);
        var up=right.cross(forward);
        int hdg=floorMod(round(head)+180,360);
        int shift=round(Mth.wrapDegrees(look-head));
        int bar=min(w/6,76);
        for(int d=-180;d<180;d+=10){
            float angle=Mth.wrapDegrees(d-look);
            if(abs(angle)>45)continue;
            int x=cx+round(angle*bar/45);
            g.fill(x,15,x+1,d%30==0?21:18,0xb5a3ebff);
            if(d%90==0)g.drawCenteredString(mc.font,"SWNE".substring(floorMod(d/90,4),floorMod(d/90,4)+1),x,4,ink);
        }
        g.drawCenteredString(mc.font,String.format(java.util.Locale.ROOT,"%03d°  %s%+d°",hdg,BirdLensRig.free(b)?"FREE ":"CAM ",shift),cx,24,ink);
        g.fill(cx-1,cy-1,cx+1,cy+1,0xfff4ffff);
        double bank=max(-.32,min(.32,v.dot(Vec3.directionFromRotation(0,head+90))*.6));
        for(int k:new int[]{-1,1})for(int n=24;n<53;n++){
            int y=cy+(int)round(clamp(tan(toRadians(pitch))*focal,-h*.26,h*.26)+bank*n*k);
            g.fill(cx+n*k,y,cx+n*k+1,y+1,n%9==0?0x55ffffff:0xa3bce7ec);
        }
        marker(g,mc,Vec3.directionFromRotation(BirdLensRig.nosePitch(b,mc.getTimer().getGameTimeDeltaPartialTick(false)),head),forward,right,up,focal,ink,false);
        if(v.lengthSqr()>.00025)marker(g,mc,v.normalize(),forward,right,up,focal,gold,true);
        else g.drawCenteredString(mc.font,"HOLD",cx,cy+23,ink);
    }
    /** 后半球不做负深度透视除法。正后退固定落到底边并标明 REV。 */
    private static void marker(GuiGraphics g,Minecraft mc,Vec3 ray,Vec3 f,Vec3 right,Vec3 up,double focal,int rgb,boolean track){
        int cx=g.guiWidth()/2,cy=g.guiHeight()/2;
        double z=ray.dot(f),x=ray.dot(right),y=-ray.dot(up);
        boolean back=z<-.7;
        if(back&&abs(x)<.22){y=1;x=0;}
        // 左右各保留仪表宽度。大偏角侧移标记停在刻度内侧，不能覆盖读数。
        double scale=min(max(18,cx-86)/max(.001,abs(x)),max(18,cy-68)/max(.001,abs(y)));
        scale=max(0,min(scale,focal/max(.001,z)));
        int u=cx+(int)round(x*scale),v=cy+(int)round(y*scale);
        if(track){
            for(int j=-5;j<=5;j++){
                int a=5-abs(j);
                g.fill(u+j,v-a,u+j+1,v-a+2,rgb);
                g.fill(u+j,v+a,u+j+1,v+a+2,rgb);
            }
            g.drawCenteredString(mc.font,back?"REV":"VEL",u,v+9,rgb);
        }else{
            g.fill(u-15,v,u-5,v+1,rgb);g.fill(u+5,v,u+15,v+1,rgb);
            g.fill(u,v-11,u+1,v-4,rgb);
            if(abs(x)+abs(y)>.04||z<0)g.drawCenteredString(mc.font,"HDG",u,v-21,rgb);
        }
    }
}
