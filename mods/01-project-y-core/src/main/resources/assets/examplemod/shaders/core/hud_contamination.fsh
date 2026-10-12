#version 150

uniform sampler2D Sampler0;
uniform vec2 OutSize;
uniform float EffectTime;
// bio, thermal, radiation: normalized server levels multiplied by local visual preferences.
uniform vec3 Contamination;
out vec4 fragColor;

float hash21(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float edgeMask(vec2 uv, float width) {
    vec2 border = min(uv, 1.0 - uv);
    return 1.0 - smoothstep(0.0, width, min(border.x, border.y));
}

vec3 bioDroplet(vec3 color, vec2 uv, vec2 center, vec2 radius, float strength) {
    vec2 p = (uv - center) * vec2(OutSize.x / OutSize.y, 1.0) / radius;
    float d = length(p);
    float aa = max(1.0 / (OutSize.y * min(radius.x, radius.y)), 0.012);
    float body = 1.0 - smoothstep(0.80, 1.0 + aa, d);
    float rim = smoothstep(0.72, 0.88, d) * (1.0 - smoothstep(0.97, 1.0 + aa, d));
    float light = clamp(dot(p, normalize(vec2(-0.6, 0.8))), -1.0, 1.0);
    color = mix(color, vec3(0.32, 0.43, 0.12), body * strength * 0.18);
    return color + rim * strength * light * vec3(0.075, 0.095, 0.025);
}

// A sparse screen-space field of tiny, independent flashes. No whole-screen flash or green tint.
float whiteFlecks(vec2 uv, float strength) {
    vec2 grid = uv * vec2(OutSize.x / OutSize.y, 1.0) * 12.0;
    vec2 cell = floor(grid);
    float seed = hash21(cell + 19.7);
    float period = mix(1.1, 2.1, seed);
    float clock = (EffectTime + seed * 17.0) / period;
    float cycle = floor(clock);
    float phase = fract(clock) * period;
    vec2 key = cell + vec2(cycle * 37.0, cycle * 11.0);
    vec2 position = 0.17 + 0.66 * vec2(hash21(key), hash21(key + 83.2));
    vec2 offsetPixels = (fract(grid) - position) * OutSize.y / 12.0;
    float radius = mix(0.7, 1.7, hash21(key + 7.3)) * max(0.8, OutSize.y / 1080.0);
    float d = length(offsetPixels);
    // Most fragments cannot belong to a fleck; skip its remaining work.
    if (d > radius + 2.0) return 0.0;
    float duration = mix(0.055, 0.14, hash21(key + 29.1));
    float pulse = smoothstep(0.0, 0.012, phase) * (1.0 - smoothstep(duration * 0.45, duration, phase));
    float density = step(hash21(key + 51.2), min(0.92, 0.18 + strength * 0.65));
    float centerClear = mix(0.4, 1.0, smoothstep(0.08, 0.42, length(uv - 0.5)));
    float core = 1.0 - smoothstep(radius * 0.35, radius + 0.7, d);
    float glow = (1.0 - smoothstep(radius, radius + 2.0, d)) * 0.16;
    return clamp((core + glow) * pulse * density * centerClear * min(1.0, strength * 2.5), 0.0, 1.0);
}

void main() {
    vec2 uv = gl_FragCoord.xy / OutSize;
    vec3 severity = clamp(Contamination, vec3(0.0), vec3(1.5));
    float thermalEdge = edgeMask(uv, 0.20);
    vec2 sceneUV = uv;
    if (severity.y > 0.0001 && thermalEdge > 0.0) {
        // At full intensity the displacement is roughly two pixels at 1080p, only near edges.
        vec2 wave = vec2(sin(uv.y * 83.0 + EffectTime * 2.8) + sin(uv.y * 39.0 - EffectTime * 1.7),
                         sin(uv.x * 67.0 - EffectTime * 2.2));
        sceneUV += wave * (1.6 / 1080.0) * vec2(OutSize.y / OutSize.x, 1.0)
                * thermalEdge * severity.y;
    }
    vec2 halfPixel = 0.5 / OutSize;
    vec3 color = texture(Sampler0, clamp(sceneUV, halfPixel, 1.0 - halfPixel)).rgb;

    if (severity.y > 0.0001) {
        float breathing = 0.93 + 0.07 * sin(EffectTime * 1.8);
        color = mix(color, vec3(0.72, 0.26, 0.055), thermalEdge * severity.y * 0.25 * breathing);
    }
    if (severity.x > 0.0001) {
        float uneven = 0.86 + 0.14 * sin(uv.x * 21.0 + sin(uv.y * 17.0));
        float breathing = 0.95 + 0.05 * sin(EffectTime * 1.1);
        float edge = edgeMask(uv, 0.16);
        color = mix(color, vec3(0.25, 0.36, 0.10), edge * uneven * breathing * severity.x * 0.32);
        color = bioDroplet(color, uv, vec2(0.035, 0.73), vec2(0.010, 0.016), severity.x);
        color = bioDroplet(color, uv, vec2(0.067, 0.31), vec2(0.006, 0.011), severity.x);
        color = bioDroplet(color, uv, vec2(0.025, 0.16), vec2(0.008, 0.013), severity.x);
        color = bioDroplet(color, uv, vec2(0.958, 0.57), vec2(0.009, 0.015), severity.x);
        color = bioDroplet(color, uv, vec2(0.935, 0.24), vec2(0.006, 0.010), severity.x);
        color = bioDroplet(color, uv, vec2(0.978, 0.85), vec2(0.007, 0.012), severity.x);
    }
    if (severity.z > 0.0001) color = mix(color, vec3(1.0), whiteFlecks(uv, severity.z));
    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
