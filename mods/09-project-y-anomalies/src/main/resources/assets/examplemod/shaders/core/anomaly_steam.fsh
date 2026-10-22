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
    vec2 cell = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(cell), hash(cell + vec2(1, 0)), f.x),
               mix(hash(cell + vec2(0, 1)), hash(cell + vec2(1, 1)), f.x), f.y);
}
void main() {
    float variant = floor(flowCoord.x * 0.5);
    vec2 uv = vec2(flowCoord.x - variant * 2.0, flowCoord.y);
    vec2 q = uv * 2.0 - 1.0;
    // A continuous soft silhouette; no low-resolution texture or hard cloud outline.
    float phase = FlowTime * 0.104719755;
    vec2 drift = vec2(sin(phase), cos(phase)) * 1.8;
    vec2 p = uv * 3.2 + drift + vec2(variant * 7.13, variant * 3.79);
    float n = noise(p) * 0.65 + noise(p * 2.03) * 0.25 + noise(p * 4.07) * 0.10;
    float radial = dot(q, q);
    float edge = 1.0 - smoothstep(0.22, 1.0, radial);
    float vapor = exp(-radial * 1.7) * edge * (0.40 + n * 0.60);
    vec4 tint = vertexColor * ColorModulator;
    fragColor = vec4(tint.rgb * NightBrightness * (0.88 + n * 0.12), tint.a * vapor);
}
