#ifdef WAVING_LEAVES
// Project Y foliage: calm canopy sway in dry weather, escalating to strong
// directional gusts, branch heave and energetic flutter during rain and blowout.
// Shared by terrain and shadow passes; no CPU mesh rebuilds for animation.
uniform float projectyBlowout;
uniform float projectyWindTime;

vec3 project_y_leaf_wind(vec3 world_pos, float skylight) {
	float t = projectyWindTime > 0.0 ? projectyWindTime : frameTimeCounter;
	vec2 wind_dir = vec2(0.8660254, 0.5);
	vec2 cross_dir = vec2(-0.5, 0.8660254);
	float along = dot(world_pos.xz, wind_dir);
	float across = dot(world_pos.xz, cross_dir);

	float rain_s = clamp(rainStrength / 0.85, 0.0, 1.0);
	float blowout_s = clamp(projectyBlowout, 0.0, 1.0);
	float storm = max(rain_s * 0.75, blowout_s);
	float squall = max(rain_s * 0.88, blowout_s);

	// Outer/upper canopy catches full wind; inner crown near the trunk stays tighter.
	float sky2 = skylight * skylight;
	float exposure = mix(0.36, 0.24, storm) + mix(0.64, 0.76, storm) * sky2;

	// Calm baseline (gentle canopy sway in dry weather).
	float calm_phase = dot(world_pos.xz, vec2(0.11, 0.07));
	float calm_gust = 0.5 + 0.5 * sin(t * 0.43 - calm_phase);
	float calm_sway = sin(t * 0.91 + calm_phase + world_pos.y * 0.065);
	float calm_bend = (0.035 + 0.040 * calm_gust) * calm_sway;

	// Travelling gust fronts synchronized in direction and cadence with the grass wind.
	float front_a = 0.5 + 0.5 * sin(t * 1.15 - along * 0.22 + across * 0.06);
	float front_b = 0.5 + 0.5 * sin(t * 0.68 - along * 0.14 - across * 0.11 + 1.7);
	float gust_wave = 0.60 * front_a + 0.40 * front_b;
	float gust_surge = gust_wave * gust_wave;

	// Heavy branch whip and vertical heave riding inside each gust.
	float branch_sway = sin(t * 2.1 - along * 0.36 + across * 0.18 + world_pos.y * 0.14);
	float branch_cross = sin(t * 1.85 - along * 0.28 + across * 0.42 + world_pos.y * 0.19)
	                   + 0.45 * sin(t * 3.9 + world_pos.x * 0.9 - world_pos.z * 0.8);
	float branch_heave = sin(t * 2.6 - along * 0.41 + world_pos.y * 0.23);

	float storm_along = 0.055 * storm + 0.045 * blowout_s
	                  + (0.115 * squall + 0.055 * blowout_s) * gust_surge
	                  + (0.045 * storm + 0.055 * squall * gust_surge) * branch_sway;
	float storm_cross = (0.022 * storm + (0.038 * squall + 0.024 * blowout_s) * (0.35 + 0.65 * gust_surge))
	                  * branch_cross;
	float vertical = 0.014 * calm_sway * (1.0 - 0.35 * storm)
	               + (0.024 * storm + (0.034 * squall + 0.018 * blowout_s) * gust_surge) * branch_heave;

	// High-frequency twig/leaf flutter that spikes sharply during gusts.
	vec3 flutter_slow = sin(world_pos * vec3(2.3, 1.7, 2.1) + t * 2.4);
	vec3 flutter_fast = sin(world_pos * vec3(4.1, 3.3, 3.7) + t * 5.4);
	float flutter_amp = 0.007 + (0.016 * storm + (0.022 * squall + 0.014 * blowout_s) * gust_surge);
	vec3 flutter = mix(flutter_slow, 0.55 * flutter_slow + 0.45 * flutter_fast, storm) * flutter_amp;

	vec2 horiz = wind_dir * (calm_bend + storm_along) + cross_dir * storm_cross;
	return exposure * (vec3(horiz.x, vertical, horiz.y) + flutter);
}
#endif
