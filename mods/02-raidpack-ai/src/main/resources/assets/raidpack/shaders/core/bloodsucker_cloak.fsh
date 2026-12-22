#version 150

uniform sampler2D SceneColor;
uniform vec4 ColorModulator;
uniform vec2 OutSize;
uniform float CloakAmount;
uniform float CloakTime;
uniform float CloakGlitch;
uniform float DissolveDir;
uniform float DepthOnly;
uniform float WakeAlpha;

in vec4 vertexColor;
in vec2 texCoord0;
in vec3 localPos;
in vec3 viewPos;
in vec3 viewNormal;

out vec4 fragColor;

float hash3(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float noise3(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);

    float n000 = hash3(i + vec3(0.0, 0.0, 0.0));
    float n100 = hash3(i + vec3(1.0, 0.0, 0.0));
    float n010 = hash3(i + vec3(0.0, 1.0, 0.0));
    float n110 = hash3(i + vec3(1.0, 1.0, 0.0));
    float n001 = hash3(i + vec3(0.0, 0.0, 1.0));
    float n101 = hash3(i + vec3(1.0, 0.0, 1.0));
    float n011 = hash3(i + vec3(0.0, 1.0, 1.0));
    float n111 = hash3(i + vec3(1.0, 1.0, 1.0));

    float nx00 = mix(n000, n100, f.x);
    float nx10 = mix(n010, n110, f.x);
    float nx01 = mix(n001, n101, f.x);
    float nx11 = mix(n011, n111, f.x);
    float nxy0 = mix(nx00, nx10, f.y);
    float nxy1 = mix(nx01, nx11, f.y);
    return mix(nxy0, nxy1, f.z);
}

float fbm3(vec3 p) {
    return noise3(p) * 0.65 + noise3(p * 2.07 + vec3(11.3, -4.7, 7.9)) * 0.35;
}

vec3 sampleRefracted(vec2 uv, vec2 offset, float chroma) {
    vec2 gUv = clamp(uv + offset, vec2(0.002), vec2(0.998));
    if (chroma < 0.004) {
        return texture(SceneColor, gUv).rgb;
    }
    vec2 rUv = clamp(uv + offset * (1.0 + chroma), vec2(0.002), vec2(0.998));
    vec2 bUv = clamp(uv + offset * (1.0 - chroma), vec2(0.002), vec2(0.998));
    return vec3(
        texture(SceneColor, rUv).r,
        texture(SceneColor, gUv).g,
        texture(SceneColor, bUv).b
    );
}

void main() {
    if (DepthOnly > 0.5) {
        fragColor = vec4(0.0);
        return;
    }

    float nLen = length(viewNormal);
    vec3 N = nLen > 1.0e-5 ? (viewNormal / nLen) : vec3(0.0, 0.0, 1.0);
    if (!gl_FrontFacing) {
        N = -N;
    }
    float viewDist = max(0.35, length(viewPos));
    // Fade optical refraction cleanly into distant fog so silhouettes never cut through Hysteria haze.
    float distFade = 1.0 - smoothstep(16.0, 42.0, viewDist);
    if (distFade <= 0.005) {
        discard;
    }

    vec3 V = -viewPos / viewDist;
    float ndotv = clamp(dot(N, V), 0.0, 1.0);
    float fresnel = pow(1.0 - ndotv, 2.2);
    vec2 screenUv = gl_FragCoord.xy / max(OutSize, vec2(1.0));

    vec3 flowPos = localPos * 4.4 + vec3(0.0, -CloakTime * 2.1, CloakTime * 0.55);
    float n1 = fbm3(flowPos) - 0.5;
    float n2 = fbm3(flowPos * 1.33 + vec3(13.4, -7.1, 5.9)) - 0.5;
    float distScale = clamp(5.2 / max(viewDist, 2.2), 0.18, 1.20);
    vec2 baseBend = (-N.xy * 0.014 + vec2(n1, n2) * 0.011) * distScale;

    // Brief pure-air refraction collapse left behind on cloak-in / reveal (zero unlit tint or particles).
    if (WakeAlpha > 0.001) {
        float wake = clamp(WakeAlpha, 0.0, 1.0) * distFade;
        float alpha = wake * (0.22 + fresnel * 0.58);
        if (alpha < 0.01) {
            discard;
        }
        vec3 scene = sampleRefracted(screenUv, baseBend * (0.65 + wake * 0.85), 0.08 * fresnel * distScale);
        fragColor = vec4(scene, clamp(alpha, 0.0, 0.78)) * ColorModulator;
        return;
    }

    // Pure optical distortion strictly on the active dissolve frontier and gunfire disruption.
    // Solid flesh is rendered in the native entity pass with real world/Hysteria lighting and fog;
    // fully cloaked bloodsuckers draw zero pixels.
    float bodyY = vertexColor.r;
    float dissolveNoise = fbm3(localPos * 3.7);
    float directional = DissolveDir >= 0.0 ? bodyY : (1.0 - bodyY);
    float fieldCoord = directional * 0.62 + dissolveNoise * 0.38;
    float threshold = CloakAmount * 1.16 - 0.08;
    float delta = fieldCoord - threshold;

    float transitionEnv = smoothstep(0.01, 0.14, CloakAmount) * (1.0 - smoothstep(0.86, 0.99, CloakAmount));
    float frontier = exp(-pow(delta / 0.105, 2.0)) * transitionEnv;
    // Soft disappearing air wake immediately behind the dissolving wave (never persists at full cloak).
    float behindWake = smoothstep(-0.28, 0.0, delta) * (1.0 - smoothstep(0.0, 0.08, delta)) * transitionEnv * 0.42;

    float glitchRip = 0.0;
    if (CloakGlitch > 0.02) {
        float gNoise = fbm3(localPos * 6.5 + vec3(CloakTime * 9.0, -CloakTime * 6.5, CloakTime * 4.5));
        glitchRip = smoothstep(0.32, 0.78, gNoise) * CloakGlitch * (0.50 + 0.50 * fresnel);
    }

    float mask = clamp(max(frontier, behindWake) + glitchRip, 0.0, 1.0) * distFade;
    if (mask < 0.015) {
        discard;
    }

    vec2 bend = baseBend * (0.75 + mask * 1.15 + CloakGlitch * 0.85) * (0.65 + fresnel * 0.85);
    float chroma = (0.10 * frontier + 0.22 * glitchRip) * distScale;
    vec3 refracted = sampleRefracted(screenUv, bend, chroma);

    float alpha = clamp(mask * (0.45 + 0.55 * fresnel), 0.0, 0.90);
    fragColor = vec4(refracted, alpha) * ColorModulator;
}
