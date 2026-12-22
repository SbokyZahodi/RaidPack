#version 150

uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
uniform mat4 LightProjMat;
uniform mat4 InverseProjMat;
uniform vec2 OutSize;
uniform float Daylight;
uniform float AirOnly;
uniform float LightCount;
uniform mat4 LightPack0;
uniform mat4 LightPack1;
uniform mat4 LightPack2;
uniform mat4 LightPack3;
uniform mat4 LightPack4;
uniform mat4 LightPack5;
uniform mat4 LightPack6;
uniform mat4 LightPack7;

out vec4 fragColor;

void fetchLight(int index, out vec4 posRadius, out vec4 colorScatter) {
    if (index == 0)       { posRadius = LightPack0[0]; colorScatter = LightPack0[1]; }
    else if (index == 1)  { posRadius = LightPack0[2]; colorScatter = LightPack0[3]; }
    else if (index == 2)  { posRadius = LightPack1[0]; colorScatter = LightPack1[1]; }
    else if (index == 3)  { posRadius = LightPack1[2]; colorScatter = LightPack1[3]; }
    else if (index == 4)  { posRadius = LightPack2[0]; colorScatter = LightPack2[1]; }
    else if (index == 5)  { posRadius = LightPack2[2]; colorScatter = LightPack2[3]; }
    else if (index == 6)  { posRadius = LightPack3[0]; colorScatter = LightPack3[1]; }
    else if (index == 7)  { posRadius = LightPack3[2]; colorScatter = LightPack3[3]; }
    else if (index == 8)  { posRadius = LightPack4[0]; colorScatter = LightPack4[1]; }
    else if (index == 9)  { posRadius = LightPack4[2]; colorScatter = LightPack4[3]; }
    else if (index == 10) { posRadius = LightPack5[0]; colorScatter = LightPack5[1]; }
    else if (index == 11) { posRadius = LightPack5[2]; colorScatter = LightPack5[3]; }
    else if (index == 12) { posRadius = LightPack6[0]; colorScatter = LightPack6[1]; }
    else if (index == 13) { posRadius = LightPack6[2]; colorScatter = LightPack6[3]; }
    else if (index == 14) { posRadius = LightPack7[0]; colorScatter = LightPack7[1]; }
    else                  { posRadius = LightPack7[2]; colorScatter = LightPack7[3]; }
}

vec3 viewPosFromDepth(vec2 uv, float depth) {
    vec4 clip = vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    vec4 view = InverseProjMat * clip;
    float w = abs(view.w) < 1.0e-5 ? (view.w < 0.0 ? -1.0e-5 : 1.0e-5) : view.w;
    return view.xyz / w;
}

float screenSpaceOcclusion(vec3 pSurface, vec3 pLight, float dist, ivec2 maxPix) {
    if (dist < 0.65 || pLight.z > -0.15) {
        return 1.0;
    }
    float blockedSum = 0.0;
    float blockedPeak = 0.0;
    for (int step = 0; step < 4; step++) {
        float t = 0.22 + float(step) * 0.20;
        vec3 pSample = mix(pSurface, pLight, t);
        if (pSample.z > -0.12) {
            continue;
        }
        vec4 clip = LightProjMat * vec4(pSample, 1.0);
        if (clip.w <= 1.0e-4) {
            continue;
        }
        float invW = 1.0 / clip.w;
        vec2 sUv = clip.xy * invW * 0.5 + 0.5;
        if (sUv.x <= 0.005 || sUv.x >= 0.995 || sUv.y <= 0.005 || sUv.y >= 0.995) {
            continue;
        }
        ivec2 sPix = clamp(ivec2(sUv * OutSize), ivec2(0), maxPix);
        float sceneD = texelFetch(SceneDepth, sPix, 0).r;
        float sampleD = clip.z * invW * 0.5 + 0.5;
        // If scene depth is behind or at the sample point, the ray cannot be occluded here.
        if (sceneD >= 0.99998 || sceneD >= sampleD) {
            continue;
        }
        vec3 sceneP = viewPosFromDepth((vec2(sPix) + 0.5) / OutSize, sceneD);
        float diff = sceneP.z - pSample.z;
        float bias = 0.20 + 0.016 * abs(pSample.z);
        float hit = smoothstep(bias, bias + 0.85, diff)
                  * (1.0 - smoothstep(2.4, 4.2, diff));
        blockedSum += hit;
        blockedPeak = max(blockedPeak, hit);
    }
    // Blend average and peak so a single grass blade never cuts a hard shadow,
    // while solid walls and ridges still cast a soft penumbra.
    float blocked = mix(blockedSum * 0.25, blockedPeak, 0.35);
    return 1.0 - blocked * 0.45;
}

float ditherNoise(vec2 fragCoord) {
    return fract(52.9829189 * fract(dot(fragCoord, vec2(0.06711056, 0.00583715))));
}

void main() {
    vec2 size = max(OutSize, vec2(1.0));
    ivec2 maxPix = max(ivec2(size) - 1, ivec2(0));
    ivec2 pixel = clamp(ivec2(gl_FragCoord.xy), ivec2(0), maxPix);
    vec2 uv = (vec2(pixel) + 0.5) / size;

    vec3 sceneSRGB = texelFetch(SceneColor, pixel, 0).rgb;
    int count = clamp(int(LightCount + 0.5), 0, 16);
    if (count <= 0) {
        fragColor = vec4(sceneSRGB, 1.0);
        return;
    }

    float dC = texelFetch(SceneDepth, pixel, 0).r;
    bool isSurface = dC < 0.99998;
    vec3 pC = isSurface ? viewPosFromDepth(uv, dC) : viewPosFromDepth(uv, 0.99);
    float surfaceDist = isSurface ? length(pC) : 1.0e4;
    vec3 rayDir = normalize(pC);

    vec3 normal = -rayDir;
    float smoothSurface = 0.0;
    float thinBlade = 0.0;
    bool normalComputed = false;

    vec3 totalDiffuse = vec3(0.0);
    vec3 totalSpec = vec3(0.0);
    vec3 totalAir = vec3(0.0);
    vec3 viewDir = -rayDir;

    for (int i = 0; i < 16; i++) {
        if (i >= count) {
            break;
        }
        vec4 posRad;
        vec4 colScat;
        fetchLight(i, posRad, colScat);
        vec3 lightPos = posRad.xyz;
        float radius = posRad.w;
        vec3 lightRGB = colScat.rgb;
        float scatter = colScat.a;

        if (isSurface && AirOnly < 0.5) {
            vec3 toLight = lightPos - pC;
            float distSqr = dot(toLight, toLight);
            float radSqr = radius * radius;
            if (distSqr < radSqr) {
                if (!normalComputed) {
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
                    vec3 rawN = cross(dx, dy);
                    float nLen = length(rawN);
                    if (nLen > 1.0e-5) {
                        normal = rawN / nLen;
                        if (dot(normal, viewDir) < 0.0) {
                            normal = -normal;
                        }
                    }
                    // Detect grass blades, foliage and sharp block silhouettes via depth curvature
                    // scaled with distance so smooth slopes keep volume while grass stays velvety.
                    float depthEdge = max(min(abs(dR), abs(dL)), min(abs(dU), abs(dD)));
                    float depthBreak = max(abs(dR - dL), abs(dU - dD));
                    float distScale = 1.0 + surfaceDist * 0.045;
                    smoothSurface = 1.0 - smoothstep(0.05 * distScale, 0.22 * distScale,
                            max(depthEdge, depthBreak * 0.65));

                    // Detect foreground grass blades and fine foliage: a narrow blade sits closer
                    // to the camera than the ground behind it on BOTH sides (horizontally for upright
                    // blades, vertically for bent blades), whereas solid planes drop away on at most one side.
                    int s1 = max(3, int(size.y * 0.005));
                    int s2 = max(6, int(size.y * 0.013));
                    ivec2 pixL1 = clamp(pixel + ivec2(-s1, 0), ivec2(0), maxPix);
                    ivec2 pixR1 = clamp(pixel + ivec2(s1, 0), ivec2(0), maxPix);
                    ivec2 pixL2 = clamp(pixel + ivec2(-s2, 0), ivec2(0), maxPix);
                    ivec2 pixR2 = clamp(pixel + ivec2(s2, 0), ivec2(0), maxPix);
                    ivec2 pixD1 = clamp(pixel + ivec2(0, -s1), ivec2(0), maxPix);
                    ivec2 pixU1 = clamp(pixel + ivec2(0, s1), ivec2(0), maxPix);
                    float zL1 = viewPosFromDepth((vec2(pixL1) + 0.5) / size, texelFetch(SceneDepth, pixL1, 0).r).z;
                    float zR1 = viewPosFromDepth((vec2(pixR1) + 0.5) / size, texelFetch(SceneDepth, pixR1, 0).r).z;
                    float zL2 = viewPosFromDepth((vec2(pixL2) + 0.5) / size, texelFetch(SceneDepth, pixL2, 0).r).z;
                    float zR2 = viewPosFromDepth((vec2(pixR2) + 0.5) / size, texelFetch(SceneDepth, pixR2, 0).r).z;
                    float zD1 = viewPosFromDepth((vec2(pixD1) + 0.5) / size, texelFetch(SceneDepth, pixD1, 0).r).z;
                    float zU1 = viewPosFromDepth((vec2(pixU1) + 0.5) / size, texelFetch(SceneDepth, pixU1, 0).r).z;
                    float dropL = max(pC.z - pL.z, max(pC.z - zL1, pC.z - zL2));
                    float dropR = max(pC.z - pR.z, max(pC.z - zR1, pC.z - zR2));
                    float dropD = max(pC.z - pD.z, pC.z - zD1);
                    float dropU = max(pC.z - pU.z, pC.z - zU1);
                    float bladeDrop = max(min(dropL, dropR), min(dropD, dropU));
                    float bladeThresh = 0.055 + surfaceDist * 0.018;
                    thinBlade = smoothstep(bladeThresh, bladeThresh * 2.6, bladeDrop);
                    normalComputed = true;
                }
                float dist = sqrt(max(distSqr, 1.0e-4));
                vec3 L = toLight / dist;
                float ratio = dist / radius;
                float win = clamp(1.0 - ratio * ratio, 0.0, 1.0);
                float softWin = win * win * win;
                // Localized soft falloff: smooth core without scorching the ground,
                // fading naturally before washing out distant tree canopies and walls.
                float atten = softWin / (1.48 + 0.56 * distSqr);

                // Solid terrain & walls keep natural 3D volume with soft wrap, while thin
                // foreground grass blades use two-sided translucent lighting so blades
                // between the camera and anomaly never turn into pitch-black needles.
                float rawNdotL = dot(normal, L);
                float wrap = clamp((rawNdotL + 0.58) / 1.58, 0.0, 1.0);
                float direct = pow(wrap, 1.30);
                float bounce = 0.12 * smoothstep(-0.70, 0.28, rawNdotL);
                float surfaceShade = min(1.0, direct * 0.92 + bounce);
                float bladeShade = 0.36 + 0.44 * mix(abs(rawNdotL), 0.70, 0.40);
                float shade = mix(surfaceShade, bladeShade, thinBlade);
                float peak = max(lightRGB.r, max(lightRGB.g, lightRGB.b));
                float contrib = atten * shade * peak;
                if (contrib > 0.00008) {
                    vec3 H = normalize(L + viewDir);
                    float smoothSqr = smoothSurface * smoothSurface * (1.0 - thinBlade);
                    float spec = pow(max(dot(normal, H), 0.0), 12.0) * 0.032 * smoothSqr
                               * smoothstep(0.10, 0.36, rawNdotL);
                    float occWeight = mix(1.0, 0.25, thinBlade) * mix(0.45, 1.0, smoothSurface);
                    float occFade = smoothstep(0.012, 0.060, contrib) * occWeight;
                    float rawOcc = occFade > 0.0 ? screenSpaceOcclusion(pC, lightPos, dist, maxPix) : 1.0;
                    float occ = mix(1.0, rawOcc, occFade);
                    totalDiffuse += lightRGB * (atten * shade * occ);
                    totalSpec += lightRGB * (atten * spec * occ);
                }
            }
        }

        if (scatter > 0.0005) {
            float proj = dot(lightPos, rayDir);
            if (proj > 0.0) {
                float tClamped = min(proj, surfaceDist);
                vec3 closest = rayDir * tClamped;
                float perpSqr = dot(lightPos - closest, lightPos - closest);
                float airRad = min(radius * 0.34, 2.8);
                float airRadSqr = airRad * airRad;
                if (perpSqr < airRadSqr) {
                    float wideHaze = exp(-perpSqr / max(airRadSqr * 0.24, 0.06)) * 0.62;
                    float innerGlow = exp(-perpSqr / max(airRadSqr * 0.055, 0.02)) * 0.48;
                    float air = (wideHaze + innerGlow) * smoothstep(airRadSqr, 0.0, perpSqr);
                    float depthVis = smoothstep(-0.55, 1.15, surfaceDist - proj);
                    float nearFade = smoothstep(0.55, 2.2, proj);
                    totalAir += lightRGB * (scatter * air * depthVis * nearFade);
                }
            }
        }
    }

    vec3 lightSum = totalDiffuse + totalSpec + totalAir;
    if (max(lightSum.r, max(lightSum.g, lightSum.b)) <= 1.0e-5) {
        fragColor = vec4(sceneSRGB, 1.0);
        return;
    }

    vec3 sceneLin = pow(max(sceneSRGB, vec3(0.0)), vec3(2.2));
    float sceneLuma = dot(sceneSRGB, vec3(0.299, 0.587, 0.114));
    float day = clamp(Daylight, 0.0, 1.0);
    // Preserve real block & terrain textures without washing dark surfaces into flat gray.
    float refWhite = mix(0.082, 0.52, day);
    float texCurve = pow(smoothstep(0.002, refWhite, sceneLuma), 0.84);
    float albedoMin = mix(0.016, 0.08, day);
    float albedoMax = mix(0.82, 0.88, day);
    float albedoLuma = mix(albedoMin, albedoMax, texCurve);
    // Keep thin grass blades softly lit even when their unlit night color is near black.
    albedoLuma = mix(albedoLuma, max(albedoLuma, 0.20), thinBlade);
    float chromaWeight = 0.88 * smoothstep(0.004, 0.024, sceneLuma);
    vec3 chromaTint = mix(vec3(1.0), clamp(sceneSRGB / max(sceneLuma, 0.009), 0.28, 2.05), chromaWeight);
    vec3 surfaceAlbedo = albedoLuma * chromaTint;

    // Scene-brightness headroom keeps anomalies vivid in underground tunnels even at noon
    // while preventing bright sunlit outdoor ground from blowing out.
    float headRoom = 1.0 / (1.0 + sceneLuma * 3.8);
    vec3 addedLin = (totalDiffuse + totalSpec) * surfaceAlbedo * headRoom + totalAir * mix(1.0, 0.28, smoothstep(0.15, 0.70, sceneLuma));
    // Luminance-preserving soft rolloff keeps overlapping anomaly fields rich and colorful
    // instead of desaturating bright spots into harsh chalky white.
    float addedLuma = dot(addedLin, vec3(0.2126, 0.7152, 0.0722));
    vec3 softAdded = addedLin / (1.0 + addedLuma * 0.90);
    vec3 finalLin = sceneLin + softAdded;
    vec3 finalSRGB = pow(max(finalLin, vec3(0.0)), vec3(1.0 / 2.2));
    float ditherMask = smoothstep(0.0, 0.015, max(softAdded.r, max(softAdded.g, softAdded.b)));
    float dither = (ditherNoise(gl_FragCoord.xy) - 0.5) * (1.2 / 255.0) * ditherMask;
    fragColor = vec4(clamp(finalSRGB + dither, 0.0, 1.0), 1.0);
}
