#version 150

uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
uniform mat4 LightProjMat;
uniform mat4 InverseProjMat;
uniform vec2 OutSize;
uniform vec3 LightPos;
uniform vec3 LightDir;
// x = range, y = innerCos, z = outerCos, w = coreIntensity
uniform vec4 BeamParams;
// x = spillRange, y = spillOuterCos, z = spillIntensity, w = dustScatter
uniform vec4 SpillParams;
uniform vec3 LightColor;
// x = power (0..1), y = ambientHint (0..1), z = underwater (0/1), w = firstPerson (0/1)
uniform vec4 EnvParams;

out vec4 fragColor;

vec3 viewPosFromDepth(vec2 uv, float depth) {
    vec4 clip = vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    vec4 view = InverseProjMat * clip;
    float w = abs(view.w) < 1.0e-5 ? (view.w < 0.0 ? -1.0e-5 : 1.0e-5) : view.w;
    return view.xyz / w;
}

float ditherNoise(vec2 fragCoord) {
    return fract(52.9829189 * fract(dot(fragCoord, vec2(0.06711056, 0.00583715))));
}

float screenSpaceContactOcclusion(vec3 pSurface, vec3 pLight, float dist, ivec2 maxPix, bool firstPerson) {
    if (dist < 0.75) {
        return 1.0;
    }
    // In first person the emitter sits slightly above the eyes; short marches toward the
    // forehead position give crisp, gentle ledge/pipe/doorframe shadows without harsh artifacts.
    // In third person the emitter sits on the player's forehead in view space and can cast longer shadows.
    int steps = firstPerson ? 3 : 4;
    float blockedSum = 0.0;
    float blockedPeak = 0.0;
    for (int i = 0; i < 4; i++) {
        if (i >= steps) {
            break;
        }
        float t = firstPerson ? (0.04 + float(i) * 0.06) : (0.18 + float(i) * 0.20);
        vec3 pSample = mix(pSurface, pLight, t);
        if (pSample.z > -0.10) {
            continue;
        }
        vec4 clip = LightProjMat * vec4(pSample, 1.0);
        if (clip.w <= 1.0e-4) {
            continue;
        }
        float invW = 1.0 / clip.w;
        vec2 sUv = clip.xy * invW * 0.5 + 0.5;
        if (sUv.x <= 0.004 || sUv.x >= 0.996 || sUv.y <= 0.004 || sUv.y >= 0.996) {
            continue;
        }
        ivec2 sPix = clamp(ivec2(sUv * OutSize), ivec2(0), maxPix);
        float sceneD = texelFetch(SceneDepth, sPix, 0).r;
        float sampleD = clip.z * invW * 0.5 + 0.5;
        if (sceneD >= 0.99998 || sceneD >= sampleD) {
            continue;
        }
        vec3 sceneP = viewPosFromDepth((vec2(sPix) + 0.5) / OutSize, sceneD);
        float diff = sceneP.z - pSample.z;
        float bias = 0.14 + 0.012 * abs(pSample.z);
        float hit = smoothstep(bias, bias + 0.55, diff)
                  * (1.0 - smoothstep(1.8, 3.4, diff));
        blockedSum += hit;
        blockedPeak = max(blockedPeak, hit);
    }
    float blocked = mix(blockedSum / float(steps), blockedPeak, 0.35);
    return 1.0 - blocked * (firstPerson ? 0.32 : 0.48);
}

void main() {
    vec2 size = max(OutSize, vec2(1.0));
    ivec2 maxPix = max(ivec2(size) - 1, ivec2(0));
    ivec2 pixel = clamp(ivec2(gl_FragCoord.xy), ivec2(0), maxPix);
    vec2 uv = (vec2(pixel) + 0.5) / size;

    vec3 sceneSRGB = texelFetch(SceneColor, pixel, 0).rgb;
    float power = clamp(EnvParams.x, 0.0, 1.0);
    if (power <= 0.001) {
        fragColor = vec4(sceneSRGB, 1.0);
        return;
    }

    float dC = texelFetch(SceneDepth, pixel, 0).r;
    bool isSurface = dC < 0.99998;
    vec3 pC = isSurface ? viewPosFromDepth(uv, dC) : viewPosFromDepth(uv, 0.99);
    float surfaceDist = isSurface ? length(pC) : 1.0e4;
    vec3 rayDir = normalize(pC);
    vec3 viewDir = -rayDir;

    float maxRange = max(BeamParams.x, 1.0);
    float ambientHint = clamp(EnvParams.y, 0.0, 1.0);
    bool firstPerson = EnvParams.w > 0.5;

    vec3 surfaceDiffuse = vec3(0.0);
    vec3 surfaceSpec = vec3(0.0);
    float thinBlade = 0.0;

    if (isSurface) {
        vec3 fromLight = pC - LightPos;
        float distSqr = dot(fromLight, fromLight);
        if (distSqr < maxRange * maxRange) {
            float dist = sqrt(max(distSqr, 1.0e-5));
            vec3 dirFromLight = fromLight / dist;
            float cosAngle = dot(dirFromLight, LightDir);

            // Focused TIR hotspot core: crisp center with smooth optical transition.
            float coreRaw = smoothstep(BeamParams.z, BeamParams.y, cosAngle);
            float coreCone = mix(coreRaw * coreRaw, coreRaw, 0.52);
            float ratio = dist / maxRange;
            float win = clamp(1.0 - ratio * ratio, 0.0, 1.0);
            float coreAtten = (win * win) / (1.0 + 0.032 * dist + 0.0085 * distSqr);
            float coreLight = coreCone * coreAtten * BeamParams.w;

            // Wide peripheral flood spill so walls, stairs and doorways read comfortably.
            float spillCone = smoothstep(SpillParams.y, 0.94, cosAngle);
            float sRatio = dist / max(SpillParams.x, 1.0);
            float sWin = clamp(1.0 - sRatio * sRatio, 0.0, 1.0);
            float spillAtten = (sWin * sWin) / (1.0 + 0.075 * dist + 0.022 * distSqr);
            float spillLight = spillCone * spillAtten * SpillParams.z;

            // Soft ultra-near housing bounce so steps and ledges right in front remain readable.
            float nearCone = smoothstep(0.18, 0.72, cosAngle);
            float nRatio = dist / 3.8;
            float nWin = clamp(1.0 - nRatio * nRatio, 0.0, 1.0);
            float nearLight = nearCone * (nWin * nWin) * 0.14 / (1.0 + 0.28 * distSqr);

            float beamSum = coreLight + spillLight + nearLight;
            if (beamSum > 0.00018) {
                // Reconstruct surface normal & silhouette smoothness from depth neighbors.
                ivec2 pixL = clamp(pixel + ivec2(-1, 0), ivec2(0), maxPix);
                ivec2 pixR = clamp(pixel + ivec2(1, 0), ivec2(0), maxPix);
                ivec2 pixD = clamp(pixel + ivec2(0, -1), ivec2(0), maxPix);
                ivec2 pixU = clamp(pixel + ivec2(0, 1), ivec2(0), maxPix);
                vec3 pL = viewPosFromDepth((vec2(pixL) + 0.5) / size, texelFetch(SceneDepth, pixL, 0).r);
                vec3 pR = viewPosFromDepth((vec2(pixR) + 0.5) / size, texelFetch(SceneDepth, pixR, 0).r);
                vec3 pD = viewPosFromDepth((vec2(pixD) + 0.5) / size, texelFetch(SceneDepth, pixD, 0).r);
                vec3 pU = viewPosFromDepth((vec2(pixU) + 0.5) / size, texelFetch(SceneDepth, pixU, 0).r);
                float dR = pR.z - pC.z;
                float dL = pC.z - pL.z;
                float dU = pU.z - pC.z;
                float dD = pC.z - pD.z;
                vec3 dx = (abs(dR) < abs(dL)) ? (pR - pC) : (pC - pL);
                vec3 dy = (abs(dU) < abs(dD)) ? (pU - pC) : (pC - pD);
                vec3 normal = -rayDir;
                vec3 rawN = cross(dx, dy);
                float nLen = length(rawN);
                if (nLen > 1.0e-5) {
                    normal = rawN / nLen;
                    if (dot(normal, viewDir) < 0.0) {
                        normal = -normal;
                    }
                }

                float depthEdge = max(min(abs(dR), abs(dL)), min(abs(dU), abs(dD)));
                float depthBreak = max(abs(dR - dL), abs(dU - dD));
                float distScale = 1.0 + surfaceDist * 0.045;
                float smoothSurface = 1.0 - smoothstep(0.05 * distScale, 0.22 * distScale,
                        max(depthEdge, depthBreak * 0.65));

                // Detect thin foliage/grass blades so they softly transmit light instead of turning black.
                int s1 = max(3, int(size.y * 0.005));
                ivec2 pixL1 = clamp(pixel + ivec2(-s1, 0), ivec2(0), maxPix);
                ivec2 pixR1 = clamp(pixel + ivec2(s1, 0), ivec2(0), maxPix);
                ivec2 pixD1 = clamp(pixel + ivec2(0, -s1), ivec2(0), maxPix);
                ivec2 pixU1 = clamp(pixel + ivec2(0, s1), ivec2(0), maxPix);
                float zL1 = viewPosFromDepth((vec2(pixL1) + 0.5) / size, texelFetch(SceneDepth, pixL1, 0).r).z;
                float zR1 = viewPosFromDepth((vec2(pixR1) + 0.5) / size, texelFetch(SceneDepth, pixR1, 0).r).z;
                float zD1 = viewPosFromDepth((vec2(pixD1) + 0.5) / size, texelFetch(SceneDepth, pixD1, 0).r).z;
                float zU1 = viewPosFromDepth((vec2(pixU1) + 0.5) / size, texelFetch(SceneDepth, pixU1, 0).r).z;
                float dropL = max(pC.z - pL.z, pC.z - zL1);
                float dropR = max(pC.z - pR.z, pC.z - zR1);
                float dropD = max(pC.z - pD.z, pC.z - zD1);
                float dropU = max(pC.z - pU.z, pC.z - zU1);
                float bladeDrop = max(min(dropL, dropR), min(dropD, dropU));
                float bladeThresh = 0.055 + surfaceDist * 0.018;
                thinBlade = smoothstep(bladeThresh, bladeThresh * 2.5, bladeDrop);

                vec3 L = -dirFromLight;
                float rawNdotL = dot(normal, L);
                float wrap = clamp((rawNdotL + 0.34) / 1.34, 0.0, 1.0);
                float surfaceShade = 0.16 + 0.84 * pow(wrap, 1.08);
                float bladeShade = 0.42 + 0.46 * mix(abs(rawNdotL), 0.72, 0.35);
                float shade = mix(surfaceShade, bladeShade, thinBlade);

                vec3 H = normalize(L + viewDir);
                float smoothSqr = smoothSurface * smoothSurface * (1.0 - thinBlade);
                float spec = pow(max(dot(normal, H), 0.0), 20.0) * 0.055 * smoothSqr
                           * smoothstep(0.08, 0.35, rawNdotL);

                float occWeight = mix(1.0, 0.25, thinBlade) * mix(0.45, 1.0, smoothSurface);
                float occFade = smoothstep(0.015, 0.08, beamSum) * occWeight;
                float occ = occFade > 0.0
                        ? mix(1.0, screenSpaceContactOcclusion(pC, LightPos, dist, maxPix, firstPerson), occFade)
                        : 1.0;

                // Slightly warmer edge tint mimics real multi-element TIR optics.
                float coreFrac = clamp(coreLight / max(beamSum, 1.0e-5), 0.0, 1.0);
                vec3 beamTint = mix(LightColor * vec3(0.95, 0.91, 0.85), LightColor, coreFrac);
                surfaceDiffuse = beamTint * (beamSum * shade * occ);
                surfaceSpec = LightColor * ((coreLight + spillLight * 0.35) * spec * occ);
            }
        }
    }

    // Subtle volumetric air cone in dark underground air (kept very light so vision stays crisp).
    vec3 airLight = vec3(0.0);
    float dustStrength = SpillParams.w * (1.0 - smoothstep(0.18, 0.75, ambientHint));
    if (dustStrength > 0.0005) {
        float tMax = min(surfaceDist, maxRange * 0.58);
        float tMin = firstPerson ? 1.15 : 0.35;
        if (tMax > tMin) {
            float accum = 0.0;
            float span = tMax - tMin;
            float jitter = ditherNoise(gl_FragCoord.xy) - 0.5;
            for (int s = 0; s < 5; s++) {
                float u = (float(s) + 0.5 + jitter * 0.45) / 5.0;
                float t = tMin + span * clamp(u, 0.0, 1.0);
                vec3 pAir = rayDir * t;
                vec3 v = pAir - LightPos;
                float d = length(v);
                if (d > 0.25 && d < maxRange * 0.65) {
                    float c = dot(v / d, LightDir);
                    float cone = smoothstep(BeamParams.z - 0.05, BeamParams.y, c);
                    float nearFade = smoothstep(tMin, tMin + 2.0, t);
                    float farFade = exp(-d * 0.13);
                    accum += cone * nearFade * farFade;
                }
            }
            float stepNorm = clamp(span / 10.0, 0.0, 1.0);
            airLight = LightColor * (dustStrength * (accum * 0.20) * stepNorm);
        }
    }

    vec3 totalSignal = surfaceDiffuse + surfaceSpec + airLight;
    if (max(totalSignal.r, max(totalSignal.g, totalSignal.b)) <= 1.0e-5) {
        fragColor = vec4(sceneSRGB, 1.0);
        return;
    }

    // Reconstruct surface albedo & chroma from sceneSRGB (Vanilla/Embeddium fallback).
    // Keep the near-black floor low so unlit pixels never wash into flat gray clay,
    // and preserve full original texture saturation.
    vec3 sceneLin = pow(max(sceneSRGB, vec3(0.0)), vec3(2.2));
    float sceneLuma = dot(sceneSRGB, vec3(0.299, 0.587, 0.114));
    float refWhite = mix(0.085, 0.48, smoothstep(0.05, 0.68, ambientHint));
    float texCurve = pow(smoothstep(0.002, refWhite, sceneLuma), 0.85);
    float albedoMin = mix(0.018, 0.08, ambientHint);
    float albedoMax = mix(0.86, 0.92, ambientHint);
    float albedoLuma = mix(albedoMin, albedoMax, texCurve);
    albedoLuma = mix(albedoLuma, max(albedoLuma, 0.22), thinBlade);

    float chromaWeight = 0.92 * smoothstep(0.004, 0.022, sceneLuma);
    vec3 rawChroma = sceneSRGB / max(sceneLuma, 0.008);
    vec3 chromaTint = mix(vec3(1.0), clamp(rawChroma, 0.25, 2.20), chromaWeight);
    vec3 surfaceAlbedo = albedoLuma * chromaTint;

    // Scene-brightness headroom: full brightness in dark basements/tunnels even at noon,
    // while sunlit outdoor walls never blow out.
    float headRoom = 1.0 / (1.0 + sceneLuma * 3.6);
    vec3 addedLin = ((surfaceDiffuse * surfaceAlbedo + surfaceSpec) * headRoom + airLight) * power;

    // Gentle luminance-preserving rolloff prevents harsh white clipping up close.
    float addedLuma = dot(addedLin, vec3(0.2126, 0.7152, 0.0722));
    vec3 softAdded = addedLin / (1.0 + addedLuma * 0.80);
    vec3 finalLin = sceneLin + softAdded;
    vec3 finalSRGB = pow(max(finalLin, vec3(0.0)), vec3(1.0 / 2.2));

    float ditherMask = smoothstep(0.0, 0.015, max(softAdded.r, max(softAdded.g, softAdded.b)));
    float dither = (ditherNoise(gl_FragCoord.xy) - 0.5) * (1.2 / 255.0) * ditherMask;
    fragColor = vec4(clamp(finalSRGB + dither, 0.0, 1.0), 1.0);
}
