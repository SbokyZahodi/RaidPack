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

    // Slight optical softness ("мыльность"), gently stronger toward lens edges.
    float radius = Params.x * scale1080 * mix(0.82, 1.48, smoothstep(0.12, 0.78, radial));
    vec2 px = radius / OutSize;

    vec3 centerSample = sampleClamped(uv);
    vec3 blur = centerSample * 0.28;
    blur += sampleClamped(uv + vec2( px.x,  0.0)) * 0.10;
    blur += sampleClamped(uv + vec2(-px.x,  0.0)) * 0.10;
    blur += sampleClamped(uv + vec2( 0.0,  px.y)) * 0.10;
    blur += sampleClamped(uv + vec2( 0.0, -px.y)) * 0.10;
    blur += sampleClamped(uv + vec2( px.x,  px.y) * 0.85) * 0.08;
    blur += sampleClamped(uv + vec2(-px.x,  px.y) * 0.85) * 0.08;
    blur += sampleClamped(uv + vec2( px.x, -px.y) * 0.85) * 0.08;
    blur += sampleClamped(uv + vec2(-px.x, -px.y) * 0.85) * 0.08;

    // Subtle edge chromatic aberration from cheap single-element glass.
    vec2 dir = radial > 0.0001 ? normalize(centered) : vec2(0.0);
    float chroma = Aberration * scale1080 * smoothstep(0.18, 0.88, radial) * 0.65;
    vec2 chromaUv = dir * chroma / OutSize;
    blur.r = mix(blur.r, sampleClamped(uv + chromaUv).r, 0.45);
    blur.b = mix(blur.b, sampleClamped(uv - chromaUv).b, 0.45);

    // Soft bright-source bloom so daylight / lamps mildly flare the old tube.
    vec2 bloomStep = px * 2.8;
    vec3 wide = (sampleClamped(uv + vec2(bloomStep.x, bloomStep.y))
            + sampleClamped(uv + vec2(-bloomStep.x, bloomStep.y))
            + sampleClamped(uv + vec2(bloomStep.x, -bloomStep.y))
            + sampleClamped(uv + vec2(-bloomStep.x, -bloomStep.y))) * 0.25;
    float wideLuma = dot(wide, vec3(0.299, 0.587, 0.114));
    float flare = smoothstep(0.58, 1.0, wideLuma) * 0.24;

    float luma = dot(blur, vec3(0.299, 0.587, 0.114));
    float signal = pow(clamp(luma * Params.y + flare, 0.0, 1.35), 0.86);
    float compressed = clamp(0.025 + signal * 0.96, 0.0, 1.15);

    // Warm artisanal orange phosphor curve: deep burnt rust shadows -> rich orange -> hot peach highlights.
    vec3 shadowTone = vec3(0.16, 0.055, 0.014);
    vec3 midTone = Tint;
    vec3 hotTone = vec3(1.0, 0.80, 0.46);
    vec3 phosphor = compressed < 0.60
            ? mix(shadowTone, midTone, compressed / 0.60)
            : mix(midTone, hotTone, clamp((compressed - 0.60) / 0.55, 0.0, 1.0));
    phosphor *= mix(0.24, 1.08, clamp(compressed, 0.0, 1.0));

    // Keep a whisper of original hue (7%) so bright lasers/anomalies remain distinguishable.
    vec3 tinted = mix(phosphor, blur * midTone * 1.35, 0.07);

    // Fine 1st-gen tube grain (stronger in shadows) + faint analog scanlines.
    float grainSeed = floor(EffectTime * 24.0);
    float grain = hash12(floor(gl_FragCoord.xy / max(1.0, scale1080)) + vec2(grainSeed * 17.0, grainSeed * 43.0)) - 0.5;
    tinted += grain * Params.z * mix(1.30, 0.60, clamp(signal, 0.0, 1.0)) * vec3(1.0, 0.72, 0.42);
    float scan = 1.0 - 0.024 * sin(gl_FragCoord.y * 1.55 / max(1.0, scale1080));
    tinted *= scan;

    // Gentle goggle vignette around the edges without blocking center sights.
    float vignette = 1.0 - Params.w * smoothstep(0.54, 1.06, radial);
    tinted *= clamp(vignette, 0.16, 1.0);

    // Brief turn-on phosphor surge.
    float w = clamp(Warmup, 0.0, 1.0);
    float surge = 1.0 + 0.25 * (1.0 - w) * smoothstep(0.0, 0.35, w);
    vec3 finalColor = mix(centerSample, tinted * surge, smoothstep(0.0, 0.22, w));

    fragColor = vec4(clamp(finalColor, 0.0, 1.0), 1.0);
}
