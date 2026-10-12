#version 120
#include "/lib/settings.glsl"
uniform sampler2D colortex0;
uniform float viewWidth;
uniform float viewHeight;
uniform float nightVision;
varying vec2 texcoord;

vec3 grade(vec3 color) {
    color = clamp(color * ZONE_EXPOSURE, 0.0, 1.0);
    float luminance = dot(color, vec3(0.2126, 0.7152, 0.0722));
    float strength = 1.0 - clamp(nightVision, 0.0, 1.0);
    float green = smoothstep(0.02, 0.18, color.g - max(color.r, color.b));
    color.g = mix(color.g, (color.r + color.g + color.b) / 3.0, green * 0.16 * strength);
    color = mix(vec3(luminance), color, mix(1.0, ZONE_SATURATION, strength));
    vec3 tint = mix(vec3(0.96, 0.99, 1.035), vec3(1.025, 1.005, 0.975), luminance);
    color *= mix(vec3(1.0), tint, strength);
    // A gentle toe retains near-black texture detail without raising pure black.
    color += 0.06 * color * (1.0 - color) * (1.0 - color) * strength;
    color += 0.10 * color * (1.0 - color) * (2.0 * color - 1.0) * strength;
    return clamp(color, 0.0, 1.0);
}

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#if ZONE_SHARPNESS > 0
    vec2 pixel = 1.0 / vec2(viewWidth, viewHeight);
    vec3 average = (texture2D(colortex0, texcoord + vec2(pixel.x, 0.0)).rgb
        + texture2D(colortex0, texcoord - vec2(pixel.x, 0.0)).rgb
        + texture2D(colortex0, texcoord + vec2(0.0, pixel.y)).rgb
        + texture2D(colortex0, texcoord - vec2(0.0, pixel.y)).rgb) * 0.25;
    color += clamp((color - average) * (float(ZONE_SHARPNESS) * 0.01), vec3(-0.018), vec3(0.018));
#endif
    gl_FragColor = vec4(grade(color), 1.0);
}
