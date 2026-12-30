#version 150
uniform sampler2D Sampler0;
uniform vec4 Field;
uniform vec4 Bounds;
uniform vec4 Style;
uniform vec4 Stage;
uniform vec4 Assembly;
in vec2 tex;
in vec4 rgba;
in vec3 loc;
out vec4 fragColor;
void main(){
    float d=length(loc.xz);
    float cut=-1000.;
    if(Bounds.y==1.)cut=loc.x;
    if(Bounds.y==2.)cut=loc.z;
    if(Bounds.y==3.)cut=(loc.x+loc.z)*.7071;
    if(Bounds.y==4.)cut=max(abs(loc.x),abs(loc.z))-Bounds.x*.5;


    if(d>Field.z || any(lessThan(loc.xz,Assembly.xy)) || any(greaterThan(loc.xz,Assembly.zw)) || cut>.001 || loc.y<Bounds.z)discard;
    vec4 s=texture(Sampler0,tex)*rgba;
    if(s.a<0.15)discard;
    float phase=min((Field.z-d)/max(2.,Bounds.x*.24),Stage.w*1.27);
    if(cut< -2. && Style.w<.5 && phase>1.15 && Stage.y==0. && Stage.z>=1.){
        fragColor=vec4(s.rgb,Style.y*s.a*Field.w);return;
    }
    float bevel=cut< -3.?0.:exp(-abs(cut)*3.);
    // 真实空间只着色可见的表面，避免为其计算沙盘五种显示模式与剖面梯度。
    if(Style.w>.5){
        float wake=Field.z-d;
        float impulse=exp(-wake*.43);
        // 采样点固定在真实表面。波后从高向低移动峰值，远距淡出次像素回波。
        float height=loc.y+1.43*wake;
        float lidar=pow(.5+.5*cos(height*2.3+loc.x*.34),12.);
        vec3 cell=fract(loc*2.+.5)-.5;
        float speck=(1.-smoothstep(.035,.16,length(cell)))*(1.-smoothstep(.32,.9,length(fwidth(loc))));
        fragColor=vec4(mix(s.rgb,vec3(.31,.86,1.),.73+impulse*.24),Style.y*(.035+.59*impulse+lidar*.17+speck*.37)*exp(-.047*wake));
        return;
    }
    vec3 f=abs(fract(loc)-.5);
    float edge=max(min(f.x,f.y),max(min(f.y,f.z),min(f.z,f.x)));
    float grid=smoothstep(.456,.5,edge)*clamp(1.2-length(fwidth(loc)),0.,1.);
    float pulse=pow(.5+.5*sin(loc.y*.9+Style.z*2.+loc.x*.09),8.);
    float lum=dot(s.rgb,vec3(.27,.56,.17));
    float front=1.-smoothstep(0.,max(1.,Field.z*.09),Field.z-d);
    vec3 cyan=vec3(.06,.81,1.);
    vec3 tech=mix(s.rgb,cyan*(.22+lum*.95),.77)+cyan*(grid*.32*Bounds.w+.09*pulse);
    vec3 n=normalize(cross(dFdx(loc),dFdy(loc))+vec3(1.e-9));
    float slope=1.-abs(n.y);
    float contour=1.-smoothstep(.015,.08,abs(fract(loc.y*.25+.5)-.5));
    vec3 survey=mix(vec3(.07,.49,.4),vec3(.99,.64,.2),smoothstep(0.,48.,loc.y-Bounds.z));
    survey=mix(survey,vec3(.78,.27,.17),slope*.63);
    if(s.b>s.r*1.45 && s.b>s.g*1.07)survey=vec3(.05,.38,.91);
    survey*=.52+.73*lum;
    survey+=vec3(.28,.35,.21)*contour;
    float hypsometric=1.-smoothstep(.018,.03+fwidth(loc.y)*.12,abs(fract(loc.y*.125+.5)-.5));
    tech+=hypsometric*vec3(.16,.28,.32)*smoothstep(.12,.72,slope);
    vec3 colors[5]=vec3[5](s.rgb,tech,mix(s.rgb,tech,.49),survey,mix(s.rgb,vec3(.14,.73,.92),.28)+.15*grid);
    vec3 rgb=mix(colors[int(Stage.x)],colors[int(Stage.y)],Stage.z);
    rgb+=bevel*mix(vec3(.12,.42,.77),vec3(.88,.82,.47),smoothstep(.76,.96,fract(loc.y*.25)));

    // 稳定层不再计算逐层装配、点云和扫描束。
    if(phase>=1.26){fragColor=vec4(rgb,Style.y*s.a*Field.w);return;}
    float sweep=exp(-abs(fract(loc.y*.09+Style.z*.34)-.5)*14.);
    {
        float stage=phase+smoothstep(.9,1.26,phase)*.20;
        float beam=exp(-abs(phase*1.45-.55-clamp((loc.y-Bounds.z)/max(18.,Bounds.x),0.,1.)*.65)*16.);
        float dots=1.-smoothstep(.12,.23,length(fract(loc*2.+.5)-.5));
        float lift=clamp((loc.y-Bounds.z)/max(18.,Bounds.x),0.,1.);
        float growth=stage-.03-lift*.68+.065*sin(loc.x*.36+loc.z*.17);
        rgb+=vec3(.25,.63,.84)*exp(-abs(growth)*22.)*(.6+.4*sweep);
        if(growth<0. && dots<.12)discard;
        float build=1.-smoothstep(.01,.65,growth);
        rgb=mix(rgb,cyan*(.34+.54*grid+contour*.27)+vec3(.64,.82,.99)*dots,build);
        rgb+=vec3(.21,.56,.75)*beam+cyan*build*grid*.27;
        fragColor=vec4(rgb,Style.y*s.a*Field.w*(1.-build*.24));
    }
}
