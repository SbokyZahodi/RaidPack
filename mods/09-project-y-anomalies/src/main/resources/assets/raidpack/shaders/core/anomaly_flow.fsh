#version 150

uniform vec4 ColorModulator;
uniform float FlowTime;
uniform float NightBrightness;
in vec4 vertexColor;
in vec2 flowCoord;
out vec4 fragColor;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}
float noise(vec2 p) {
    vec2 cell = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(cell), hash(cell + vec2(1, 0)), f.x),
               mix(hash(cell + vec2(0, 1)), hash(cell + vec2(1, 1)), f.x), f.y);
}
void main() {
    // Periodic advection avoids a seam when the CPU clock wraps at 24000 ticks.
    float phase = FlowTime * 0.104719755;
    vec2 drift = vec2(sin(phase), cos(phase)) * 2.0;
    vec2 p = flowCoord + drift;
    float n = noise(p * 2.0) * 0.55 + noise(p * 4.1 - drift) * 0.30
            + noise(p * 8.3) * 0.15;
    float density = smoothstep(0.18, 0.8, n);
    vec4 color = vertexColor * ColorModulator;
    color.a *= density;
    color.rgb *= 0.65 + 0.35 * n;
    color.rgb *= NightBrightness;
    fragColor = color;
}
