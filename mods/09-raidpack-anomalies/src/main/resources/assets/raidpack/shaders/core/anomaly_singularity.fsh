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

float fbm(vec2 p) {
    return noise(p) * 0.55 + noise(p * 2.13 + vec2(5.1, -3.7)) * 0.30
         + noise(p * 4.19 + vec2(-2.9, 8.3)) * 0.15;
}

void main() {
    float tone = mix(0.38, 1.0, NightBrightness);
    if (flowCoord.x >= 1.5) {
        float r = clamp(flowCoord.x - 2.0, 0.0, 1.0);
        float ang = flowCoord.y * 6.2831853;
        float twist = ang + 5.2 * log(r + 0.18) - FlowTime * 1.9;
        vec2 sp = vec2(cos(twist), sin(twist)) * (1.8 + r * 3.0);
        float arms = fbm(sp + vec2(r * 4.5, -FlowTime * 0.35));
        float fine = noise(sp * 2.4 - vec2(FlowTime * 0.5, 0.0));
        float bands = smoothstep(0.24, 0.84, arms * 0.72 + fine * 0.28);
        float ring = smoothstep(0.0, 0.22, r) * (1.0 - smoothstep(0.48, 0.96, r));
        vec3 outerCol = vec3(0.04, 0.035, 0.055);
        vec3 midCol = vec3(0.14, 0.10, 0.18);
        vec3 innerCol = vec3(0.28, 0.22, 0.32);
        vec3 rgb = mix(outerCol, midCol, smoothstep(0.25, 0.80, bands));
        rgb = mix(rgb, innerCol, (1.0 - smoothstep(0.08, 0.38, r)) * bands * 0.55);
        float alpha = clamp(ring * (0.14 + 0.52 * bands) * vertexColor.a, 0.0, 1.0);
        fragColor = vec4(rgb * tone, alpha) * ColorModulator;
        return;
    }

    float fresnel = clamp(flowCoord.x, 0.0, 1.0);
    float ang = flowCoord.y * 6.2831853;
    float swirl = fbm(vec2(cos(ang) * 2.6 + FlowTime * 0.45, sin(ang) * 2.6 - FlowTime * 0.35));
    float ringBand = exp(-pow((fresnel - 0.78) / 0.09, 2.0));
    float outerFade = 1.0 - smoothstep(0.84, 1.0, fresnel);
    float coreMask = 1.0 - smoothstep(0.56, 0.74, fresnel);

    vec3 voidCol = vec3(0.008, 0.007, 0.012);
    vec3 ringCol = mix(vec3(0.13, 0.09, 0.17), vec3(0.24, 0.19, 0.28), swirl * 0.75);
    vec3 rgb = mix(voidCol, ringCol * tone, ringBand * (0.50 + 0.35 * swirl));
    float alpha = clamp(max(coreMask * 0.96, ringBand * 0.62) * outerFade * vertexColor.a, 0.0, 1.0);
    fragColor = vec4(rgb, alpha) * ColorModulator;
}