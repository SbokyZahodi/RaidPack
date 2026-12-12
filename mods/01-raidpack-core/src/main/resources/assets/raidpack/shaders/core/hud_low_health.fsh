#version 150

uniform sampler2D Sampler0;
uniform vec2 OutSize;
uniform float EffectTime;
uniform float Severity;
uniform float Pulse;

out vec4 fragColor;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

vec3 sampleClamped(vec2 uv) {
    vec2 halfPixel = 0.5 / OutSize;
    return texture(Sampler0, clamp(uv, halfPixel, 1.0 - halfPixel)).rgb;
}

void main() {
    vec2 uv = gl_FragCoord.xy / OutSize;
    vec2 aspect = vec2(OutSize.x / max(1.0, OutSize.y), 1.0);
    vec2 centered = (uv - 0.5) * aspect;
    float radial = length(centered);
    float scale1080 = max(0.5, OutSize.y / 1080.0);

    float sev = clamp(Severity, 0.0, 1.5);
    float normSev = min(1.0, sev);
    float pulse = clamp(Pulse, 0.0, 1.0);

    // Subtle fading-vision peripheral softness near critical HP; center remains sharp.
    float periph = smoothstep(0.30, 0.90, radial);
    float blurPx = smoothstep(0.35, 1.0, normSev) * periph * (2.6 + 1.1 * pulse);
    vec3 color = sampleClamped(uv);
    if (blurPx > 0.35) {
        vec2 off = vec2(blurPx * scale1080) / OutSize;
        vec3 soft = color * 0.36;
        soft += sampleClamped(uv + vec2( off.x,  off.y)) * 0.16;
        soft += sampleClamped(uv + vec2(-off.x,  off.y)) * 0.16;
        soft += sampleClamped(uv + vec2( off.x, -off.y)) * 0.16;
        soft += sampleClamped(uv + vec2(-off.x, -off.y)) * 0.16;
        color = mix(color, soft, smoothstep(0.35, 1.6, blurPx));
    }

    // Drain color toward cold lifeless grey as health slips away.
    float lum = dot(color, vec3(0.2126, 0.7152, 0.0722));
    float sceneLight = smoothstep(0.02, 0.26, lum);
    vec3 grey = vec3(lum) * vec3(0.95, 0.96, 0.98);
    float desat = clamp(sev * (0.74 + 0.12 * periph) + pulse * normSev * 0.08, 0.0, 0.88);
    color = mix(color, grey, desat);

    // Progressive darkening adapted to ambient brightness so night scenes stay readable.
    float darken = clamp((sev * 0.22 + pulse * normSev * 0.06) * mix(0.38, 1.0, sceneLight), 0.0, 0.28);
    color *= (1.0 - darken);

    // Organic dark charcoal-black vignette closing inward in rhythm with the heartbeat.
    float edgeNoise = vnoise(uv * aspect * 3.4 + vec2(EffectTime * 0.10, -EffectTime * 0.07));
    float innerEdge = mix(0.66, 0.36, clamp(normSev * 0.82 + pulse * 0.12, 0.0, 1.0));
    float tunnel = smoothstep(innerEdge, 0.98, radial + (edgeNoise - 0.5) * 0.10);
    float tunnelAlpha = clamp(tunnel * (sev * 0.48 + pulse * normSev * 0.14)
            * mix(0.52, 1.0, sceneLight), 0.0, 0.60);
    vec3 shadowTone = vec3(0.018, 0.018, 0.021);
    color = mix(color, shadowTone, tunnelAlpha);

    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
