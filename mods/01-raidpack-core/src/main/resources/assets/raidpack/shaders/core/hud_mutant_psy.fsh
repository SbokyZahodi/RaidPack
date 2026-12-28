#version 150
uniform sampler2D Sampler0;
uniform vec2 OutSize;
uniform float EffectTime;
uniform float PsyStrength;
uniform float DrowsyStrength;
out vec4 fragColor;

void main() {
    vec2 uv = gl_FragCoord.xy / OutSize;
    vec2 halfPixel = 0.5 / OutSize;
    float psy = clamp(PsyStrength, 0.0, 1.0);
    float drowsy = clamp(DrowsyStrength, 0.0, 1.0);
    vec3 color = texture(Sampler0, uv).rgb;

    if (psy > 0.002) {
        // Pseudodog psy-aim defense: triple vision (left/right drifting ghosts + subtle chromatic split).
        float scale = OutSize.y / 1080.0;
        float wobbleX = 16.0 + 7.0 * sin(EffectTime * 4.2);
        float wobbleY = 4.5 * cos(EffectTime * 3.1);
        vec2 offA = vec2(wobbleX, wobbleY) * scale * psy / OutSize;
        vec2 offB = vec2(-wobbleX * 0.92, -wobbleY * 1.15 + 3.0 * sin(EffectTime * 5.0)) * scale * psy / OutSize;

        vec3 ghostA = texture(Sampler0, clamp(uv + offA, halfPixel, 1.0 - halfPixel)).rgb;
        vec3 ghostB = texture(Sampler0, clamp(uv + offB, halfPixel, 1.0 - halfPixel)).rgb;
        vec3 tripled = color * (1.0 - 0.56 * psy) + (ghostA * 0.30 + ghostB * 0.26) * psy;

        // Subtle peripheral chromatic fringe so the psy interference reads distinctly from blunt concussion.
        vec2 fromCenter = uv - vec2(0.5);
        float edge = clamp(length(fromCenter) * 1.65, 0.0, 1.0);
        vec2 chromaOff = fromCenter * (0.012 * psy * edge);
        float rCh = texture(Sampler0, clamp(uv + chromaOff, halfPixel, 1.0 - halfPixel)).r;
        float bCh = texture(Sampler0, clamp(uv - chromaOff, halfPixel, 1.0 - halfPixel)).b;
        color = vec3(mix(tripled.r, rCh, 0.38 * psy), tripled.g, mix(tripled.b, bCh, 0.38 * psy));
    }

    if (drowsy > 0.002) {
        // Bayun cat drowsiness: gentle heavy-eyelid darkening top & bottom + soft peripheral dimming.
        float blinkPulse = 0.05 * sin(EffectTime * 1.8) * drowsy;
        float lidDist = abs(uv.y - 0.5) * 2.0;
        float lid = smoothstep(0.42 - 0.14 * drowsy, 1.02 - 0.12 * drowsy + blinkPulse, lidDist);
        float radial = smoothstep(0.38, 1.05, length((uv - vec2(0.5)) * vec2(1.2, 1.5)));
        float dim = clamp((lid * 0.58 + radial * 0.28) * drowsy, 0.0, 0.72);
        color *= (1.0 - dim);
    }

    fragColor = vec4(color, 1.0);
}
