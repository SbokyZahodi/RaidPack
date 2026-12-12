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
    vec2 cell = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(cell), hash(cell + vec2(1.0, 0.0)), f.x),
               mix(hash(cell + vec2(0.0, 1.0)), hash(cell + vec2(1.0, 1.0)), f.x), f.y);
}

float fbm2(vec2 p) {
    return noise(p) * 0.65 + noise(p * 2.13 + vec2(5.3, -3.1)) * 0.35;
}

float fbm(vec2 p) {
    return noise(p) * 0.55 + noise(p * 2.13 + vec2(5.3, -3.1)) * 0.30
         + noise(p * 4.21 + vec2(-4.1, 7.7)) * 0.15;
}

void main() {
    float phase = FlowTime * 0.104719755;
    vec2 drift = vec2(sin(phase), cos(phase)) * 0.65;
    vec2 p = flowCoord * 1.45 + drift;

    float swirl = fbm(p + vec2(fbm2(p * 1.6 - drift), fbm2(p * 1.8 + drift)) * 0.65);
    float boil = fbm2(p * 2.7 - drift * 1.3 + vec2(3.1, -2.4));
    float blister = smoothstep(0.66, 0.88, boil);

    // Murky, thick organic acid puddle: dark moss-olive sludge with subtle bioluminescent swirls.
    vec3 deepSludge = vec3(0.045, 0.095, 0.018);
    vec3 midAcid = mix(vec3(0.11, 0.24, 0.032), vertexColor.rgb * 0.36, 0.50);
    vec3 veinGlow = vec3(0.32, 0.62, 0.085);
    vec3 bubblePop = vec3(0.58, 0.86, 0.20);

    vec3 rgb = mix(deepSludge, midAcid, smoothstep(0.28, 0.68, swirl));
    rgb = mix(rgb, veinGlow, smoothstep(0.55, 0.82, swirl) * 0.68);
    rgb = mix(rgb, bubblePop, blister * 0.55);

    float edgeMask = 1.0;
    if (vertexColor.a < 0.52) {
        float shoreNoise = fbm2(flowCoord * 3.4 + drift * 0.3);
        edgeMask = smoothstep(0.02, 0.42, vertexColor.a + (shoreNoise - 0.5) * 0.18);
    }
    float night = mix(0.62, 1.0, NightBrightness);
    float alpha = clamp(vertexColor.a * edgeMask * (0.86 + 0.10 * swirl), 0.0, 0.90);
    fragColor = vec4(rgb * night, alpha) * ColorModulator;
}