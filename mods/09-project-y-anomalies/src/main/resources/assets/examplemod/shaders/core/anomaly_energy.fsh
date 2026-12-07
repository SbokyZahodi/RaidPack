#version 150

uniform vec4 ColorModulator;
uniform float FlowTime;
uniform float NightBrightness;
in vec4 vertexColor;
in vec2 flowCoord;
out vec4 fragColor;

void main() {
    float emissive = max(NightBrightness, 0.90);
    if (flowCoord.x >= 3.5) {
        vec2 uv = vec2(flowCoord.x - 4.0, flowCoord.y);
        vec2 p = uv * 2.0 - 1.0;
        float r2 = dot(p, p);
        if (r2 >= 1.0) {
            discard;
        }
        float glow = exp(-r2 * 4.8) * (1.0 - smoothstep(0.50, 1.0, r2));
        float ang = atan(p.y, p.x);
        float rays = 0.88 + 0.12 * sin(ang * 5.0 + FlowTime * 8.0) * cos(ang * 3.0 - FlowTime * 5.5);
        float core = exp(-r2 * 14.0);
        vec3 rgb = mix(vertexColor.rgb, vec3(1.0), core * 0.78) * emissive;
        float alpha = clamp((glow * 0.85 + core * 0.45) * rays * vertexColor.a, 0.0, 1.0);
        fragColor = vec4(rgb, alpha) * ColorModulator;
        return;
    }
    float endFade = 1.0;
    float u = flowCoord.x;
    if (u > 1.5) {
        u = clamp(u - 2.0, 0.0, 1.0);
    } else {
        u = clamp(u, 0.0, 1.0);
        endFade = smoothstep(0.0, 0.10, u) * smoothstep(1.0, 0.90, u);
    }
    float v = clamp(flowCoord.y, 0.0, 1.0);
    float d = abs(v - 0.5) * 2.0;
    float halo = exp(-d * d * 4.2) * (1.0 - smoothstep(0.68, 1.0, d));
    float core = exp(-d * d * 24.0);
    float surge = 0.90 + 0.10 * sin(u * 26.0 - FlowTime * 20.0);
    vec3 rgb = mix(vertexColor.rgb, vec3(1.0), core * 0.85) * surge * emissive;
    float alpha = clamp((halo * 0.72 + core * 0.55) * endFade * vertexColor.a, 0.0, 1.0);
    fragColor = vec4(rgb, alpha) * ColorModulator;
}
