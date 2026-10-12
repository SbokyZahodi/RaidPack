#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec4 GrassRoot;
in vec3 BladeEdge;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform sampler2D RootLight;
uniform sampler2D Sampler2;
uniform float LightAtlasSize;
uniform vec2 LightAtlasOrigin;
uniform float Daylight;
uniform float ShaderPack;
uniform float WindTime;
uniform float Rain;
uniform vec2 ViewportSize;
uniform vec2 TileOrigin;
uniform vec3 PlayerLocal;
uniform float PlayerPressure;
uniform float NativeMaterial;
uniform float Range;
uniform float TileFade;
uniform float RasterScale;
uniform vec2 RasterOffset;
uniform mat3 ViewToWorldMat;
out vec4 leafColor;
out float viewDistance;
out float sceneMatched;
out vec2 nativeLight;
out vec3 nativePos;
noperspective out float edgeDistance;
noperspective out float physicalHalfWidth;

void main() {
    float t = UV0.x;
    float height = UV0.y;
    vec2 world = GrassRoot.xz + TileOrigin;
    float gust = 0.55 + 0.45 * sin(WindTime * 0.73 - world.x * 0.13 - world.y * 0.07);
    float flow = sin(WindTime * 1.7 - world.x * 0.24 - world.y * 0.12)
               + 0.28 * sin(WindTime * 4.1 + world.x * 0.8 - world.y * 0.6);
    float bend = t * t * height * (0.09 + 0.13 * gust + Rain * 0.1) * flow;
    vec3 pos = Position;
    pos.xz += vec2(0.87, 0.49) * bend;
    pos.y -= abs(bend) * 0.16 * t;

    vec2 away = GrassRoot.xz - PlayerLocal.xz;
    float contact = (1.0 - smoothstep(0.2, 1.05, length(away)))
                  * (1.0 - smoothstep(0.8, 1.6, abs(GrassRoot.y - PlayerLocal.y))) * PlayerPressure;
    pos.xz += away / max(length(away), 0.1) * contact * t * t * min(height, 0.7) * 0.55;
    pos.y -= contact * height * t * t * 0.16;

    vec3 widthOffset = vec3(BladeEdge.x, 0.0, BladeEdge.y);
    if (NativeMaterial > 0.5) {
        // Fade the actual silhouette instead of punching a pixel mask into the
        // packed gbuffer. All vertices of a blade share its root's distance.
        float rootDistance = length((ModelViewMat * vec4(GrassRoot.xyz, 1.0)).xyz);
        float widthFade = TileFade * (1.0 - smoothstep(Range - 12.0, Range, rootDistance));
        pos -= widthOffset * BladeEdge.z * (1.0 - widthFade);
    }
    vec4 view = ModelViewMat * vec4(pos, 1.0);
    vec4 clip = ProjMat * view;
    physicalHalfWidth = 0.0;
    edgeDistance = 0.0;
    if (NativeMaterial < 0.5) {
        // The late colour pass needs an analytic fringe. Native Hysteria uses
        // the unexpanded geometry and its own jitter/TAA, like terrain edges.
        vec4 centerClip = ProjMat * ModelViewMat * vec4(pos - widthOffset * BladeEdge.z, 1.0);
        vec2 halfPixels = (clip.xy / max(clip.w, 0.001) - centerClip.xy / max(centerClip.w, 0.001)) * ViewportSize * 0.5 * RasterScale;
        physicalHalfWidth = length(halfPixels);
        float filteredHalfWidth = max(physicalHalfWidth + 0.5, 0.75);
        vec2 direction = physicalHalfWidth > 0.00001 ? halfPixels / physicalHalfWidth : vec2(BladeEdge.z, 0.0);
        if (clip.w > 0.0) clip.xy += direction * (filteredHalfWidth - physicalHalfWidth) * 2.0 / (ViewportSize * RasterScale) * clip.w;
        edgeDistance = BladeEdge.z * filteredHalfWidth;
    }
    clip.xy = clip.xy * RasterScale + clip.w * (RasterScale - 1.0);
    clip.xy += RasterOffset * clip.w;
    gl_Position = clip;
    viewDistance = length(view.xyz);

    // World-anchored lighting is evaluated once per root in grass_light.
    // Occlusion by a hand, wall or slab does not change a blade's light source.
    // The vanilla lightmap already includes day/night, block light and gamma.
    vec3 ground = Color.rgb;
    if (NativeMaterial < 0.5)
        ground *= texelFetch(Sampler2, clamp(UV2 / 16, ivec2(0), textureSize(Sampler2, 0) - 1), 0).rgb;
    nativeLight = clamp(vec2(UV2) / 240.0, 0.0, 1.0);
    nativePos = ViewToWorldMat * view.xyz;
    sceneMatched = 0.0;
    if (ShaderPack > 0.5) {
        int index = int(GrassRoot.w + 0.5);
        int size = max(1, int(LightAtlasSize));
        vec4 cached = texelFetch(RootLight, ivec2(LightAtlasOrigin) + ivec2(index % size, index / size), 0);
        ground = cached.rgb;
        float exposure = cached.a;
        sceneMatched = step(0.001, exposure);
        if (exposure > 0.001) ground *= min(1.0, mix(0.06, 1.0, Daylight) / exposure);
    }
    // Retain terrain hue and luminance, with small variation instead of bright biome-only blades.
    float dry = fract(sin(dot(world, vec2(12.9898, 78.233))) * 43758.5453) * 0.12;
    vec3 variation = mix(vec3(1.0), vec3(1.06, 0.98, 0.86), dry) * (0.92 + 0.14 * t);
    leafColor = vec4(ground * variation, 1.0);
}
