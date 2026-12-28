#include "/lib/settings.glsl"
varying vec4 vertexColor;
varying vec2 texcoord;
varying vec2 lmcoord;
varying vec3 viewPosition;
varying vec3 playerPosition;
varying vec3 worldNormal;
#ifdef TEXTURED
uniform sampler2D texture;
#endif
#ifdef LIT
uniform sampler2D lightmap;
uniform mat4 gbufferModelViewInverse;
uniform float projectyHeadlampPower;
uniform vec3 projectyHeadlampPos;
uniform vec3 projectyHeadlampDir;
uniform vec4 projectyHeadlampBeam;
uniform vec4 projectyHeadlampSpill;
uniform vec3 projectyHeadlampColor;
uniform float projectyAnomalyLightCount;
uniform mat4 projectyAnomalyLightPack0;
uniform mat4 projectyAnomalyLightPack1;
uniform mat4 projectyAnomalyLightPack2;
uniform mat4 projectyAnomalyLightPack3;
uniform mat4 projectyAnomalyLightPack4;
uniform mat4 projectyAnomalyLightPack5;
uniform mat4 projectyAnomalyLightPack6;
uniform mat4 projectyAnomalyLightPack7;
#endif
#ifdef ENTITY
uniform vec4 entityColor;
#endif
#ifdef WET_GROUND
// fog.glsl already declares rainStrength for fogged stages.
uniform float sunAngle;
uniform vec3 sunPosition;
#endif
#ifdef AURORA
uniform float sunAngle;
uniform float frameTimeCounter;
uniform ivec2 eyeBrightnessSmooth;
uniform float rainStrength;
#endif
#ifndef NO_FOG
#include "/lib/fog.glsl"
#endif

#ifdef AURORA
vec3 zoneAurora(vec3 base, vec3 direction) {
    // Depth inside the night half-cycle, peaking near midnight.
    float night = smoothstep(0.52, 0.68, sunAngle)
        * (1.0 - smoothstep(0.90, 0.99, sunAngle));
    float outdoors = smoothstep(0.20, 0.80, float(eyeBrightnessSmooth.y) / 240.0);
    float cloudy = 1.0 - 0.55 * rainStrength;
    float strength = ZONE_AURORA * night * outdoors * cloudy;
    if (strength <= 0.001) {
        return base;
    }
    float sway = sin(direction.x * 2.9 + direction.z * 4.3 + frameTimeCounter * 0.11);
    float band = exp(-pow((direction.y - 0.34 - 0.09 * sway) * 3.6, 2.0));
    float curtain = 0.55 + 0.45 * sin(direction.x * 7.5 + direction.z * 5.1 - frameTimeCounter * 0.23)
        * sin(direction.z * 3.7 + frameTimeCounter * 0.07);
    curtain = clamp(curtain, 0.0, 1.0);
    vec3 aurora = mix(vec3(0.35, 0.85, 0.72), vec3(0.42, 0.55, 0.98),
        0.5 + 0.5 * sin(direction.z * 6.2 + frameTimeCounter * 0.17));
    // Amber rim keeps the Zone palette inside the cold aurora.
    aurora += vec3(0.16, 0.06, 0.0) * band;
    return mix(base, base * 0.72 + aurora * band * curtain * 0.5, min(0.30, strength * 0.55));
}
#endif

/* DRAWBUFFERS:0 */
void main() {
    vec4 color = vertexColor;
#ifdef TEXTURED
    color *= texture2D(texture, texcoord);
#endif
#ifdef WET_GROUND
    float skyOutdoors = smoothstep(0.42, 0.97, lmcoord.y);
    float sheet = ZONE_WET * rainStrength * skyOutdoors
        * smoothstep(0.45, 0.95, worldNormal.y);
    color.rgb *= mix(1.0, 0.80, sheet);
#endif
#ifdef LIT
    // Engine lightmap preserves local lights, night vision and modded illumination.
    vec3 lit = texture2D(lightmap, clamp(lmcoord, vec2(0.5 / 16.0), vec2(15.5 / 16.0))).rgb;
    float hlPower = clamp(projectyHeadlampPower, 0.0, 1.0);
    if (hlPower > 0.001) {
        vec3 fromLight = playerPosition - projectyHeadlampPos;
        float distSqr = dot(fromLight, fromLight);
        float maxRange = max(projectyHeadlampBeam.x, 1.0);
        if (distSqr < maxRange * maxRange) {
            float dist = sqrt(max(distSqr, 1.0e-5));
            float nearMask = smoothstep(0.28, 0.56, dist);
            vec3 dirFromLight = fromLight / dist;
            float cosAngle = dot(dirFromLight, projectyHeadlampDir);
            float coreRaw = smoothstep(projectyHeadlampBeam.z, projectyHeadlampBeam.y, cosAngle);
            float coreCone = mix(coreRaw * coreRaw, coreRaw, 0.52);
            float wideIr = 1.0 - smoothstep(0.65, 0.85, projectyHeadlampBeam.z);
            float ratio = dist / maxRange;
            float win = clamp(1.0 - ratio * ratio, 0.0, 1.0);
            float coreDenom = mix(1.0 + 0.032 * dist + 0.0085 * distSqr, 1.85 + 0.045 * dist + 0.0055 * distSqr, wideIr);
            float coreLight = coreCone * (win * win) / coreDenom * projectyHeadlampBeam.w * 0.62;
            float spillCone = smoothstep(projectyHeadlampSpill.y, 0.94, cosAngle);
            float sRatio = dist / max(projectyHeadlampSpill.x, 1.0);
            float sWin = clamp(1.0 - sRatio * sRatio, 0.0, 1.0);
            float spillDenom = mix(1.0 + 0.070 * dist + 0.020 * distSqr, 1.65 + 0.055 * dist + 0.012 * distSqr, wideIr);
            float spillLight = spillCone * (sWin * sWin) / spillDenom * projectyHeadlampSpill.z * 0.45;
            float nearCone = smoothstep(0.18, 0.72, cosAngle);
            float nRatio = dist / 3.8;
            float nWin = clamp(1.0 - nRatio * nRatio, 0.0, 1.0);
            float nearLight = nearCone * (nWin * nWin) * 0.08 / (1.0 + 0.25 * distSqr);
            float beam = (coreLight + spillLight + nearLight) * nearMask;
            if (beam > 0.0005) {
                vec3 nScene = normalize((gbufferModelViewInverse * vec4(worldNormal, 0.0)).xyz);
                float wrap = clamp((dot(nScene, -dirFromLight) + 0.24) / 1.24, 0.0, 1.0);
                float shade = 0.14 + 0.86 * pow(wrap, 1.05);
                vec3 hlAdd = projectyHeadlampColor * (beam * shade * hlPower);
                lit = min(vec3(1.18), lit + hlAdd / (1.0 + lit * 1.4));
            }
        }
        // Starlight amplification under open nighttime sky when NVG IR mode is active.
        float nvgWide = 1.0 - smoothstep(0.65, 0.85, projectyHeadlampBeam.z);
        if (nvgWide > 0.001) {
            float skyOpen = smoothstep(0.08, 0.85, lmcoord.y);
            float darkLit = 1.0 - smoothstep(0.32, 0.72, max(lit.r, max(lit.g, lit.b)));
            float skyLift = skyOpen * darkLit * nvgWide * hlPower;
            if (skyLift > 0.001) {
                vec3 nSky = normalize((gbufferModelViewInverse * vec4(worldNormal, 0.0)).xyz);
                float hemi = 0.55 + 0.45 * clamp(nSky.y * 0.5 + 0.5, 0.0, 1.0);
                lit = min(vec3(1.05), lit + vec3(0.46) * (hemi * skyLift));
            }
        }
    }
    int anCount = int(clamp(projectyAnomalyLightCount + 0.5, 0.0, 16.0));
    if (anCount > 0) {
        vec3 nSceneAn = normalize((gbufferModelViewInverse * vec4(worldNormal, 0.0)).xyz);
        vec3 anAdd = vec3(0.0);
        for (int ai = 0; ai < 16; ai++) {
            if (ai >= anCount) break;
            vec4 posRad;
            vec4 colScat;
            if (ai == 0)       { posRad = projectyAnomalyLightPack0[0]; colScat = projectyAnomalyLightPack0[1]; }
            else if (ai == 1)  { posRad = projectyAnomalyLightPack0[2]; colScat = projectyAnomalyLightPack0[3]; }
            else if (ai == 2)  { posRad = projectyAnomalyLightPack1[0]; colScat = projectyAnomalyLightPack1[1]; }
            else if (ai == 3)  { posRad = projectyAnomalyLightPack1[2]; colScat = projectyAnomalyLightPack1[3]; }
            else if (ai == 4)  { posRad = projectyAnomalyLightPack2[0]; colScat = projectyAnomalyLightPack2[1]; }
            else if (ai == 5)  { posRad = projectyAnomalyLightPack2[2]; colScat = projectyAnomalyLightPack2[3]; }
            else if (ai == 6)  { posRad = projectyAnomalyLightPack3[0]; colScat = projectyAnomalyLightPack3[1]; }
            else if (ai == 7)  { posRad = projectyAnomalyLightPack3[2]; colScat = projectyAnomalyLightPack3[3]; }
            else if (ai == 8)  { posRad = projectyAnomalyLightPack4[0]; colScat = projectyAnomalyLightPack4[1]; }
            else if (ai == 9)  { posRad = projectyAnomalyLightPack4[2]; colScat = projectyAnomalyLightPack4[3]; }
            else if (ai == 10) { posRad = projectyAnomalyLightPack5[0]; colScat = projectyAnomalyLightPack5[1]; }
            else if (ai == 11) { posRad = projectyAnomalyLightPack5[2]; colScat = projectyAnomalyLightPack5[3]; }
            else if (ai == 12) { posRad = projectyAnomalyLightPack6[0]; colScat = projectyAnomalyLightPack6[1]; }
            else if (ai == 13) { posRad = projectyAnomalyLightPack6[2]; colScat = projectyAnomalyLightPack6[3]; }
            else if (ai == 14) { posRad = projectyAnomalyLightPack7[0]; colScat = projectyAnomalyLightPack7[1]; }
            else               { posRad = projectyAnomalyLightPack7[2]; colScat = projectyAnomalyLightPack7[3]; }
            vec3 toL = posRad.xyz - playerPosition;
            float d2 = dot(toL, toL);
            float rad = max(posRad.w, 0.5);
            if (d2 >= rad * rad) continue;
            float d = sqrt(max(d2, 0.0001));
            float r = d / rad;
            float w = clamp(1.0 - r * r, 0.0, 1.0);
            float att = (w * w * w) / (1.35 + 0.52 * d2) * 0.72;
            float wrap = clamp((dot(nSceneAn, toL / d) + 0.52) / 1.52, 0.0, 1.0);
            anAdd += colScat.rgb * (att * (0.14 + 0.86 * pow(wrap, 1.2)));
        }
        lit = min(vec3(1.25), lit + anAdd / (1.0 + lit * 1.2));
    }
    color.rgb *= lit;
#endif
#ifdef ENTITY
    color.rgb = mix(color.rgb, entityColor.rgb, entityColor.a);
#endif
#ifdef WET_GROUND
    if (sheet > 0.001) {
        vec3 viewDir = normalize(viewPosition);
        float dayness = smoothstep(0.50, 0.42, sunAngle);
        vec3 lightDir = dayness > 0.5 ? normalize(sunPosition) : -normalize(sunPosition);
        vec3 specular = vec3(mix(0.62, 1.04, dayness), mix(0.66, 0.99, dayness), mix(0.78, 0.92, dayness));
        float highlight = pow(max(dot(reflect(viewDir, worldNormal), lightDir), 0.0), 64.0) * sheet;
        color.rgb += specular * highlight * 0.30;
    }
#endif
#ifdef AURORA
    color.rgb = zoneAurora(color.rgb, normalize(playerPosition));
#endif
#ifndef NO_FOG
    color.rgb = zoneFog(color.rgb);
#endif
    // Retain original alpha for cutout foliage, rain, glass and additive effects.
    gl_FragData[0] = color;
}
