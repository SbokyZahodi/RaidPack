#ifdef WAVING_LEAVES
// Project Y foliage: continuous canopy gusts and restrained needle flutter.
// Shared by terrain and shadow passes; no CPU mesh rebuilds for animation.
vec3 project_y_leaf_wind(vec3 world_pos, float skylight) {
	float t = frameTimeCounter;
	vec2 wind_dir = vec2(0.8660254, 0.5);
	float phase = dot(world_pos.xz, vec2(0.11, 0.07));
	float gust = 0.5 + 0.5 * sin(t * 0.43 - phase);
	float sway = sin(t * 0.91 + phase + world_pos.y * 0.065);
	float exposure = 0.36 + 0.64 * skylight * skylight;
	float weather = 1.0 + 0.70 * clamp(rainStrength, 0.0, 1.0);
	float bend = (0.035 + 0.040 * gust) * sway;
	vec3 flutter = sin(world_pos * vec3(2.3, 1.7, 2.1) + t * 2.4);
	return exposure * weather * (vec3(wind_dir.x * bend, 0.014 * sway, wind_dir.y * bend)
		+ 0.007 * flutter);
}
#endif
