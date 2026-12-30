#version 150
uniform float GameTime;
in vec4 energyColor;
in vec3 viewPosition;
out vec4 fragColor;
void main() {
    if (energyColor.a < 0.01) discard;
    float ripple = sin(viewPosition.x * 1.35 + viewPosition.z * 0.7 + GameTime * 850.0);
    float scan = 0.91 + 0.075 * cos(gl_FragCoord.y * 1.05 + ripple * 0.95);
    vec3 edge = vec3(0.035, 0.12, 0.19) * (1.0 - scan);
    fragColor = vec4(energyColor.rgb * scan + edge, energyColor.a);
}
