#version 150
uniform sampler2D MaskSampler;
uniform vec2 TexelSize;
uniform float LineScale;
uniform float HaloStrength;
uniform float HaloWidth;
uniform float HaloSoftness;
in vec2 uv;
out vec4 fragColor;
const vec2 spokes[8] = vec2[8](vec2(1,0),vec2(-1,0),vec2(0,1),vec2(0,-1),
                               vec2(.707,.707),vec2(-.707,.707),vec2(.707,-.707),vec2(-.707,-.707));

vec4 sampleEdge(vec2 point) { return texture(MaskSampler, clamp(point,vec2(0),vec2(1))); }

void main() {
    // 排除实体内部。取覆盖最强的一层，避免多实体叠加时累积亮度。
    if (sampleEdge(uv).a > .002) discard;
    vec4 edge = vec4(0.0);
    for (int i=0;i<8;i++) {
        vec2 step = spokes[i] * TexelSize;
        vec4 core = sampleEdge(uv + step * LineScale);
        core.a *= .9;
        if (core.a > edge.a) edge = core;
        if (HaloStrength > .001) {
            vec4 inner = sampleEdge(uv + step * HaloWidth * .58);
            inner.a *= HaloStrength * mix(.75,1.,HaloSoftness);
            vec4 outer = sampleEdge(uv + step * HaloWidth);
            outer.a *= HaloStrength * mix(.16,.32,HaloSoftness);
            if (inner.a > edge.a) edge = inner;
            if (outer.a > edge.a) edge = outer;
        }
    }
    if (edge.a < .003) discard;
    fragColor = vec4(min(edge.rgb,vec3(.97)),min(edge.a,.90));
}
