#version 150

uniform float Range;
uniform float TileFade;
uniform float EdgePass;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
in vec4 leafColor;
in float viewDistance;
in float sceneMatched;
noperspective in float edgeDistance;
noperspective in float physicalHalfWidth;
out vec4 fragColor;

void main() {
    // Fractional coverage avoids opaque subpixel blades blinking between pixels.
    float coverage = min(clamp(physicalHalfWidth + 0.5 - abs(edgeDistance), 0.0, 1.0), 2.0 * physicalHalfWidth);
    float alpha = coverage * TileFade * (1.0 - smoothstep(Range - 12.0, Range, viewDistance));
    if (alpha < 0.003) discard;
    if (EdgePass < 0.5 && alpha < 0.999) discard;
    if (EdgePass > 0.5 && alpha >= 0.999) discard;
    float fog = smoothstep(FogStart, max(FogStart + 0.001, FogEnd), viewDistance);
    // Final terrain color already contains shader-pack fog and tonemapping.
    vec3 color = mix(leafColor.rgb, FogColor.rgb, fog * FogColor.a * (1.0 - sceneMatched));
    fragColor = vec4(color, alpha);
}
