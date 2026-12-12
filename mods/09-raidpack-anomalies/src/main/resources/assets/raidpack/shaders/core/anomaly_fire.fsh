#version 150

uniform vec4 ColorModulator;
uniform float FlowTime;
uniform float NightBrightness;
in vec4 vertexColor;
in vec2 flowCoord;
out vec4 fragColor;

float hash(vec2 p) {
    p = mod(p, 64.0);
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
               mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

float fbm(vec2 p) {
    return noise(p) * 0.55 + noise(p * 2.13 + vec2(7.3, -3.1)) * 0.30
         + noise(p * 4.31 + vec2(-5.7, 9.2)) * 0.15;
}

void main() {
    float y = clamp(flowCoord.y, 0.0, 1.0);
    float x = flowCoord.x * 2.0 - 1.0;

    float warp = fbm(vec2(flowCoord.x * 2.8, flowCoord.y * 2.4 - FlowTime * 2.666667)) - 0.5;
    float large = fbm(vec2(flowCoord.x * 3.8 + warp * 1.1, flowCoord.y * 3.4 - FlowTime * 3.733333)) - 0.5;
    float fine = fbm(vec2(flowCoord.x * 8.2 + 11.0 + warp * 1.5, flowCoord.y * 7.8 - FlowTime * 6.4)) - 0.5;

    float sway = (large * 0.65 + fine * 0.35) * (0.16 + y * 0.95);
    float cx = x + sway;

    // Rounded gaseous plume profile instead of a sharp triangle tip.
    float bodyCurve = sin(3.14159265 * pow(y, 0.58));
    float halfW = mix(0.62, 0.24, y) * (0.45 + 0.55 * bodyCurve);
    float erosion = (large + 0.5) * 0.28 * (0.35 + y) + (fine + 0.5) * 0.18 * (0.45 + y);
    float d = halfW - abs(cx) - erosion;
    float density = smoothstep(0.0, 0.28, d);
    density *= 1.0 - smoothstep(0.58, 1.0, y + erosion * 0.30);
    density *= smoothstep(0.0, 0.08, y);

    float vertical = 1.0 - y;
    vertical = vertical * vertical * (3.0 - 2.0 * vertical);
    float heat = clamp(vertical * 0.90 - abs(cx) * 0.72 + density * 0.26, 0.0, 1.0);
    vec3 color = mix(vec3(0.40, 0.024, 0.004), vec3(0.95, 0.24, 0.02), smoothstep(0.05, 0.42, heat));
    color = mix(color, vec3(1.0, 0.60, 0.14), smoothstep(0.42, 0.74, heat));
    color = mix(color, vec3(1.0, 0.95, 0.74), smoothstep(0.74, 0.96, heat));

    float root = (1.0 - smoothstep(0.0, 0.35, abs(cx))) * (1.0 - smoothstep(0.02, 0.26, y));
    color += vec3(0.30, 0.22, 0.12) * root;
    color *= 0.80 + 0.60 * density * vertical + 0.32 * root;

    float emissive = max(NightBrightness, 0.92);
    fragColor = vec4(color * emissive, density * vertexColor.a) * ColorModulator;
}
