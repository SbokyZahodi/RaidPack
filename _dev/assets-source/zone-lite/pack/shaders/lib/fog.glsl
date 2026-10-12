uniform vec3 fogColor;
uniform float fogStart;
uniform float fogEnd;
uniform int fogShape;
uniform int isEyeInWater;
uniform float rainStrength;
uniform ivec2 eyeBrightnessSmooth;
uniform float blindness;
uniform float darknessFactor;

vec3 zoneFog(vec3 color) {
    float distanceToEye = length(viewPosition);
    float vanillaDistance = fogShape == 0 ? distanceToEye
        : max(length(playerPosition.xz), abs(playerPosition.y));
    float edge = smoothstep(fogStart, max(fogStart + 0.001, fogEnd), vanillaDistance);
    // Keep engine fog authoritative for water/lava, powder snow and status effects.
    vec3 result = mix(color, fogColor, edge);
    if (isEyeInWater != 0 || blindness > 0.01 || darknessFactor > 0.01) return result;
    float outdoors = smoothstep(0.05, 0.65, float(eyeBrightnessSmooth.y) / 240.0);
    float heightWeight = 1.0 - 0.5 * smoothstep(0.0, 48.0, playerPosition.y);
    float density = mix(0.0018, 0.0048, rainStrength) * ZONE_FOG * outdoors * heightWeight;
    float haze = 1.0 - exp2(-max(distanceToEye - 14.0, 0.0) * density);
    // Tint the engine fog rather than adding a luminous veil to dark rooms/night.
    vec3 hazeColor = fogColor * vec3(0.93, 0.98, 1.02);
    return mix(result, hazeColor, min(haze, 0.68) * (1.0 - edge));
}
