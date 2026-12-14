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
uniform float Blowout;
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

float grassHash2(vec2 p) {
    vec2 q = mod(p, 289.0);
    float h = mod((q.x * 34.0 + 1.0) * q.x + q.y, 289.0);
    h = mod((h * 34.0 + 1.0) * h, 289.0);
    return h * (1.0 / 289.0);
}

float grassNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = p - i;
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = grassHash2(i);
    float b = grassHash2(i + vec2(1.0, 0.0));
    float c = grassHash2(i + vec2(0.0, 1.0));
    float d = grassHash2(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float grassDryness(vec2 world) {
    float macro = grassNoise(world * 0.11 + vec2(-23.5, 41.2));
    float tuft = grassNoise(world * 0.37 + vec2(5.9, -13.8));
    return smoothstep(0.46, 0.72, 0.68 * macro + 0.32 * tuft);
}

void main() {
    float t = UV0.x;
    float height = UV0.y;
    vec2 world = GrassRoot.xz + TileOrigin;

    vec2 windDir = vec2(0.87, 0.49);
    vec2 crossDir = vec2(-0.49, 0.87);
    float along = dot(world, windDir);
    float across = dot(world, crossDir);

    float rainStrength = clamp(Rain / 0.85, 0.0, 1.0);
    float blowoutStrength = clamp(Blowout, 0.0, 1.0);
    // Rain drives strong sweeping gusts; blowout escalates to a full hurricane.
    float storm = max(rainStrength * 0.75, blowoutStrength);
    float squall = max(rainStrength * 0.88, blowoutStrength);

    // Calm breeze baseline (gentle symmetric sway in dry weather).
    float calmGust = 0.55 + 0.45 * sin(WindTime * 0.73 - world.x * 0.13 - world.y * 0.07);
    float calmFlow = sin(WindTime * 1.7 - world.x * 0.24 - world.y * 0.12)
                   + 0.28 * sin(WindTime * 4.1 + world.x * 0.8 - world.y * 0.6);
    float calmAngle = (0.09 + 0.13 * calmGust) * calmFlow;

    // Two angled macro-waves form organic rolling gust fronts separated by lulls.
    float frontA = 0.5 + 0.5 * sin(WindTime * 1.15 - along * 0.22 + across * 0.06);
    float frontB = 0.5 + 0.5 * sin(WindTime * 0.68 - along * 0.14 - across * 0.11 + 1.7);
    float gustWave = 0.60 * frontA + 0.40 * frontB;
    float gustSurge = gustWave * gustWave;

    // Mid-scale rolling ripples and fast turbulent whip riding inside each gust.
    float ripple = sin(WindTime * 2.5 - along * 0.55 + across * 0.18);
    float whip = sin(WindTime * 4.8 - along * 1.15 + across * 0.95)
               + 0.42 * sin(WindTime * 7.1 + world.x * 1.7 - world.y * 1.3);

    float clumpFlex = 0.88 + 0.24 * grassNoise(world * 0.55 + vec2(11.3, -7.4));
    float stormAlong = (0.34 * storm + 0.24 * blowoutStrength
                     + (0.81 * squall + 0.35 * blowoutStrength) * gustSurge
                     + (0.24 * storm + 0.22 * squall * gustSurge) * ripple
                     + (0.09 * storm + 0.18 * squall * gustSurge) * whip) * clumpFlex;

    // Cross-wind eddies let adjacent tufts fan and thrash laterally during gusts.
    float crossWave = sin(WindTime * 2.15 - along * 0.34 + across * 0.48)
                    + 0.45 * sin(WindTime * 4.6 + world.x * 1.2 + world.y * 0.85);
    float stormCross = (0.14 * storm + 0.26 * (squall * 0.75 + blowoutStrength * 0.45) * (0.35 + 0.65 * gustSurge))
                     * crossWave * clumpFlex;

    vec2 theta = windDir * (calmAngle * (1.0 - 0.35 * storm) + stormAlong)
               + crossDir * stormCross;
    float angleMag = length(theta);
    // Smoothly saturate near ~75 deg so strong gusts bow blades without stretching or folding.
    float clampedAngle = angleMag / sqrt(1.0 + (angleMag / 1.32) * (angleMag / 1.32));
    vec2 bendDir = angleMag > 0.0001 ? theta / angleMag : vec2(0.0);
    float localAngle = clampedAngle * t;

    vec3 pos = Position;
    pos.xz += bendDir * (height * t * sin(localAngle));
    pos.y -= height * t * (1.0 - cos(localAngle));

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

    float bladeRand = fract(sin(dot(world, vec2(12.9898, 78.233))) * 43758.5453);
    float bladeRand2 = fract(sin(dot(world, vec2(39.3468, 11.135))) * 24634.6345);
    float dryPatch = grassDryness(world);
    float dry = clamp(mix(dryPatch, 1.0, step(0.88, bladeRand) * 0.65) * mix(0.68, 1.04, bladeRand2), 0.0, 1.0);
    float tipWarm = clamp(dry + (1.0 - dry) * t * 0.22, 0.0, 1.0);

    vec3 baseColor = ground;
    float luma = max(dot(baseColor, vec3(0.2126, 0.7152, 0.0722)), 0.001);
    if (NativeMaterial > 0.5) {
        // Compensate Hysteria's vertical-normal skylight attenuation and lift dark soil averages.
        float targetLuma = pow(luma, 0.76) * 0.96;
        vec3 mutedOlive = mix(baseColor, vec3(luma), 0.16) * (targetLuma / luma);
        vec3 dryStraw = vec3(1.18, 1.01, 0.64) * max(targetLuma * 1.20, 0.34);
        baseColor = mix(mutedOlive, dryStraw, tipWarm);
    } else if (ShaderPack < 0.5) {
        vec3 dryStraw = vec3(1.18, 1.01, 0.64) * max(luma * 1.15, 0.22);
        baseColor = mix(baseColor, dryStraw, tipWarm * 0.85);
    } else {
        vec3 dryStraw = vec3(1.18, 1.00, 0.66) * max(luma * 1.15, 0.08);
        baseColor = mix(baseColor, dryStraw, tipWarm * 0.72);
    }
    float rootTip = mix(0.58, 1.22, smoothstep(0.0, 1.0, t));
    float bladeShade = mix(0.86, 1.14, bladeRand);
    vec3 finalColor = max(baseColor * rootTip * bladeShade, vec3(0.0));
    if (NativeMaterial > 0.5) finalColor = min(finalColor, vec3(1.0));
    leafColor = vec4(finalColor, 1.0);
}
