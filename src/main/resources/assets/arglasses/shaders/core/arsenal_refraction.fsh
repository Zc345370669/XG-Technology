#version 150

uniform sampler2D Sampler0;
uniform vec2 ScreenSize;
uniform float Interference;
in vec4 lens;
out vec4 fragColor;

void main() {
    vec2 local = lens.xy * 2.0 - 1.0;
    vec2 along=normalize(vec2(dFdx(local.y), dFdy(local.y)) + vec2(1e-8));
    // 四次范数让折射峰沿截角门框掠过，中心保持可辨。压力只在撕开、闭合时增强。
    vec2 q=local*local;
    float radius=sqrt(sqrt(dot(q,q)));
    float seam=sin(14.*local.y+3.*sin(11.*local.x)+lens.z*19.);
    radius+=.026*seam*smoothstep(.43,.82,radius)*(1.-smoothstep(.86,1.,radius));
    if (radius >= 1.0) discard;
    float edge = 1.0 - smoothstep(0.48, 1.0, radius);
    float front=radius-mix(.045,.93,smoothstep(.09,.98,lens.z));
    float shell=front*18.*exp(-85.*front*front);
    float inner = exp(-22.0 * abs(radius - mix(0.035, 0.63, lens.z)));
    float depth = sqrt(max(0.0, 1.0 - radius * radius));
    float trough = sin(23.0 * radius - 9.0 * lens.z + depth * 2.4);
    float slice = fract(sin(floor(gl_FragCoord.y / 12.0) * 129.7 + floor(lens.z * 18.0) * 71.8) * 43758.5453);
    float shear = step(.96, slice) * lens.a * lens.a * .012;
    vec2 pixel = gl_FragCoord.xy / ScreenSize;
    vec2 shift = (vec2(along.y,-along.x)*local.x + along*local.y) * edge * lens.a * (0.064 * shell + 0.022 * inner + 0.008 * trough - 0.083 * depth * (1.0-lens.z));
    shift += along * local.y * lens.a * edge * depth * .074;
    shift *= min(vec2(1.),vec2(.48)/max(vec2(.001),vec2(length(dFdx(local))*ScreenSize.x,length(dFdy(local))*ScreenSize.y)) * 16.);
    shift.x += shear * Interference * depth * (1.0 - radius);
    // 让剪切集中在裂口边缘，保护中央武装轮廓。
    float lips=smoothstep(.24,.77,radius);
    shift*=mix(.08,1.,lips);
    vec2 minimum = 1.0 / ScreenSize;
    vec2 maximum = 1.0 - minimum;
    vec3 color = texture(Sampler0, clamp(pixel + shift, minimum, maximum)).rgb;
    if (lens.a * Interference > 0.04) {
        color.r = texture(Sampler0, clamp(pixel + shift * (1.0 + .055 * Interference), minimum, maximum)).r;
        color.b = texture(Sampler0, clamp(pixel + shift * (1.0 - .051 * Interference), minimum, maximum)).b;
    }
    color += vec3(.075,.09,.16) * lips * depth * exp(-36.0*(lens.z-.58)*(lens.z-.58)) * lens.a * edge;
    fragColor = vec4(color, edge * smoothstep(0.0, 0.2, lens.a));
}
