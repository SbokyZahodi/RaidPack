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
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
               mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

float fbm2(vec2 p) {
    return noise(p) * 0.65 + noise(p * 2.13 + vec2(7.3, -3.1)) * 0.35;
}

float fbm(vec2 p) {
    return noise(p) * 0.55 + noise(p * 2.13 + vec2(7.3, -3.1)) * 0.30
         + noise(p * 4.31 + vec2(-5.7, 9.2)) * 0.15;
}

void main() {
    vec2 p = (flowCoord - 0.5) * 2.4;
    float r2 = dot(p, p);
    if (r2 > 1.15) {
        discard;
    }
    float r = sqrt(r2);
    float shape = 0.80 + (fbm2(p * 3.4) - 0.5) * 0.38;
    float edge = 1.0 - smoothstep(shape - 0.22, shape + 0.08, r);
    if (edge < 0.01) {
        discard;
    }
    float ash = fbm2(p * 9.0);
    float cracks1 = abs(fbm2(p * 14.0 + vec2(2.7, -1.3)) - 0.5);
    float cracks2 = abs(fbm2(p * 24.0 - vec2(4.1, 3.3)) - 0.5);
    float ember = max(1.0 - smoothstep(0.018, 0.075, cracks1),
                      (1.0 - smoothstep(0.012, 0.055, cracks2)) * 0.72);
    float breath = 0.68 + 0.32 * sin(FlowTime * 2.4 + ash * 10.0);
    float heat = clamp((vertexColor.r - 0.26) * 2.2, 0.12, 1.0);
    ember *= (1.0 - smoothstep(0.18, 0.88, r)) * heat * breath;

    vec3 soot = mix(vec3(0.024, 0.015, 0.012), vec3(0.095, 0.042, 0.022), ash) * NightBrightness;
    vec3 glow = ember * mix(vec3(0.75, 0.14, 0.02), vec3(1.0, 0.52, 0.10), heat) * max(NightBrightness, 0.88);
    vec3 color = soot + glow;
    float opacity = edge * (0.42 + ember * 0.52) * vertexColor.a;
    fragColor = vec4(color, opacity) * ColorModulator;
}