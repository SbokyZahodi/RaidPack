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
    return noise(p) * 0.55 + noise(p * 2.09 + vec2(5.3, -2.7)) * 0.30
         + noise(p * 4.21 + vec2(-3.1, 7.4)) * 0.15;
}

void main() {
    if (vertexColor.a < 0.004) {
        discard;
    }
    if (flowCoord.x >= 3.5) {
        vec2 uv = vec2(flowCoord.x - 4.0, flowCoord.y);
        vec2 q = abs(uv * 2.0 - 1.0);
        float baseShape = q.x * 0.78 + q.y * 0.92;
        if (baseShape > 1.07) {
            discard;
        }
        float grit = noise(uv * 11.0);
        float shape = baseShape + (grit - 0.5) * 0.22;
        float mask = 1.0 - smoothstep(0.62, 0.95, shape);
        if (mask < 0.02) {
            discard;
        }
        vec3 rgb = vertexColor.rgb * (0.72 + 0.36 * grit) * NightBrightness;
        fragColor = vec4(rgb, vertexColor.a * mask) * ColorModulator;
        return;
    }
    float u = clamp(flowCoord.x, 0.0, 1.0);
    float v = clamp(flowCoord.y, 0.0, 1.0);
    float d = abs(v - 0.5) * 2.0;
    float across = exp(-d * d * 2.4) * (1.0 - smoothstep(0.62, 1.0, d));
    float along = smoothstep(0.0, 0.15, u) * (1.0 - smoothstep(0.75, 1.0, u));
    float phase = FlowTime * 0.104719755;
    vec2 advect = vec2(-FlowTime * 0.853333, sin(phase) * 0.35);
    float streak = fbm(vec2(u * 5.5, v * 3.0) + advect);
    float fine = noise(vec2(u * 12.0, v * 5.2) + advect * 1.5);
    float wisp = smoothstep(0.14, 0.78, streak * 0.70 + fine * 0.30);
    float alpha = across * along * (0.32 + 0.68 * wisp) * vertexColor.a;
    vec3 rgb = vertexColor.rgb * (0.82 + 0.28 * streak) * NightBrightness;
    fragColor = vec4(rgb, alpha) * ColorModulator;
}
