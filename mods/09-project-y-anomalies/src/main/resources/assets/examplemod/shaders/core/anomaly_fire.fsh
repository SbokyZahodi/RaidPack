#version 150

uniform vec4 ColorModulator;
uniform float FlowTime;
uniform float NightBrightness;
in vec4 vertexColor;
in vec2 flowCoord;
out vec4 fragColor;

// Value noise on a 64-cell lattice. Advection speeds below are multiples of
// 64/1200 so the 1200s CPU clock wrap stays seamless (offset % 64 == 0).
float hash(vec2 p) {
    p = mod(p, 64.0);
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1,0)), f.x),
               mix(hash(i + vec2(0,1)), hash(i + vec2(1,1)), f.x), f.y);
}
float fbm(vec2 p) {
    return noise(p) * 0.55 + noise(p * 2.13 + vec2(7.3, -3.1)) * 0.30
         + noise(p * 4.31 + vec2(-5.7, 9.2)) * 0.15;
}
void main() {
    float y = clamp(flowCoord.y, 0.0, 1.0);
    float x = flowCoord.x * 2.0 - 1.0;
    // Upward-scrolling turbulence, stronger toward the tip so tongues tear.
    float large = fbm(vec2(flowCoord.x * 3.0, flowCoord.y * 3.5 - FlowTime * 3.2)) - 0.5;
    float fine = fbm(vec2(flowCoord.x * 7.0 + 11.0, flowCoord.y * 8.0 - FlowTime * 6.4)) - 0.5;
    float sway = (large * 0.65 + fine * 0.30) * (0.12 + y * 1.05);
    float cx = x + sway;
    // Soft body: full at the coal bed, pinched to nothing at the tip.
    float vertical = 1.0 - y;
    vertical = vertical * vertical * (3.0 - 2.0 * vertical);
    float halfW = mix(0.68, 0.18, y);
    // Edge erosion eats the silhouette into separate licks higher up.
    float erosion = (large + 0.5) * 0.16 * y
                  + (fine + 0.5) * 0.10 * y;
    float d = halfW - abs(cx) - erosion;
    float density = smoothstep(0.0, 0.22, d);
    // Ragged tip fade and soft ground contact (no hard star base line).
    density *= 1.0 - smoothstep(0.72, 1.0, y + erosion * 0.25);
    density *= smoothstep(0.0, 0.045, y + 0.012);
    // Heat lives low and on the centerline; the column body stays orange.
    float heat = clamp(vertical * 0.90 - abs(cx) * 0.85 + density * 0.22, 0.0, 1.0);
    // Blackbody-ish ramp instead of flat cartoon yellow.
    vec3 color = mix(vec3(0.38, 0.025, 0.004), vec3(0.93, 0.22, 0.02), smoothstep(0.04, 0.42, heat));
    color = mix(color, vec3(1.0, 0.58, 0.14), smoothstep(0.42, 0.72, heat));
    color = mix(color, vec3(1.0, 0.93, 0.70), smoothstep(0.72, 0.95, heat));
    // Near-white root only at the very base center.
    float root = (1.0 - smoothstep(0.0, 0.30, abs(cx))) * (1.0 - smoothstep(0.02, 0.22, y));
    color += vec3(0.30, 0.22, 0.13) * root;
    // Hot base glows brighter overall; thin tips stay dim red.
    color *= 0.75 + 0.65 * density * vertical + 0.35 * root;
    fragColor = vec4(color * NightBrightness, density * vertexColor.a) * ColorModulator;
}
