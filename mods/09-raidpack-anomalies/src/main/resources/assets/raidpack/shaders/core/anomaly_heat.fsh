#version 150

uniform vec4 ColorModulator;
uniform float FlowTime;
uniform float NightBrightness;
in vec4 vertexColor;
in vec2 flowCoord;
out vec4 fragColor;

// Faint hot-air shimmer, not flame: near-transparent warm filaments scrolling
// fast upward inside a soft vertical envelope. Advection speeds are multiples
// of 64/1200 so the 1200s CPU clock wrap stays seamless (offset % 64 == 0).
float hash(vec2 p) {
    p = mod(p, 64.0);
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1,0)), f.x),
               mix(hash(i + vec2(0,1)), hash(i + vec2(1,1)), f.x), f.y);
}
float fbm2(vec2 p) {
    return noise(p) * 0.65 + noise(p * 2.13 + vec2(7.3, -3.1)) * 0.35;
}
float fbm(vec2 p) {
    return noise(p) * 0.55 + noise(p * 2.13 + vec2(7.3, -3.1)) * 0.30
         + noise(p * 4.31 + vec2(-5.7, 9.2)) * 0.15;
}
void main() {
    float y = clamp(flowCoord.y, 0.0, 1.0);
    float env = smoothstep(0.0, 0.18, y) * (1.0 - smoothstep(0.45, 1.0, y));
    if (env < 0.004) {
        discard;
    }
    float x = flowCoord.x * 2.0 - 1.0;
    float streaks = fbm(vec2(flowCoord.x * 9.0, flowCoord.y * 3.0 - FlowTime * 4.266667));
    float wobble = fbm2(vec2(flowCoord.x * 4.0 + 3.7, flowCoord.y * 5.0 - FlowTime * 6.4)) - 0.5;
    float cx = x + wobble * (0.10 + y * 0.45);
    // Thin bright filaments from ridged noise.
    float fil = 1.0 - abs(streaks * 2.0 - 1.0);
    fil = fil * fil;
    float body = (1.0 - smoothstep(0.0, 0.9, abs(cx))) * env;
    float a = (fil * 0.7 + 0.15) * body;
    // Barely warm white, slightly amber toward the ground.
    vec3 color = mix(vec3(1.0, 0.92, 0.82), vec3(1.0, 0.72, 0.45), (1.0 - y) * 0.55);
    fragColor = vec4(color * NightBrightness, a * vertexColor.a) * ColorModulator;
}