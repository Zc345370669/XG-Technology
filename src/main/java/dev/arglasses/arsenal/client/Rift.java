package dev.arglasses.arsenal.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import dev.arglasses.arsenal.*;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import static java.lang.Math.*;

/**
 * 局部裂隙沿投影自身前轴展开。截角矩形的四壁后掠收束，远端留空。
 * 每面直接写两个完整三角形，不跨投影续接顶点，也不注册可交互传送门。
 */
final class Rift {
    private static final double[] X={-.84,.84,1,1,.84,-.84,-1,-1,-.84},Y={1,1,.74,-.74,-1,-1,-.74,.74,1};
    private static double ease(double x){x=clamp(x,0.,1.);return x*x*(3-2*x);}
    static Vec3 normal(ArsenalPlan.Unit u,Vec3 axis){
        if(u.rotorcraft())return new Vec3(0,-1,0);
        if(u.type()==ArsenalPlan.Type.LIGHT)return new Vec3(0,1,0);
        return axis.normalize();
    }
    /** 载具采用实际适配包络。枪械在底部投影面上方成形，直升机由上方下降。 */
    static void draw(BufferBuilder out,Matrix4f m,ArsenalPlan.Unit u,Vec3 anchor,Vec3 normal,
                     double life,boolean exit,double gain,int tier){
        // 穿越中段降低中心能量，边缘保持薄亮；闭合时剩余纵深收回。
        double a=ease(life/.19)*(1-ease((life-.77)/.23));
        gain*=.80-.16*pow(sin(life*PI),2);
        if(a*gain<.004)return;
        var profile=ProjectionAirframe.find(u.content());
        boolean flat=abs(normal.y)>.92;
        double width=profile==null?u.radius()*.82:profile.halfWidth()*1.13;
        double height=flat?width:profile==null?.55:profile.height()*.59;
        var x=flat?new Vec3(cos(u.angle()),0,sin(u.angle())):new Vec3(normal.z,0,-normal.x).normalize();
        var y=normal.cross(x).normalize();
        double bank=flat?0:sin(u.seed())*(u.crossing()?.29:.055);
        Vec3 right=x.scale(cos(bank)).add(y.scale(sin(bank)));
        Vec3 up=y.scale(cos(bank)).subtract(x.scale(sin(bank)));
        Vec3 center=flat?anchor:anchor.add(0,profile==null?0:profile.height()*.48,0);
        double w=width*(.015+.985*ease((life-.045)/.25)*(1-ease((life-.72)/.19)));
        double h=height*(.15+.85*a);
        // 远壁随穿越方向偏折。各切片复用同一深度函数，保持四条接缝闭合。
        double depthScale=u.radius()*(u.crossing()?2.2:1.6)*a;
        Vec3 drift=right.scale(width*.19*sin(life*5+u.seed())).add(up.scale(height*.15*cos(life*4+u.seed())));
        int levels=tier<2?8:4;
        for(int depth=0;depth<levels;depth++){
            double t=(double)depth/levels,v=(double)(depth+1)/levels;
            Vec3 pos=center.subtract(normal.scale(t*depthScale)).add(drift.scale(t*t));
            Vec3 rear=center.subtract(normal.scale(v*depthScale)).add(drift.scale(v*v));
            for(int i=0;i<8;i++){
                var p=corner(pos,right,up,w,h,i,t);
                var q=corner(pos,right,up,w,h,i+1,t);
                var c=corner(rear,right,up,w,h,i+1,v);
                var d=corner(rear,right,up,w,h,i,v);
                // 喉部亮点沿深度推进，退场时反向。使用投影种子错开各侧能量缝。
                double phase=life*(u.crossing()?18:12)+u.seed()*.00001;
                double pulse=pow(.5+.5*cos(t*8.2+(exit?-phase:phase)+sin(i+u.seed())),4);
                if((i&1)==0&&tier<3){
                    double lane=.42+.29*sin(phase*.35+i);
                    double spread=.019+.13*pulse;
                    panel(out,m,p.lerp(q,lane),p.lerp(q,lane+spread),d.lerp(c,lane+spread*.62),d.lerp(c,lane),
                        ink(exit?0xb1acff:0x93faff,gain*a*(1-t)*(.13+.48*pulse)));
                }
                panel(out,m,p,q,c,d,ink(0x186cc2,gain*a*(1-t)*(.078+.18*pulse)));
                if(depth>0)continue;
                double flare=min(width,.3+height*1.4)*(.042+.016*sin(u.seed()+life*11+i));
                Vec3 n=q.subtract(p).normalize().cross(normal).normalize().scale(flare);
                // 逆光时以窄暗侧壁衬托断口。只包边，不向中央添加遮罩。
                Vec3 under=normal.scale(-depthScale*(.055+.03*pulse));
                panel(out,m,p,q,q.subtract(n.scale(1.8)).add(under),p.subtract(n.scale(1.8)).add(under),
                    ink(0x041132,gain*a*.83));
                panel(out,m,p,q,q.add(n.scale(2.3)),p.add(n.scale(2.3)),ink(0x159afa,gain*a*.29));
                panel(out,m,p,q,q.add(n.scale(.56)),p.add(n.scale(.56)),ink(exit?0xacbeff:0xacfaff,gain*a*.94));
                // 撕裂唇边分离成非对称尖楔，开合时抬离门面，中央保留真实的穿越视野。
                if(tier<2&&(i&1)==0){
                    double at=.46+.31*sin(phase*.38+i);
                    Vec3 edge=p.lerp(q,at),tip=edge.subtract(n.scale(2.6+pulse*4))
                            .add(normal.scale((exit?-1:1)*depthScale*(.08+.18*pulse)));
                    panel(out,m,p.lerp(q,at-.13),edge,tip,tip.lerp(edge,.16).add(n),
                        ink(0x59caff,gain*a*(.26+.44*pulse)));
                }
                var v0=p.lerp(q,.18+.08*sin(i+life*8));
                panel(out,m,v0,q,q.add(n),v0.add(n),ink(0x2ae4ff,gain*a*.44));
            }
        }
    }
    private static Vec3 corner(Vec3 p,Vec3 x,Vec3 y,double w,double h,int i,double depth){
        double k=1-.69*depth*depth;
        return p.add(x.scale(w*X[i]*k)).add(y.scale(h*Y[i]*k));
    }
    private static int ink(int rgb,double a){return rgb|((int)(clamp(a,0.,1.)*255)<<24);}
    private static void panel(BufferBuilder b,Matrix4f m,Vec3 p,Vec3 q,Vec3 r,Vec3 s,int c){
        ArsenalRenderer.quad(b,m,(float)p.x,(float)p.y,(float)p.z,(float)q.x,(float)q.y,(float)q.z,
            (float)r.x,(float)r.y,(float)r.z,(float)s.x,(float)s.y,(float)s.z,c);
    }
}
