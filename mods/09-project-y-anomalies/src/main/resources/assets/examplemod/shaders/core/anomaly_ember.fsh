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
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
               mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

float fbm(vec2 p) {
    return noise(p) * 0.55 + noise(p * 2.13 + vec2(7.3, -3.1)) * 0.30
         + noise(p * 4.31 + vec2(-5.7, 9.2)) * 0.15;
}

void main() {
    vec2 p = (flowCoord - 0.5) * 2.4;
    float r = length(p);
    float shape = 0.78 + (fbm(p * 3.4) - 0.5) * 0.35;
    float edge = 1.0 - smoothstep(shape - 0.20, shape + 0.08, r);
    float ash = fbm(p * 10.0);
    float cracks = abs(fbm(p * 18.0 + 2.7) - 0.5);
    float ember = 1.0 - smoothstep(0.025, 0.10, cracks);
    float breath = 0.72 + 0.28 * sin(FlowTime * 2.7 + ash * 11.0);
    float heat = clamp((vertexColor.r - 0.26) * 2.2, 0.10, 1.0);
    ember *= (1.0 - smoothstep(0.15, 0.86, r)) * heat * breath;
    // Charred ground remains dark; only narrow fissures and individual coals glow.
    vec3 soot = mix(vec3(0.020, 0.012, 0.009), vec3(0.090, 0.037, 0.016), ash);
    vec3 color = soot + ember * mix(vec3(0.55, 0.075, 0.01),
                                     vec3(1.0, 0.43, 0.07), heat);
    float opacity = edge * (0.38 + ember * 0.5) * vertexColor.a;
    fragColor = vec4(color * NightBrightness, opacity) * ColorModulator;
}
