#include "/lib/settings.glsl"
varying vec4 vertexColor;
varying vec2 texcoord;
varying vec2 lmcoord;
varying vec3 viewPosition;
varying vec3 playerPosition;
varying vec3 worldNormal;
uniform mat4 gbufferModelViewInverse;
#ifdef TERRAIN
attribute vec4 mc_Entity;
attribute vec2 mc_midTexCoord;
uniform mat4 gbufferModelView;
uniform vec3 cameraPosition;
uniform float frameTimeCounter;
uniform float rainStrength;
#endif

void main() {
    vertexColor = gl_Color;
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    vec4 view = gl_ModelViewMatrix * gl_Vertex;
    vec3 player = (gbufferModelViewInverse * view).xyz;
#if defined(TERRAIN) && defined(WAVING_FOLIAGE)
    // Only explicitly mapped foliage moves; plants keep their lower vertices fixed.
    float foliage = mc_Entity.x;
    if (foliage == 1001.0 || foliage == 1002.0) {
        vec3 world = player + cameraPosition;
        float anchor = foliage == 1001.0 ? 0.45 : step(texcoord.y, mc_midTexCoord.y);
        float wave = sin(world.x * 0.13 + world.z * 0.09 + frameTimeCounter * 1.3);
        float gust = 0.65 + 0.35 * sin(frameTimeCounter * 0.37 + world.z * 0.025);
        player.xz += vec2(1.0, 0.45) * wave * gust * anchor * mix(0.10, 0.16, rainStrength);
        view = gbufferModelView * vec4(player, 1.0);
    }
#endif
    viewPosition = view.xyz;
    playerPosition = player;
    worldNormal = normalize(gl_NormalMatrix * gl_Normal);
    gl_Position = gl_ProjectionMatrix * view;
}
