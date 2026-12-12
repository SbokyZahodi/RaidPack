#version 150

uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
uniform mat4 LightProjMat;
uniform mat4 InverseProjMat;
uniform vec2 OutSize;
uniform float Daylight;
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
    if (dist < 0.55 || pLight.z > -0.15) {
        return 1.0;
    }
    float blocked = 0.0;
    for (int step = 0; step < 4; step++) {
        float t = 0.24 + float(step) * 0.19;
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
        float bias = 0.16 + 0.014 * abs(pSample.z);
        float hit = smoothstep(bias, bias + 0.55, diff)
                  * (1.0 - smoothstep(2.2, 3.8, diff));
        blocked = max(blocked, hit);
        if (blocked >= 0.96) {
            break;
        }
    }
    return 1.0 - blocked * 0.65;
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

        if (isSurface) {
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
                    float zDiffX = min(abs(pR.z - pC.z), abs(pC.z - pL.z));
                    float zDiffY = min(abs(pU.z - pC.z), abs(pC.z - pD.z));
                    vec3 dx = (abs(pR.z - pC.z) < abs(pC.z - pL.z)) ? (pR - pC) : (pC - pL);
                    vec3 dy = (abs(pU.z - pC.z) < abs(pC.z - pD.z)) ? (pU - pC) : (pC - pD);
                    vec3 rawN = cross(dx, dy);
                    float nLen = length(rawN);
                    if (nLen > 1.0e-5) {
                        normal = rawN / nLen;
                        if (dot(normal, viewDir) < 0.0) {
                            normal = -normal;
                        }
                    }
                    // Suppress specular sparkles on thin grass blades and sharp depth silhouettes.
                    smoothSurface = 1.0 - smoothstep(0.08, 0.24, max(zDiffX, zDiffY));
                    normalComputed = true;
                }
                float dist = sqrt(max(distSqr, 1.0e-4));
                vec3 L = toLight / dist;
                float ratio = dist / radius;
                float win = clamp(1.0 - ratio * ratio, 0.0, 1.0);
                float atten = (win * win * win) / (1.0 + 0.42 * distSqr);

                // Soft area-light wrap + gentle indirect spill so 90-degree Minecraft block
                // ledges transition smoothly instead of snapping to pitch black on top faces.
                float rawNdotL = dot(normal, L);
                float direct = pow(clamp((rawNdotL + 0.55) / 1.55, 0.0, 1.0), 1.35);
                float bounce = 0.14 * smoothstep(-0.65, 0.25, rawNdotL);
                float shade = min(1.0, direct + bounce);
                float peak = max(lightRGB.r, max(lightRGB.g, lightRGB.b));
                float contrib = atten * shade * peak;
                if (contrib > 0.002) {
                    vec3 H = normalize(L + viewDir);
                    float spec = pow(max(dot(normal, H), 0.0), 14.0) * 0.06 * smoothSurface
                               * smoothstep(0.08, 0.30, rawNdotL);
                    float occFade = smoothstep(0.008, 0.045, contrib);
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
                float airRad = min(radius * 0.24, 2.3);
                float airRadSqr = airRad * airRad;
                if (perpSqr < airRadSqr) {
                    float air = exp(-perpSqr / max(airRadSqr * 0.22, 0.04))
                              * smoothstep(airRadSqr, 0.0, perpSqr);
                    float depthVis = smoothstep(-0.35, 0.65, surfaceDist - proj);
                    totalAir += lightRGB * (scatter * air * depthVis);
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
    float refWhite = mix(0.08, 0.55, day);
    float albedoLuma = mix(0.18, 0.85, pow(smoothstep(0.002, refWhite, sceneLuma), 0.78));
    vec3 chromaTint = mix(vec3(1.0), clamp(sceneSRGB / max(sceneLuma, 0.022), 0.48, 1.42), 0.45);
    vec3 surfaceAlbedo = albedoLuma * chromaTint;

    float dayDamp = mix(1.0, 0.18, smoothstep(0.05, 0.85, day));
    vec3 addedLin = ((totalDiffuse + totalSpec) * surfaceAlbedo + totalAir) * dayDamp;
    vec3 softAdded = addedLin / (1.0 + addedLin * 0.70);
    vec3 finalLin = sceneLin + softAdded;
    vec3 finalSRGB = pow(max(finalLin, vec3(0.0)), vec3(1.0 / 2.2));
    fragColor = vec4(clamp(finalSRGB, 0.0, 1.0), 1.0);
}
