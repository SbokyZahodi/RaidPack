#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat3 NormalMat;
uniform float AtlasSize;
uniform float PageSize;
uniform vec2 AtlasOrigin;
uniform sampler2D Sampler2;
flat out vec3 rootView;
flat out vec3 surfaceNormal;
flat out vec3 fallbackColor;
flat out vec2 rootUv;
flat out float rootFront;

void main() {
    int size = int(AtlasSize);
    int index = int(UV0.x + 0.5);
    vec2 cell = vec2(index % size, index / size);
    gl_Position = vec4((AtlasOrigin + cell + 0.5) / PageSize * 2.0 - 1.0, 0.0, 1.0);
    gl_PointSize = 1.0;
    rootView = (ModelViewMat * vec4(Position, 1.0)).xyz;
    surfaceNormal = normalize(NormalMat * Normal);
    vec4 rootClip = ProjMat * vec4(rootView, 1.0);
    rootUv = rootClip.xy / max(rootClip.w, 0.001) * 0.5 + 0.5;
    rootFront = rootClip.w;
    fallbackColor = Color.rgb * texelFetch(Sampler2, clamp(UV2 / 16, ivec2(0), textureSize(Sampler2, 0) - 1), 0).rgb;
}
