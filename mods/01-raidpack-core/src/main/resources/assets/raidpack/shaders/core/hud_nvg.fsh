#version 150

uniform sampler2D Sampler0;
uniform vec2 OutSize;
uniform float EffectTime;
uniform float Warmup;
uniform vec3 Tint;
// x = blurRadius (1080p px), y = gain, z = noiseStrength, w = vignetteStrength
uniform vec4 Params;
uniform float Aberration;

out vec4 fragColor;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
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

    // Keep center textures crisp like the headlamp view while old-lens softness grows toward edges.
    float edgeFactor = smoothstep(0.18, 0.86, radial);
    float radius = Params.x * scale1080 * mix(0.32, 1.32, edgeFactor);
    vec2 px = radius / OutSize;

    vec3 centerSample = sampleClamped(uv);
    vec3 blur = centerSample * 0.36;
    blur += sampleClamped(uv + vec2( px.x,  0.0)) * 0.09;
    blur += sampleClamped(uv + vec2(-px.x,  0.0)) * 0.09;
    blur += sampleClamped(uv + vec2( 0.0,  px.y)) * 0.09;
    blur += sampleClamped(uv + vec2( 0.0, -px.y)) * 0.09;
    blur += sampleClamped(uv + vec2( px.x,  px.y) * 0.85) * 0.07;
    blur += sampleClamped(uv + vec2(-px.x,  px.y) * 0.85) * 0.07;
    blur += sampleClamped(uv + vec2( px.x, -px.y) * 0.85) * 0.07;
    blur += sampleClamped(uv + vec2(-px.x, -px.y) * 0.85) * 0.07;

    // Subtle edge chromatic aberration from cheap single-element glass.
    vec2 dir = radial > 0.0001 ? normalize(centered) : vec2(0.0);
    float chroma = Aberration * scale1080 * smoothstep(0.24, 0.90, radial) * 0.55;
    vec2 chromaUv = dir * chroma / OutSize;
    blur.r = mix(blur.r, sampleClamped(uv + chromaUv).r, 0.42);
    blur.b = mix(blur.b, sampleClamped(uv - chromaUv).b, 0.42);

    // Two-ring optical phosphor halation so real lamps / fires / anomalies bloom warmly in the dark.
    vec2 bloomInner = vec2(5.0 * scale1080) / OutSize;
    vec2 bloomOuter = vec2(14.0 * scale1080) / OutSize;
    vec3 ring1 = (
            sampleClamped(uv + vec2( bloomInner.x,  bloomInner.y)) +
            sampleClamped(uv + vec2(-bloomInner.x,  bloomInner.y)) +
            sampleClamped(uv + vec2( bloomInner.x, -bloomInner.y)) +
            sampleClamped(uv + vec2(-bloomInner.x, -bloomInner.y))) * 0.25;
    vec3 ring2 = (
            sampleClamped(uv + vec2( bloomOuter.x,  0.0)) +
            sampleClamped(uv + vec2(-bloomOuter.x,  0.0)) +
            sampleClamped(uv + vec2( 0.0,  bloomOuter.y)) +
            sampleClamped(uv + vec2( 0.0, -bloomOuter.y))) * 0.25;
    float luma1 = dot(ring1, vec3(0.299, 0.587, 0.114));
    float luma2 = dot(ring2, vec3(0.299, 0.587, 0.114));
    float flare = smoothstep(0.48, 0.96, luma1) * 0.26
                + smoothstep(0.55, 0.98, luma2) * 0.16;

    // Preserve deep shadow contrast on pillars while gently lifting dim peripheral details
    // and distant nighttime silhouettes.
    float luma = dot(blur, vec3(0.299, 0.587, 0.114));
    float gainLuma = luma * Params.y;
    float darkToe = smoothstep(0.0, 0.025, gainLuma);
    float lifted = pow(clamp(gainLuma, 0.0, 1.40), 0.90) * mix(0.82, 1.0, darkToe);
    float rawSignal = lifted + flare;
    float compressed = clamp((rawSignal * 1.06) / (1.0 + 0.18 * rawSignal), 0.0, 1.0);

    // Sculpted burnt-amber 1st-gen phosphor curve:
    // near-black shadows -> dark umber periphery -> warm bronze-amber midtones -> soft peach highlights.
    vec3 deepShadow = vec3(0.010, 0.004, 0.0015);
    vec3 umberTone  = vec3(0.24, 0.11, 0.042);
    vec3 midTone    = Tint;
    vec3 hotTone    = vec3(1.00, 0.86, 0.64);
    vec3 phosphor;
    if (compressed < 0.22) {
        phosphor = mix(deepShadow, umberTone, compressed / 0.22);
    } else if (compressed < 0.68) {
        phosphor = mix(umberTone, midTone, (compressed - 0.22) / 0.46);
    } else {
        phosphor = mix(midTone, hotTone, (compressed - 0.68) / 0.32);
    }

    // Preserve subtle original surface hue (15%) in mid/high tones so rust, hazard markings,
    // blood and colored anomalies read naturally inside the warm amber tube.
    float hueKeep = 0.15 * smoothstep(0.04, 0.28, compressed);
    vec3 tinted = mix(phosphor, blur * mix(vec3(1.0), midTone * 1.45, 0.55), hueKeep);

    // Fine 1st-gen tube grain (richest in dim peripheral shadows, quiet in pitch-black crevices)
    // plus faint analog scanlines.
    float grainSeed = floor(EffectTime * 24.0);
    float grain = hash12(floor(gl_FragCoord.xy / max(1.0, scale1080)) + vec2(grainSeed * 17.0, grainSeed * 43.0)) - 0.5;
    float grainMask = mix(1.35, 0.40, compressed) * smoothstep(0.008, 0.055, compressed);
    tinted += grain * Params.z * grainMask * vec3(1.00, 0.76, 0.48);
    float scan = 1.0 - 0.020 * sin(gl_FragCoord.y * 1.55 / max(1.0, scale1080));
    tinted *= scan;

    // Smooth optical corner vignette that frames the dark periphery without blocking sights.
    float vignette = 1.0 - Params.w * smoothstep(0.46, 1.08, radial);
    tinted *= clamp(vignette, 0.14, 1.0);

    // Brief turn-on phosphor surge.
    float w = clamp(Warmup, 0.0, 1.0);
    float surge = 1.0 + 0.22 * (1.0 - w) * smoothstep(0.0, 0.35, w);
    vec3 finalColor = mix(centerSample, tinted * surge, smoothstep(0.0, 0.22, w));

    fragColor = vec4(clamp(finalColor, 0.0, 1.0), 1.0);
}
