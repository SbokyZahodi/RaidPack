#version 150

uniform sampler2D Sampler0;
uniform mat4 InverseViewProjection;
uniform float SkyDrift;
uniform float ShimmerTime;
uniform float Intensity;
uniform float Flash;
uniform float SkyAlpha;
uniform vec4 ColorModulator;

in vec2 screenUv;

out vec4 fragColor;

const float PI = 3.141592653589793;

void main() {
    // Unproject two depths with the exact world matrices. Their difference
    // cancels camera/bob translation, keeping the sky at infinity while still
    // following all rotations and projection effects applied to terrain.
    vec4 nearPoint = InverseViewProjection * vec4(screenUv, -1.0, 1.0);
    vec4 farPoint = InverseViewProjection * vec4(screenUv, 0.0, 1.0);
    vec3 dir = normalize(farPoint.xyz / farPoint.w - nearPoint.xyz / nearPoint.w);

    // A very slow front movement; the seam is hidden by the seamless panorama.
    float driftCos = cos(SkyDrift);
    float driftSin = sin(SkyDrift);
    dir.xz = vec2(dir.x * driftCos - dir.z * driftSin,
                  dir.x * driftSin + dir.z * driftCos);

    float u = atan(dir.z, dir.x) / (2.0 * PI) + 0.5;
    float v = acos(clamp(dir.y, -1.0, 1.0)) / PI;

    vec3 sky = texture(Sampler0, vec2(u, v)).rgb;
    // The reference cubemap is deliberately very dark; lift the fire without
    // washing out the black lower hemisphere.
    sky = pow(max(sky, 0.0), vec3(0.86));

    float horizon = exp(-abs(dir.y) * 7.0);
    vec3 tint = mix(vec3(1.0), vec3(1.10, 0.88, 0.70), clamp(Intensity, 0.0, 1.0));
    sky *= tint * (0.92 + 0.38 * Intensity + 0.62 * Flash);
    sky += vec3(0.55, 0.16, 0.03) * horizon
            * (0.08 + 0.22 * Intensity + 0.40 * Flash);
    sky += vec3(0.48, 0.15, 0.05) * Flash * 0.16;

    // The source cubemap's lower hemisphere is black because StalCraft's
    // terrain normally covers it. Minecraft's short fog plane can expose that
    // area, so fill it with the same warm fog instead of a black hole.
    float belowHorizon = 1.0 - smoothstep(-0.35, 0.0, dir.y);
    vec3 fogFill = vec3(0.58, 0.11, 0.01) * (0.75 + 0.30 * Intensity + 0.55 * Flash);
    sky = mix(sky, fogFill, belowHorizon * 0.88);

    // Gentle ember shimmer; kept tiny so the sky reads as a mass of clouds.
    sky *= 1.0 + 0.035 * sin(ShimmerTime * 1.35 + dir.x * 9.0 + dir.z * 7.0);

    fragColor = vec4(sky * ColorModulator.rgb,
                     clamp(SkyAlpha * ColorModulator.a, 0.0, 1.0));
}
