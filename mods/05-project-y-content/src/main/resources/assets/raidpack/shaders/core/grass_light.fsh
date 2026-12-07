#version 150

uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
uniform sampler2D PreviousLight;
uniform mat4 InverseProjMat;
uniform vec2 ViewportSize;
uniform float Daylight;
uniform float HistoryValid;
uniform float ShaderPack;
uniform float CaptureBlend;
uniform float AtlasSize;
uniform vec2 AtlasOrigin;
flat in vec3 rootView;
flat in vec3 surfaceNormal;
flat in vec3 fallbackColor;
flat in vec2 rootUv;
flat in float rootFront;
out vec4 fragColor;

float ambient(float day) { return mix(0.06, 1.0, day); }

void main() {
    vec4 previous = texelFetch(PreviousLight, ivec2(gl_FragCoord.xy), 0);
    // Never turn an unobserved root into bright biome grass under a shader pack.
    // Alpha stores exposure at the last visible sample, including valid black surfaces.
    // Preserve that baseline while hidden instead of accumulating tiny per-frame changes.
    vec3 ground = fallbackColor * ambient(Daylight) * mix(1.0, 0.12, ShaderPack);
    float matched = 0.0;
    if (HistoryValid > 0.5 && previous.a > 0.001) {
        ground = previous.rgb;
        matched = previous.a;
    }
    if (rootFront > 0.0 && all(greaterThan(rootUv, vec2(0.0))) && all(lessThan(rootUv, vec2(1.0)))) {
        vec3 sum = vec3(0.0), low = vec3(1.0), high = vec3(0.0);
        float count = 0.0;
        // Reconstruct each pixel on the root's surface plane. Equal view-depth
        // rejects distant/grazing ground: even one pixel can be metres away along
        // the same slope. Perpendicular plane distance still rejects occluders.
        for (int tap = 0; tap < 5; tap++) {
            vec2 offset = tap == 1 ? vec2(2.0, 0.0) : tap == 2 ? vec2(-2.0, 0.0)
                        : tap == 3 ? vec2(0.0, 2.0) : tap == 4 ? vec2(0.0, -2.0) : vec2(0.0);
            vec2 uv = rootUv + offset / ViewportSize;
            if (any(lessThanEqual(uv, vec2(0.0))) || any(greaterThanEqual(uv, vec2(1.0)))) continue;
            ivec2 pixel = ivec2(uv * ViewportSize);
            float depth = texelFetch(SceneDepth, pixel, 0).r;
            if (depth >= 0.999999) continue;
            vec2 pixelUv = (vec2(pixel) + 0.5) / ViewportSize;
            vec4 sampleView = InverseProjMat * vec4(pixelUv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
            vec3 delta = sampleView.xyz / sampleView.w - rootView;
            // Keep the probe local, even where unrelated terrain is coplanar.
            // Fetch color from this exact pixel as well: linear filtering could
            // blend in a hand/wall whose depth was never validated.
            if (abs(dot(delta, surfaceNormal)) > 0.08 || dot(delta, delta) > 4.0) continue;
            vec3 color = texelFetch(SceneColor, pixel, 0).rgb;
            sum += color; low = min(low, color); high = max(high, color); count += 1.0;
        }
        if (count > 0.0) {
            // Trim isolated bright/dark pixels without sorting an array per vertex.
            ground = count >= 3.0 ? (sum - low - high) / (count - 2.0) : sum / count;
            if (HistoryValid > 0.5 && previous.a > 0.001)
                ground = mix(previous.rgb * min(1.0, ambient(Daylight) / previous.a), ground, CaptureBlend);
            matched = ambient(Daylight);
        }
    }
    fragColor = vec4(ground, matched);
}
