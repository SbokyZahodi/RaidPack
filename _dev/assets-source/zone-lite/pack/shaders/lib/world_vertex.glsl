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
uniform float projectyBlowout;
uniform float projectyWindTime;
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
        float t = projectyWindTime > 0.0 ? projectyWindTime : frameTimeCounter;
        float rain_s = clamp(rainStrength / 0.85, 0.0, 1.0);
        float blowout_s = clamp(projectyBlowout, 0.0, 1.0);
        float storm = max(rain_s * 0.75, blowout_s);
        float anchor = foliage == 1001.0 ? 0.45 : step(texcoord.y, mc_midTexCoord.y);
        vec2 wind_dir = vec2(0.866, 0.5);
        vec2 cross_dir = vec2(-0.5, 0.866);
        float along = dot(world.xz, wind_dir);
        float across = dot(world.xz, cross_dir);
        float wave = sin(along * 0.14 + across * 0.08 - t * 1.3);
        float gust_front = 0.5 + 0.5 * sin(t * 1.15 - along * 0.22 + across * 0.06);
        float gust_surge = gust_front * gust_front;
        float calm_gust = 0.65 + 0.35 * sin(t * 0.37 + world.z * 0.025);
        float along_disp = wave * calm_gust * 0.10 + (0.09 * storm + (0.18 * storm + 0.10 * blowout_s) * gust_surge)
                         + (0.06 * storm + 0.08 * storm * gust_surge) * sin(t * 2.4 - along * 0.4 + world.y * 0.18);
        float cross_disp = (0.04 * storm + 0.07 * (storm + 0.5 * blowout_s) * gust_surge)
                         * sin(t * 2.1 - along * 0.3 + across * 0.45);
        player.xz += (wind_dir * along_disp + cross_dir * cross_disp) * anchor;
        player.y += (0.03 * storm + 0.04 * storm * gust_surge) * sin(t * 2.6 - along * 0.4 + world.y * 0.22) * anchor;
        view = gbufferModelView * vec4(player, 1.0);
    }
#endif
    viewPosition = view.xyz;
    playerPosition = player;
    worldNormal = normalize(gl_NormalMatrix * gl_Normal);
    gl_Position = gl_ProjectionMatrix * view;
}
