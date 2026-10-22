#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
in vec2 texCoord0;
out vec4 fragColor;

void main() {
    vec4 cached = texture(Sampler0, texCoord0);
    if (cached.a == 0.0) discard;
    // RGB already contains coverage alpha; a global HUD fade must modulate it too.
    fragColor = vec4(cached.rgb * ColorModulator.rgb * ColorModulator.a, cached.a * ColorModulator.a);
}
