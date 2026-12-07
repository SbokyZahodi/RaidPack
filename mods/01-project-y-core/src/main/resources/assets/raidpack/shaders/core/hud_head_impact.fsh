#version 150
uniform sampler2D Sampler0;
uniform vec2 OutSize;
uniform float Strength;
uniform float EffectTime;
out vec4 fragColor;

void main() {
    vec2 uv = gl_FragCoord.xy / OutSize;
    float strength = clamp(Strength, 0.0, 1.0);
    // Two displaced scene samples; no white flash, tint or brightness lift.
    // Pixel separation scales with window height, so GUI scale cannot alter the effect.
    vec2 pixels = vec2(10.0 + 3.0 * sin(EffectTime * 4.0), 2.0 * sin(EffectTime * 3.0));
    vec2 offset = pixels * (OutSize.y / 1080.0) * strength / OutSize;
    vec2 halfPixel = 0.5 / OutSize;
    vec3 original = texture(Sampler0, uv).rgb;
    vec3 echo = texture(Sampler0, clamp(uv + offset, halfPixel, 1.0 - halfPixel)).rgb;
    fragColor = vec4(mix(original, echo, 0.42 * strength), 1.0);
}
