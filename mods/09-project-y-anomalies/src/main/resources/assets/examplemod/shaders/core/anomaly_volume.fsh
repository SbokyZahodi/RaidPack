#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform float FlowTime;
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
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
               mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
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

float ellipsoid(vec3 p) {
    vec3 q = (p - vec3(0.0, VolumeShape.w, 0.0)) / max(VolumeShape.xyz, vec3(0.08));
    return length(q) - 1.0;
}

float densityAt(vec3 p, int kind) {
    float n = fbm(p.xz * 3.4 + vec2(FlowTime * 0.31, FlowTime * 0.17));
    float n2 = fbm(p.xy * 2.8 - vec2(FlowTime * 0.22, 0.0));
    float radial = 1.0 - clamp(length(vec2(p.x, p.z)), 0.0, 1.0);
    if (kind == 0) {
        return pow(max(0.0, n - 0.42), 1.4) * (0.35 + radial);
    }
    if (kind == 1) {
        float height = 1.0 - smoothstep(0.0, 0.45, p.y);
        return (0.28 + n * 0.55) * height + n2 * 0.12;
    }
    if (kind == 2) {
        return (0.18 + n * 0.50) * (0.4 + radial);
    }
    if (kind == 3) {
        float wobble = (n - 0.5) * 0.18;
        float core = 1.0 - smoothstep(0.16, 0.68, length(p.xz + vec2(wobble, -wobble)));
        float height = smoothstep(0.02, 0.15, p.y)
                     * (1.0 - smoothstep(0.55, 0.90, p.y));
        return (0.18 + n2 * 0.52) * core * height;
    }
    if (kind == 4) {
        float column = 1.0 - smoothstep(0.15, 0.62, length(vec2(p.x, p.z)));
        return (0.20 + n2 * 0.55) * column;
    }
    if (kind == 5) {
        return (0.16 + n * 0.45) * (0.2 + radial * 1.1);
    }
    if (kind == 6) {
        float wobble = (n2 - 0.5) * (0.10 + p.y * 0.17);
        float column = 1.0 - smoothstep(0.12, 0.52, length(p.xz + vec2(wobble, -wobble * 0.6)));
        float plume = 1.0 - smoothstep(0.55, 1.15, p.y);
        return (0.16 + n2 * 0.65) * column * plume;
    }
    float core = 1.0 - smoothstep(0.0, 0.55, length(p - vec3(0.0, VolumeShape.w, 0.0)));
    return 0.15 + core * 0.70 + n * 0.12;
}

vec2 warpUV(vec2 uv, vec2 center, vec3 p, int kind, float amount) {
    vec2 delta = uv - center;
    float dist = length(delta) + 1.0e-4;
    float n = fbm(p.xz * 4.0 + FlowTime * 0.45) - 0.5;
    float n2 = fbm(p.zy * 3.5 - FlowTime * 0.38) - 0.5;
    vec2 noiseW = vec2(n, n2) * 0.018 * amount;
    if (kind == 0) {
        float jitter = (fbm(p.xz * 18.0 + FlowTime * 6.4) - 0.5);
        return uv + noiseW + vec2(jitter, -jitter) * 0.014 * amount;
    }
    if (kind == 1) {
        return uv + vec2(n, n2 * 0.6) * 0.022 * amount;
    }
    if (kind == 2 || kind == 5) {
        float ang = amount * 1.35 / (dist * 7.0 + 0.18);
        if (kind == 5) {
            ang = -ang * 1.25;
        }
        return center + rotate(delta, ang) + noiseW * 0.6;
    }
    if (kind == 3) {
        float pulse = 0.65 + 0.35 * sin(FlowTime * 4.2);
        return uv + vec2(n * 0.012, abs(n2) * 0.020) * amount * pulse
                  + noiseW * 0.5;
    }
    if (kind == 4 || kind == 6) {
        float rise = (kind == 6) ? 1.35 : 0.85;
        float flicker = kind == 6 ? 0.65 + 0.35 * sin(FlowTime * 5.5 + p.y * 11.0) : 1.0;
        return uv + vec2(n * 0.012, abs(n2) * 0.022 * rise) * amount * flicker + noiseW * 0.4;
    }
    float pinch = amount * 0.42 / (dist * 5.5 + 0.12);
    return center + delta * (1.0 - pinch) + noiseW * 0.35;
}

vec3 sampleScene(vec2 uv, vec2 center, float chroma) {
    uv = clamp(uv, vec2(0.002), vec2(0.998));
    vec2 dir = uv - center;
    vec3 color;
    color.r = texture(Sampler0, clamp(uv + dir * 0.012 * chroma, vec2(0.002), vec2(0.998))).r;
    color.g = texture(Sampler0, uv).g;
    color.b = texture(Sampler0, clamp(uv - dir * 0.012 * chroma, vec2(0.002), vec2(0.998))).b;
    return color;
}

void main() {
    int kind = int(VolumeKind + 0.5);
    vec2 uv = gl_FragCoord.xy / max(OutSize, vec2(1.0));
    vec4 tint = vertexColor * ColorModulator;
    if (VolumeMode > 0.5) {
        vec2 center = vec2(0.5, 0.48);
        vec2 warped = warpUV(uv, center, vec3(localPos.xy, FlowTime * 0.1), kind, VolumeStrength);
        vec3 scene = sampleScene(warped, center, VolumeChromatic);
        float veil = VolumeDensity * 0.18;
        fragColor = vec4(mix(scene, scene * tint.rgb, veil), 1.0);
        return;
    }
    vec3 ray = normalize(localPos - CameraPos);
    float acc = 0.0;
    vec3 p = localPos;
    for (int i = 0; i < 10; i++) {
        p += ray * 0.085;
        if (ellipsoid(p) > 0.06) {
            break;
        }
        acc += densityAt(p, kind);
    }
    acc = clamp(acc * 0.22 * VolumeDensity, 0.0, 1.0);
    if (acc < 0.012) {
        discard;
    }
    vec2 center = fieldScreenUV();
    vec2 warped = warpUV(uv, center, localPos, kind, VolumeStrength * (0.45 + acc));
    vec3 scene = sampleScene(warped, center, VolumeChromatic * acc);
    if (kind == 6) {
        // Transparent refractive air with a restrained glow near the hot floor.
        float groundGlow = (1.0 - smoothstep(0.02, 0.32, localPos.y)) * acc;
        fragColor = vec4(scene + vec3(0.22, 0.065, 0.01) * groundGlow,
                         acc * tint.a);
        return;
    }
    vec3 colored = mix(scene, scene * mix(vec3(1.0), tint.rgb, 0.65) + tint.rgb * 0.12, acc * 0.55);
    fragColor = vec4(colored, acc * tint.a);
}
