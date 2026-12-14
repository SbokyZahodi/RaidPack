#version 150

uniform sampler2D SolidDepth;
uniform sampler2D SceneDepth;
uniform sampler2D SceneColor;

uniform vec4 ColorModulator;
uniform float UseDepthMask;
uniform vec2 ScreenSize;
uniform float Daylight;

in vec2 texCoord;
in vec4 vertexColor;

out vec4 fragColor;

void main() {
    float shape = floor(texCoord.y);
    vec2 p = vec2(texCoord.x * 2.0 - 1.0, fract(texCoord.y) * 2.0 - 1.0);
    vec3 col = vertexColor.rgb;
    float alpha = 0.0;

    if (shape < 0.5) {
        // Shape 0: soft radial dust cloud / shelter ceiling dust puff.
        float r2 = dot(p, p);
        alpha = exp(-r2 * 3.4) * smoothstep(1.0, 0.12, r2) * vertexColor.a;
    } else if (shape < 1.5) {
        // Shape 1: lightning bolt ribbon with blazing core and crimson-amber aura.
        float edge = abs(p.x);
        float core = exp(-p.x * p.x * 26.0);
        float halo = exp(-p.x * p.x * 3.5) * smoothstep(1.0, 0.18, edge);
        col = mix(vertexColor.rgb, vec3(1.0, 0.98, 0.94), core * 0.88);
        alpha = clamp(halo * 0.72 + core, 0.0, 1.0) * vertexColor.a;
    } else if (shape < 2.5) {
        // Shape 2: glowing wind-driven ember / anomalous spark streak.
        float r2 = p.x * p.x * 1.5 + p.y * p.y * 0.85;
        float core = exp(-r2 * 14.0);
        float glow = exp(-r2 * 3.8) * smoothstep(1.0, 0.18, r2);
        col = mix(vertexColor.rgb, vec3(1.0, 0.95, 0.80), core * 0.72);
        alpha = clamp(glow * 0.75 + core, 0.0, 1.0) * vertexColor.a;
    } else {
        // Shape 3: tapered tumbling leaf silhouette.
        float halfWidth = max(0.0, 1.0 - p.y * p.y) * 0.88;
        float mask = smoothstep(halfWidth, halfWidth * 0.45, abs(p.x)) * step(abs(p.y), 0.95);
        alpha = mask * vertexColor.a;
    }

    if (alpha < 0.004) discard;

    if (UseDepthMask > 0.5) {
        vec2 screenUv = gl_FragCoord.xy / max(ScreenSize, vec2(1.0));
        float dSolid = texture(SolidDepth, screenUv).r;
        if (gl_FragCoord.z > dSolid + 1.0e-6) {
            discard;
        }
        float dScene = texture(SceneDepth, screenUv).r;
        if (gl_FragCoord.z > dScene + 1.0e-6) {
            // Outdoor lightning, embers, and wind behind translucent window glass:
            // keep fully occluded by solid walls/trees while remaining vividly readable
            // through dirty glass panes and respecting dark opaque window mullions.
            vec3 orig = texture(SceneColor, screenUv).rgb;
            float bright = max(orig.r, max(orig.g, orig.b));
            float lo = mix(0.015, 0.055, clamp(Daylight, 0.0, 1.0));
            float hi = mix(0.08, 0.22, clamp(Daylight, 0.0, 1.0));
            float pane = smoothstep(lo, hi, bright);
            float minGlass = (shape > 0.5 && shape < 2.5) ? 0.50 : 0.34;
            float glassAtten = mix(minGlass, 0.88, pane) * smoothstep(0.008, 0.032, bright);
            alpha *= glassAtten;
            if (alpha < 0.004) discard;
        }
    }

    fragColor = vec4(col * ColorModulator.rgb, alpha * ColorModulator.a);
}
