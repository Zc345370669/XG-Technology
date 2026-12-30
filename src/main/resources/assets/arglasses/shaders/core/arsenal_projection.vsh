#version 150
in vec3 Position;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float GameTime;
out vec4 energyColor;
out vec3 viewPosition;
void main() {
    vec4 local = ModelViewMat * vec4(Position, 1.0);
    viewPosition = local.xyz;
    gl_Position = ProjMat * local;
    energyColor = Color;
}
