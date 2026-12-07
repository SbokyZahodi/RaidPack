#ifdef TAA
uniform sampler2D colortex1; // Packed material ID from the G-buffer

bool projecty_mutant_pixel(ivec2 texel) {
	uint packed_material = uint(round(texelFetch(colortex1, texel, 0).y * 65535.0));
	return (packed_material >> 8u) == uint(PROJECTY_MUTANT_MATERIAL_ID);
}

float projecty_history_age(vec2 previous_uv) {
	if (any(lessThan(previous_uv, vec2(0.0))) || any(greaterThanEqual(previous_uv, vec2(1.0)))) {
		return 0.0;
	}
	ivec2 previous_texel = ivec2(previous_uv * view_res);
	// The top-level exposure pass reserves this texel's alpha.
	if (previous_texel == ivec2(0)) return 0.0;
	return texelFetch(colortex5, previous_texel, 0).a;
}

float projecty_mutant_blend(float alpha, vec3 current_tone, vec3 history_tone) {
	// Keep temporal smoothing on stable detail. Limit lingering texture from
	// the previous pose where apparent color changes on the mutant itself.
	float difference = max_of(abs(current_tone - history_tone));
	float change = smoothstep(0.025, 0.10, difference);
	return mix(alpha, max(alpha, 0.90), change);
}
#endif
