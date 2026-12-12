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
    return noise(p) * 0.65 + noise(p * 2.09 + vec2(7.3, -3.1)) * 0.35;
}

float fbm(vec2 p) {
    return noise(p) * 0.55 + noise(p * 2.09 + vec2(7.3, -3.1)) * 0.30
         + noise(p * 4.17 + vec2(-5.7, 9.2)) * 0.15;
}

vec2 rotate(vec2 v, float a) {
    float s = sin(a);
    float c = cos(a);
    return vec2(c * v.x - s * v.y, s * v.x + c * v.y);
}

void main() {
    float variant = floor(flowCoord.x * 0.5);
    vec2 uv = vec2(flowCoord.x - variant * 2.0, flowCoord.y);
    vec2 q = uv * 2.0 - 1.0;
    float radial = dot(q, q);
    if (radial >= 1.24) {
        discard;
    }

    float phase = FlowTime * 0.104719755;
    float spinDir = mod(variant, 2.0) < 0.5 ? 1.0 : -1.0;
    vec2 rq = rotate(q, spinDir * phase * 3.0 + variant * 1.17);
    vec2 drift = vec2(sin(phase), cos(phase)) * 1.6;
    vec2 seedOff = vec2(variant * 7.13, variant * 3.79);

    vec2 warp = vec2(
        fbm2(rq * 1.8 + drift + seedOff) - 0.5,
        fbm2(rq * 1.8 - drift * 0.8 + seedOff + vec2(4.2, 1.9)) - 0.5
    );
    float billow = fbm(rq * 2.4 + warp * 1.35 + seedOff - vec2(0.0, FlowTime * 0.22));
    float eroded = radial + (0.5 - billow) * 0.55;
    float edge = 1.0 - smoothstep(0.18, 0.96, eroded);
    if (edge < 0.01) {
        discard;
    }
    float detail = noise(rq * 5.2 + warp * 2.1 + seedOff);
    float vapor = exp(-radial * 1.35) * edge * (0.45 + billow * 0.40 + detail * 0.15);

    // 3D puff self-shadowing: upper rim catches light, lower/dense core stays cooler.
    float shade = clamp(0.68 + q.y * 0.24 + (billow - 0.5) * 0.28, 0.45, 1.15);
    vec4 tint = vertexColor * ColorModulator;
    vec3 lit = mix(tint.rgb * 0.78, tint.rgb * 1.12 + vec3(0.08), clamp(shade - 0.5, 0.0, 1.0));
    fragColor = vec4(lit * NightBrightness, tint.a * vapor);
}