#version 150
uniform vec4 Field; // 流动相位、展开前沿、经过的里程、视距
uniform vec4 Style; // 路面透明度、亮度、消散系数、扫描模式
in vec2 uv;
in vec4 tint;
in float depth;
out vec4 fragColor;
float stripe(float v,float width){
    float a=max(.001,fwidth(v)*.65);
    return (1.-smoothstep(width-a,width+a,abs(fract(v+.5)-.5)))*(1.-smoothstep(.25,.75,a));
}
void main(){
    float x=abs(uv.x),s=uv.y;
    float d=abs(x-.815);
    float glow=exp(-12.*d);
    float core=1.-smoothstep(.026,.046+fwidth(x),d);
    float edge=1.-smoothstep(.86,1.,x);
    if(Style.w>0.){
        // 单根流柱的纵轴从触点向上。相位增加使码元向下移动，种子锁在已采样的面上。
        float key=floor(s), h=fract(s), t=Field.x;
        float lanes=uv.x*4.5+4.5;
        float lane=floor(lanes);
        float seed=fract(sin(dot(vec2(key,lane),vec2(17.31,53.71)))*1743.6);
        float y=h*(19.+seed*17.)+t*(.43+seed*.66)+key;
        float packet=fract(sin(floor(y)*13.439+seed*71.)*2883.72);
        float aa=clamp(fwidth(lanes)*.48,.025,.46);
        float stroke=1.-smoothstep(.18,.21+aa,abs(fract(lanes)-.5));
        float cell=1.-smoothstep(.29,.45,abs(fract(y)-.5));
        float ribbon=exp(-4.*x);
        float bits=stroke*cell*smoothstep(.19,.74,packet)*(1.-x*x);
        float head=exp(-h*39.)*(.6+.4*cos(12.*x));
        float fiber=exp(-18.*abs(uv.x+.08*sin(h*19.+key)));
        float sweep=exp(-11.*abs(fract(h*2.+t*.051+seed)-.5));
        float alpha=(.36*ribbon+.67*fiber+bits*(.97+.9*sweep)+head*1.9)*edge;
        vec3 color=mix(tint.rgb,vec3(.31,1.,.78),seed*.56);
        color=mix(color,vec3(.90,1.,1.),clamp(head*1.7+bits*sweep+fiber*.25,0.,1.));
        fragColor=vec4(color,tint.a*min(1.,alpha)*(1.-smoothstep(.23,1.,h)));
        return;
    }
    // 箭头沿弧长而非世界轴推进，转弯和上下坡时保持连续。
    float pulse=s*.56-Field.x;
    float wing=1.-smoothstep(.36,.47,x);
    float arrow=stripe(pulse+x*.248,.062-.045*x)*wing;
    float channel=exp(-42.*abs(x-.585))*stripe(s*.48-Field.x*.36,.36);
    float scale=stripe(s*3.,.056)*smoothstep(.595,.64,x)*(1.-smoothstep(.70,.75,x));
    float joint=stripe(s*.6,.055);
    core*=1.-joint*.58;
    float tail=stripe(pulse+.109+x*.215,.016)*(1.-smoothstep(.31,.42,x));
    float flow=stripe(pulse*.27,.06);
    float grid=max(stripe(uv.x*3.,.019),stripe(s*4.,.025))*.108;
    float trace=stripe(pulse*1.45,.145)*smoothstep(.60,.72,x);
    float behind=smoothstep(-1.2,.1,s-Field.z);
    float fade=Style.z*behind*smoothstep(.4,1.55,depth)*(1.-smoothstep(.66*Field.w,Field.w,depth));
    float tip=Field.y-s;
    float skeleton=exp(-14.*x)*smoothstep(0.,.75,tip)*(1.-smoothstep(.75,4.,tip));
    float fill=smoothstep(.5,4.,tip-1.2*x);
    float rim=smoothstep(-.7,.12,Field.y-s);
    float a=(Style.x+grid+.105*flow+.045*cos(pulse*6.28)+.68*arrow+.28*tail)*fill;
    a+=.58*skeleton+.27*exp(-2.*abs(tip-1.2*x-1.))+( .42*channel+.41*scale+.44*glow+.46*core+.16*trace)*rim;
    float shine=clamp(.68*core+.7*arrow+.36*tail+.14*flow+.14*trace,0.,1.);
    vec3 base=mix(tint.rgb,vec3(.075,.29,.70),.48*smoothstep(.22,.76,x));
    if(Style.w<-.5){
        bool flight=Style.w<-1.5;
        base=mix(base,flight?vec3(.57,.48,1.):vec3(.03,1.,.71),x);
        a+=flight?.26*joint:.095*(1.+sin(10.*s-Field.x*7.+x*5.));
    }
    fragColor=vec4(mix(base,vec3(.91,1.,1.),shine)*Style.y,min(.97,a)*fade*edge);
}
