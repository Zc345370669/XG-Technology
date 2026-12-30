#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
out float gateDistance;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float GameTime;

out vec4 tint;
out vec2 uv;
out vec3 normal;
out vec3 view;
flat out vec2 signal;
flat out float discharge;

void main() {
    vec4 p = ModelViewMat * vec4(Position, 1.0);
    // A seeded band splits a small part of the silhouette briefly, even on untextured faces.
    float strength = float(UV1.y & 255) / 255.0;
    float clock = GameTime * 4200.0 + float(UV1.x) * .731;
    float band = .5 + .5 * sin(p.y * 3.0 + clock);
    p.x += smoothstep(.91, .99, band) * strength * sin(clock) * .095;
    gl_Position = ProjMat * p;
    gateDistance=UV2.y==16383?float(UV2.x)/256.:256.;
    tint = Color;
    uv = UV0;
    normal = mat3(ModelViewMat) * Normal;
    view = p.xyz;
    discharge = float(UV1.y >> 8)/127.0;
    signal = vec2(float(UV1.x), float(UV1.y & 255) / 255.0);
}
