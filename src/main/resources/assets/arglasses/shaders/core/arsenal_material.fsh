#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float GameTime;
uniform vec3 MaterialOptions;
in vec4 tint;
in vec2 uv;
in vec3 normal;
in vec3 view;
flat in vec2 signal;
flat in float discharge;
out vec4 fragColor;

float noise(float x) { return fract(sin(x * 13.171 + 3.43) * 43758.5453); }

in float gateDistance;
void main() {
    float beat = floor(GameTime * 6400.0);
    float row = floor(gl_FragCoord.y / 4.0 + sin(uv.x*72.0)*.7);
    float band = noise(row + signal.x * 7.13 + beat * 17.6);
    float glitch = signal.y;
    float tear = step(0.87, band) * glitch;
    vec2 shift = vec2((noise(row + beat + signal.x) - .5) * .021 * tear, 0.0);
    // 无法用整面显隐代替逐片元裁切，尤其是大面积机翼。
    if(gateDistance<0.)discard;
    vec4 surface = texture(Sampler0, uv + shift);
    vec4 original=texture(Sampler0,uv);
    if(original.a<.075) discard;
    surface=mix(original,surface,.68*surface.a);
    float chip = noise(row * 83.0 + floor(gl_FragCoord.x / 7.0) + signal.x);
    float dropout=smoothstep(.67,.96,chip*.62+.38*noise(floor(uv.y*115.)+floor(uv.x*53.)+beat));
    surface.a*=1.-.56*tear*dropout;
    if (tear > .08) {
        surface.r = texture(Sampler0, uv + shift * 1.8).r;
        surface.b = texture(Sampler0, uv - shift * .75).b;
    }

    float brightness = dot(surface.rgb, vec3(.22, .69, .09));
    vec3 n = normalize(normal);
    float rim = pow(clamp(1.0 - abs(dot(n, normalize(view))), 0.0, 1.0), 3.0);
    float facing = .84 + .16 * abs(n.y);
    float scan = pow(.5 + .5 * sin(gl_FragCoord.y * (.12 + MaterialOptions.z * .43) - GameTime * 3300.0), 10.0);
    float grid = step(.90, fract(uv.x * 35.0)) * step(.92, fract(uv.y * 35.0));
    vec3 cyan = vec3(.13, .66, .76);
    vec3 body = mix(cyan * (.36 + brightness * .62), pow(surface.rgb, vec3(.81)), MaterialOptions.x);
    vec3 emission = cyan * (.047 + rim * (.72+.22*smoothstep(16.,65.,length(view))) + scan * MaterialOptions.z * .05 * glitch + grid * glitch * .14);
    float flow=pow(.5+.5*sin(view.y*2.7+uv.x*4.1-GameTime*5400.+signal.x),5.);
    emission+=vec3(.018,.19,.27)*(.10+.35*flow+.51*rim);
    vec3 color = body * tint.rgb * facing + emission * tint.rgb * MaterialOptions.y + cyan * tear * .11;
    float opacity = surface.a * tint.a * ColorModulator.a * (.87 + .13 * rim - tear * .12);
    // 只在宿主模型通过透明度测试的片元内放电。视空间分块随深度缩放。
    if(discharge > .015) {
        float epoch=floor(GameTime*7200.0 + signal.x*.13);
        float seed=noise(epoch+signal.x);
        vec2 q=view.xy * clamp(1.55/(.5 + abs(view.z)*.022),.48,3.0);
        if(seed>.55) q=q.yx;
        q+=vec2(seed,noise(seed));
        vec2 cell=floor(q);
        float key=dot(cell,vec2(7.7,32.4))+seed*61.0;
        vec2 f=fract(q);
        float u=f.x*9.0;
        float jitter=mix(noise(key+floor(u)),noise(key+floor(u)+1.0),fract(u))-.5;
        float y=f.y-.5-jitter*.37-(f.x-.5)*(noise(key-2.)-.5);
        float d=min(abs(y),abs(y-(f.x-.45)*.66)+.025+max(0.,.45-f.x));
        float w=clamp(fwidth(q.y)*.65,.016,.055);
        float mask=smoothstep(.0,.16,f.x)*(1.-smoothstep(.78,1.,f.x));
        float arc=discharge*mask*smoothstep(.26,.66,noise(key)+rim*.24);
        float core=arc*(1.-smoothstep(w*.25,w*1.7,d));
        color+=vec3(.035,.35,.88)*arc*exp(-12.*d)+vec3(.82,1.,1.)*core;
        opacity=mix(opacity,1.,core*.8);
    }
    float boundary=1.-smoothstep(.003,.065+min(.08,fwidth(gateDistance)),gateDistance);
    color=mix(color,vec3(.36,.89,1.),boundary*.42);
    fragColor = vec4(clamp(color * ColorModulator.rgb, 0.0, 1.0), opacity);
}
