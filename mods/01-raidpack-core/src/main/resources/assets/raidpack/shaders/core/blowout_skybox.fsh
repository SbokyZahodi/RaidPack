#version 150

uniform sampler2D SolidDepth;
uniform sampler2D SceneDepth;
uniform sampler2D SceneColor;

uniform mat4 InverseViewProjection;
uniform float SkyTime;
uniform float Daylight;
uniform float Intensity;
uniform float Flash;
uniform float BoltFlash;
uniform vec3 FlashDir;
uniform float SkyAlpha;
uniform float UseDepthMask;
uniform vec4 ColorModulator;

in vec2 screenUv;

out vec4 fragColor;

const mat2 OCT_ROT = mat2(0.80, -0.60, 0.60, 0.80);

float hash21(vec2 p) {
    vec2 q = mod(p, 289.0);
    float h = mod((q.x * 34.0 + 1.0) * q.x + q.y, 289.0);
    h = mod((h * 34.0 + 1.0) * h, 289.0);
    return h * (1.0 / 289.0);
}

float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = p - i;
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm4(vec2 p) {
    float sum = 0.0;
    float amp = 0.52;
    for (int i = 0; i < 4; i++) {
        sum += amp * valueNoise(p);
        p = OCT_ROT * p * 2.07 + vec2(13.7, -9.2);
        amp *= 0.49;
    }
    return sum;
}

float fbm3(vec2 p) {
    float sum = 0.0;
    float amp = 0.56;
    for (int i = 0; i < 3; i++) {
        sum += amp * valueNoise(p);
        p = OCT_ROT * p * 2.13 + vec2(-7.4, 19.1);
        amp *= 0.47;
    }
    return sum;
}

void main() {
    // Unproject two depths with the exact world matrices so the sky stays at
    // infinity while following camera rotation, bobbing, tilt, shake and FOV.
    vec4 nearPoint = InverseViewProjection * vec4(screenUv, -1.0, 1.0);
    vec4 farPoint = InverseViewProjection * vec4(screenUv, 0.0, 1.0);
    vec3 worldDir = normalize(farPoint.xyz / farPoint.w - nearPoint.xyz / nearPoint.w);

    float intensity = clamp(Intensity, 0.0, 1.0);
    float daylight = clamp(Daylight, 0.0, 1.0);
    float redness = smoothstep(0.0, 0.85, intensity);
    float flash = clamp(Flash, 0.0, 1.0);
    float boltFlash = clamp(BoltFlash, 0.0, 1.0);
    float t = SkyTime;

    float glassFactor = 1.0;
    if (UseDepthMask > 0.5) {
        vec2 sampleUv = screenUv * 0.5 + 0.5;
        float dSolid = texture(SolidDepth, sampleUv).r;
        if (dSolid < 0.999999) {
            discard;
        }
        float dScene = texture(SceneDepth, sampleUv).r;
        if (dScene < 0.999999) {
            // Sky viewed through translucent window glass: keep dark opaque mullions/frames
            // crisp while letting the crimson storm clouds and lightning flashes shine through.
            vec3 orig = texture(SceneColor, sampleUv).rgb;
            float bright = max(orig.r, max(orig.g, orig.b));
            float lo = mix(0.025, 0.085, daylight);
            float hi = mix(0.11, 0.26, daylight);
            float pane = smoothstep(lo, hi, bright);
            glassFactor = pane * clamp(0.76 + 0.16 * boltFlash + 0.08 * flash, 0.0, 0.94);
            if (glassFactor < 0.01) {
                discard;
            }
        }
    }

    // Prevailing wind direction synchronized with grass, tree canopies and outdoor gusts.
    vec2 windDir = vec2(0.8660254, 0.5);
    vec2 crossDir = vec2(-0.5, 0.8660254);

    // Curved planetary cloud dome projection: crisp overhead speed, smooth horizon compression.
    float domeY = max(worldDir.y, 0.0);
    float domeDist = 1.0 / (domeY + 0.19);
    vec2 domeXZ = worldDir.xz * domeDist;

    // Subtle slow cyclonic twist high overhead so the storm feels anchored to a massive vortex.
    float zenithMask = smoothstep(0.18, 0.92, domeY);
    float swirlAngle = zenithMask * (0.35 + 0.25 * intensity) * sin(t * 0.085);
    float sc = cos(swirlAngle);
    float ss = sin(swirlAngle);
    vec2 swirlXZ = vec2(domeXZ.x * sc - domeXZ.y * ss, domeXZ.x * ss + domeXZ.y * sc);

    // Layer 1: Upper churning storm deck with domain-warped boiling & rifts.
    vec2 highUv = swirlXZ * 0.68 - windDir * (t * 0.095);
    vec2 warp = vec2(
        fbm3(highUv * 0.72 + vec2(t * 0.044, -t * 0.030)),
        fbm3(highUv * 0.72 + vec2(-t * 0.035, t * 0.048) + vec2(6.3, -4.8))
    );
    float upperField = fbm4(highUv + (warp - 0.5) * 1.15);
    // Ridged cracks opening and pulsing inside the upper storm deck.
    float riftNoise = fbm3(highUv * 1.35 + (warp - 0.5) * 1.45 - windDir * (t * 0.042));
    float rift = pow(clamp(1.0 - abs(riftNoise * 2.0 - 1.0), 0.0, 1.0), 3.4);
    float riftPulse = 0.76 + 0.24 * sin(t * 1.45 + warp.x * 6.2 + warp.y * 4.7);

    // Layer 2: Fast, heavy ragged lower scud racing across the sky along the wind.
    vec2 lowUv = domeXZ * 1.18 - windDir * (t * 0.225) + crossDir * (sin(t * 0.13) * 0.09);
    vec2 lowWarp = (warp - 0.5) * 0.45;
    float lowRaw = fbm4(lowUv + lowWarp);
    // Offset sample toward the distant storm epicenter for pseudo-volumetric backlit cloud rims.
    vec2 epi2D = normalize(vec2(-0.78, -0.62));
    float lowLitSample = fbm3(lowUv + lowWarp + epi2D * 0.16);
    float lowerDensity = smoothstep(0.30, 0.76, lowRaw);
    float edgeFire = clamp(lowerDensity * (1.0 - smoothstep(0.28, 0.74, lowLitSample)) * 2.2, 0.0, 1.0);
    float thinRim = smoothstep(0.16, 0.46, lowRaw) * (1.0 - smoothstep(0.46, 0.75, lowRaw));

    // Distant storm epicenter near the horizon (opposite to outgoing wind).
    vec3 epiDir = normalize(vec3(epi2D.x, 0.09, epi2D.y));
    float epiAlign = max(dot(worldDir, epiDir), 0.0);
    float horizon = exp(-abs(worldDir.y) * 5.8);
    float epicenterGlow = pow(epiAlign, 3.2) * (0.35 + 0.65 * horizon);

    // Pre-red stormy overcast palette (scaled by daylight so night storms stay dark & moody).
    float ovLight = mix(0.22, 1.0, daylight);
    vec3 ovDeep = vec3(0.14, 0.16, 0.19) * ovLight;
    vec3 ovMid = vec3(0.30, 0.33, 0.37) * ovLight;
    vec3 ovBreak = vec3(0.49, 0.52, 0.57) * ovLight;
    vec3 ovLower = vec3(0.11, 0.125, 0.145) * ovLight;
    vec3 ovRim = vec3(0.44, 0.47, 0.52) * ovLight;
    vec3 ovHorizon = vec3(0.46, 0.49, 0.53) * ovLight;

    // Crimson blowout palette: brooding charred maroon, molten crimson clouds, blazing amber rifts.
    vec3 deepVoid = mix(ovDeep, vec3(0.06, 0.016, 0.022), redness);
    vec3 darkCrimson = mix(ovMid, vec3(0.24, 0.042, 0.022), redness);
    vec3 moltenRed = mix(ovBreak, vec3(0.76, 0.17, 0.032), redness);
    vec3 riftTint = mix(ovBreak * 0.55, vec3(1.18, 0.46, 0.11), redness);

    // Build upper storm canvas: starts as leaden stormy overcast, ignites into molten crimson.
    vec3 sky = mix(deepVoid, darkCrimson, smoothstep(0.22, 0.72, upperField));
    sky = mix(sky, moltenRed, smoothstep(0.50, 0.86, upperField) * (0.55 + 0.45 * redness));
    sky += riftTint * rift * riftPulse * (0.20 + 0.60 * redness + 0.55 * flash);
    sky += vec3(0.95, 0.30, 0.06) * epicenterGlow * redness * (0.45 + 0.55 * intensity + 0.45 * flash);

    // Composite fast dark lower storm clouds with sunlit-grey -> fire-lit ragged rims.
    vec3 lowerShadowBase = mix(ovLower, vec3(0.045, 0.014, 0.020), redness);
    vec3 lowerShadowHi = mix(ovMid * 0.75, vec3(0.14, 0.030, 0.022), redness);
    vec3 lowerShadow = mix(lowerShadowBase, lowerShadowHi, 0.35 + 0.35 * horizon);
    vec3 rimTint = mix(ovRim, vec3(0.72, 0.20, 0.04), redness);
    vec3 lowerColor = lowerShadow
                    + rimTint * (edgeFire * 0.65 + thinRim * (0.35 + 0.45 * epicenterGlow * redness))
                    * (0.55 + 0.45 * intensity + 0.40 * flash);
    // Fade fine lower cloud contrast softly into horizon haze to keep the horizon clean and alias-free.
    float cloudHorizonFade = smoothstep(0.01, 0.24, domeY);
    sky = mix(sky, lowerColor, lowerDensity * (0.48 + 0.46 * cloudHorizonFade));

    // Horizon band seamlessly tying the procedural sky into the world fog.
    vec3 redHorizon = vec3(0.62, 0.14, 0.022) * (0.85 + 0.35 * intensity + 0.50 * flash);
    vec3 horizonColor = mix(ovHorizon, redHorizon, redness);
    sky = mix(sky, horizonColor + vec3(0.45, 0.16, 0.04) * epicenterGlow * redness, horizon * 0.78);

    // Localized volumetric sheet-lightning illuminating real cloud fissures & rims around the strike.
    if (boltFlash > 0.001) {
        vec3 fDir = normalize(FlashDir);
        float align = max(dot(worldDir, fDir), 0.0);
        float coreGlow = pow(align, 14.0);
        float sheetGlow = pow(align, 2.4);
        float cloudTransmission = clamp((1.0 - lowerDensity * 0.68) + thinRim * 0.72 + rift * 0.85, 0.16, 1.65);
        vec3 sheetColor = mix(vec3(1.05, 1.12, 1.28), vec3(1.35, 0.58, 0.24), redness);
        vec3 coreColor = mix(vec3(1.75, 1.85, 2.05), vec3(2.10, 1.48, 1.04), redness);
        sky += boltFlash * (
            coreColor * coreGlow * (0.50 + 0.55 * cloudTransmission)
            + sheetColor * sheetGlow * cloudTransmission
            + mix(vec3(0.32, 0.35, 0.42), vec3(0.50, 0.20, 0.08), redness) * (0.22 + 0.48 * horizon)
        );
    }

    // Fill the lower hemisphere smoothly with the matching fog color.
    float belowHorizon = 1.0 - smoothstep(-0.30, 0.02, worldDir.y);
    vec3 redFogFill = vec3(0.58, 0.11, 0.01) * (0.78 + 0.28 * intensity + 0.52 * flash + 0.55 * boltFlash);
    vec3 fogFill = mix(ovHorizon, redFogFill, redness);
    sky = mix(sky, fogFill, belowHorizon * 0.92);

    // Organic storm-front arrival & departure: clouds condense in ragged banks and along
    // the horizon first, then swallow the whole sky, and shred apart again when fading.
    float skyAlpha = clamp(SkyAlpha, 0.0, 1.0);
    float frontMask = clamp(lowerDensity * 0.70 + upperField * 0.42 + horizon * 0.45, 0.0, 1.0);
    float raggedAlpha = smoothstep(0.0, 0.58, skyAlpha * 1.48 + frontMask * 0.46 - 0.38);
    float finalAlpha = skyAlpha <= 0.001 ? 0.0 : mix(raggedAlpha, skyAlpha, smoothstep(0.62, 0.94, skyAlpha));
    finalAlpha *= glassFactor;

    fragColor = vec4(sky * ColorModulator.rgb,
                     clamp(finalAlpha * ColorModulator.a, 0.0, 1.0));
}
