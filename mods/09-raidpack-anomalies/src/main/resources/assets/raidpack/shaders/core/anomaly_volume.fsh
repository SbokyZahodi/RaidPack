#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float FlowTime;
uniform float NightBrightness;
uniform vec2 OutSize;
uniform float VolumeKind;
uniform float VolumeStrength;
uniform float VolumeChromatic;
uniform float VolumeDensity;
uniform float VolumeMode;
uniform vec4 VolumeShape;
uniform vec3 CameraPos;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

in vec4 vertexColor;
in vec3 localPos;
out vec4 fragColor;

float hash(vec2 p) {
    p = mod(p, 64.0);
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
               mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
}

float fbm2(vec2 p) {
    return noise(p) * 0.65 + noise(p * 2.13 + vec2(7.3, -3.1)) * 0.35;
}

float fbm(vec2 p) {
    return noise(p) * 0.55 + noise(p * 2.13 + vec2(7.3, -3.1)) * 0.30
         + noise(p * 4.31 + vec2(-5.7, 9.2)) * 0.15;
}

vec2 rotate(vec2 v, float a) {
    float s = sin(a);
    float c = cos(a);
    return vec2(c * v.x - s * v.y, s * v.x + c * v.y);
}

vec2 fieldScreenUV() {
    vec4 clip = ProjMat * ModelViewMat * vec4(0.0, VolumeShape.w, 0.0, 1.0);
    float w = max(abs(clip.w), 1.0e-4);
    return clip.xy / w * 0.5 + 0.5;
}

// Analytical intersection depth through the normalized unit ellipsoid.
vec2 ellipsoidRay(vec3 ro, vec3 rd) {
    vec3 invR = 1.0 / max(VolumeShape.xyz, vec3(0.08));
    vec3 roS = (ro - vec3(0.0, VolumeShape.w, 0.0)) * invR;
    vec3 rdS = rd * invR;
    float a = dot(rdS, rdS);
    float b = dot(roS, rdS);
    float c = dot(roS, roS) - 1.0;
    float disc = b * b - a * c;
    if (disc <= 0.0) {
        return vec2(0.0);
    }
    float root = sqrt(disc);
    float t0 = max(0.0, (-b - root) / a);
    float t1 = max(0.0, (-b + root) / a);
    float tClosest = clamp(-b / a, t0, t1);
    float impact = length(roS + rdS * tClosest);
    return vec2(max(0.0, t1 - t0), impact);
}

// VolumeKind matches AnomalyType.ordinal(): 0=ELECTRA, 1=KISSEL, 2=CAROUSEL, 3=TRAMPOLINE, 4=STEAM, 5=LIGHTER, 6=BLACKHOLE
vec2 warpUV(vec2 uv, vec2 center, vec3 p, int kind, float amount, float falloff) {
    vec2 delta = uv - center;
    float dist = length(delta) + 1.0e-4;
    float n = fbm2(p.xz * 3.6 + FlowTime * 0.45) - 0.5;
    float n2 = fbm2(p.zy * 3.4 - FlowTime * 0.38) - 0.5;
    vec2 noiseW = vec2(n, n2) * 0.012 * amount;
    if (kind == 0) {
        float jitter = fbm2(p.xz * 16.0 + FlowTime * 6.0) - 0.5;
        return uv + noiseW * 0.65 + vec2(jitter, -jitter) * 0.008 * amount;
    }
    if (kind == 1) {
        return uv + vec2(n, n2 * 0.55) * 0.014 * amount;
    }
    if (kind == 2) {
        float ang = amount * 0.85 / (dist * 8.0 + 0.24);
        return center + rotate(delta, ang * falloff) + noiseW * 0.5;
    }
    if (kind == 3) {
        float wave = sin(FlowTime * 2.6 - falloff * 6.0) * 0.5 + 0.5;
        float lens = (0.30 + 0.70 * wave) * amount;
        return center + delta * (1.0 - 0.08 * lens * falloff) + vec2(n, n2) * 0.012 * lens;
    }
    if (kind == 4 || kind == 5) {
        float rise = (kind == 5) ? 1.35 : 0.75;
        float flicker = kind == 5 ? 0.65 + 0.35 * sin(FlowTime * 5.2 + p.y * 10.0) : 1.0;
        return uv + vec2(n * 0.012, abs(n2) * 0.018 * rise) * amount * flicker + noiseW * 0.35;
    }
    if (kind == 7) {
        // Katun gravitational air-lens bubble: world swims and bends transparently through the sphere.
        float ripple = sin(FlowTime * 4.2 + dist * 24.0) * 0.5 + 0.5;
        float lens = amount * (0.26 + 0.14 * ripple) * falloff / (dist * 4.2 + 0.18);
        vec2 swirl = rotate(delta, amount * 0.24 * falloff * sin(FlowTime * 1.8));
        return center + swirl * (1.0 - lens) + noiseW * 0.85;
    }
    // Blackhole gravitational lensing: tightly focused around the dark event horizon, fading well inside the rim.
    float pinch = amount * 0.34 * falloff / (dist * 5.5 + 0.16);
    return center + delta * (1.0 - pinch) + noiseW * 0.22;
}

vec3 sampleScene(vec2 uv, vec2 center, float chroma) {
    uv = clamp(uv, vec2(0.002), vec2(0.998));
    if (chroma < 0.01) {
        return texture(Sampler0, uv).rgb;
    }
    vec2 dir = uv - center;
    vec3 color;
    color.r = texture(Sampler0, clamp(uv + dir * 0.010 * chroma, vec2(0.002), vec2(0.998))).r;
    color.g = texture(Sampler0, uv).g;
    color.b = texture(Sampler0, clamp(uv - dir * 0.010 * chroma, vec2(0.002), vec2(0.998))).b;
    return color;
}

void main() {
    int kind = int(VolumeKind + 0.5);
    vec2 uv = gl_FragCoord.xy / max(OutSize, vec2(1.0));
    vec4 tint = vertexColor * ColorModulator;
    if (VolumeMode > 0.5) {
        vec2 center = vec2(0.5, 0.48);
        vec2 aspect = vec2(OutSize.x / max(OutSize.y, 1.0), 1.0);
        float peripheral = smoothstep(0.10, 0.46, length((uv - center) * aspect));
        vec2 warped = warpUV(uv, center, vec3(localPos.xy, FlowTime * 0.1), kind,
                             VolumeStrength * peripheral, 1.0);
        vec3 scene = sampleScene(warped, center, VolumeChromatic * VolumeStrength * peripheral);
        float cloud = fbm(uv * 9.0 + vec2(FlowTime * 0.07, -FlowTime * 0.13));
        vec3 pressureTint = vec3(0.86, 0.92, 1.0);
        if (kind == 1) pressureTint = vec3(0.74, 0.91, 0.48);
        else if (kind == 2) pressureTint = vec3(0.84, 0.78, 0.66);
        else if (kind == 4) pressureTint = vec3(1.08, 1.12, 1.14);
        else if (kind == 5) pressureTint = vec3(1.15, 0.83, 0.61);
        else if (kind == 6) pressureTint = vec3(0.62, 0.60, 0.66);
        float veil = VolumeDensity * peripheral * (0.10 + cloud * 0.20);
        if (kind == 4) {
            float mist = VolumeDensity * (0.25 + peripheral * 0.55) * (0.45 + cloud * 0.30);
            fragColor = vec4(mix(scene, vec3(0.74, 0.80, 0.81) * NightBrightness, mist), 1.0);
            return;
        }
        fragColor = vec4(mix(scene, scene * pressureTint, veil), 1.0);
        return;
    }

    vec3 ray = normalize(localPos - CameraPos);
    vec2 hit = ellipsoidRay(CameraPos, ray);
    float path = hit.x;
    float impact = clamp(hit.y, 0.0, 1.0);
    if (path < 0.01) {
        discard;
    }

    // Smooth quartic radial fade guarantees zero hard spherical dome edge.
    float radial = 1.0 - smoothstep(0.05, 0.86, impact);
    radial = radial * radial;
    float shell = smoothstep(0.0, 0.55, path) * radial;
    float alpha = clamp(shell * VolumeDensity * tint.a, 0.0, 1.0);
    if (alpha < 0.012) {
        discard;
    }

    vec2 center = fieldScreenUV();
    vec3 pMid = CameraPos + ray * (length(localPos - CameraPos) + path * 0.35);
    vec2 warped = warpUV(uv, center, pMid, kind, VolumeStrength * shell, shell);
    vec3 scene = sampleScene(warped, center, VolumeChromatic * shell);

    if (kind == 5) {
        fragColor = vec4(scene, alpha);
        return;
    }
    if (kind == 6) {
        float shadow = exp(-pow((impact - 0.24) / 0.16, 2.0));
        vec3 lensed = scene * vec3(0.30, 0.27, 0.36);
        vec3 col = mix(lensed, vec3(0.014, 0.011, 0.020), shadow * 0.42);
        fragColor = vec4(col, alpha);
        return;
    }
    if (kind == 7) {
        // Transparent refractive bubble rim highlight so the distorted air sphere reads crisply against any background.
        float rim = smoothstep(0.28, 0.78, impact) * (1.0 - smoothstep(0.78, 0.96, impact));
        vec3 col = mix(scene, scene * vec3(0.96, 1.02, 1.06) + vec3(0.10, 0.14, 0.17) * NightBrightness, rim * 0.48);
        fragColor = vec4(col, alpha);
        return;
    }
    fragColor = vec4(scene, alpha);
}