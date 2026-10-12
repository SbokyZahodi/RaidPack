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
    color.rgb *= texture2D(lightmap, clamp(lmcoord, vec2(0.5 / 16.0), vec2(15.5 / 16.0))).rgb;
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
