// Project Y: low patches separated by clear air, anchored to world coordinates.
// Called only with AIR_FOG_CLOUDY_NOISE; NOISE_3D is Hysteria's bound Worley volume.
// One extra texture lookup per fog step; no extra pass or render target.
float projecty_ground_mist(vec3 world_pos) {
    vec3 drift = vec3(0.00045, 0.0, 0.000225) * frameTimeCounter;
    float broad = texture(NOISE_3D, world_pos * vec3(0.0015, 0.006, 0.0015) + drift).x;
    float detail = texture(NOISE_3D, world_pos * vec3(0.006, 0.025, 0.006) - 0.35 * drift).x;
    float wisps = smoothstep(0.35, 0.68, 0.80 * broad + 0.20 * detail);

    // Broad noise also shapes the top of each bank, between SEA_LEVEL+8 and +14.
    // At the default sea level this is Y=71..77; never derived from eye height.
    float bank_top = SEA_LEVEL + 8.0 + 6.0 * broad;
    float bank_falloff = exp2(-0.5 * max(world_pos.y - bank_top, 0.0));

    // Keep the first 8m clear; smoothly reach full strength at 24m. Squared
    // distance avoids an extra square root at every volumetric sample.
    vec3 camera_delta = world_pos - cameraPosition;
    float near_fade = smoothstep(64.0, 576.0, dot(camera_delta, camera_delta));

    // Fade the added ground mist when sheltered; ambient Rayleigh haze is unchanged.
    // Density stays bounded, including at night and during rain.
    return mix(0.08, 3.00, wisps) * bank_falloff * near_fade
         * smoothstep(0.05, 0.60, eye_skylight);
}
