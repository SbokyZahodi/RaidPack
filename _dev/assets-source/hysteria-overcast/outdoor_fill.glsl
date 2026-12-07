#ifndef INCLUDE_PROJECTY_OUTDOOR_FILL
#define INCLUDE_PROJECTY_OUTDOOR_FILL

// Soft overcast bounce on surfaces. Applied before albedo, not as emission.
// Zero at night and without skylight; AO and the material remain effective.
vec3 projecty_outdoor_fill(vec3 ambient, float sky_level, float shadow, float ao, float sun_height) {
    float daylight = smoothstep(0.0, 0.20, sun_height);
    float outdoors = smoothstep(0.20, 0.90, sky_level);
    float shade_weight = 1.0 - 0.75 * clamp(shadow, 0.0, 1.0);
    return ambient * (0.30 * daylight * outdoors * shade_weight * clamp(ao, 0.0, 1.0));
}

#endif
