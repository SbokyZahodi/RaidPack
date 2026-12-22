#version 150

uniform sampler2D SceneDepth;
uniform vec4 ColorModulator;
uniform float FlowTime;
uniform float NightBrightness;
uniform float HazeNear;
uniform float HazeFar;
uniform float HazeDepthReady;
uniform vec2 OutSize;

in vec4 vertexColor;
in vec2 flowCoord;
out vec4 fragColor;

float hash(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise(vec2 p) {
    vec2 cell = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(cell), hash(cell + vec2(1.0, 0.0)), f.x),
               mix(hash(cell + vec2(0.0, 1.0)), hash(cell + vec2(1.0, 1.0)), f.x), f.y);
}

float fbm3(vec2 p) {
    return noise(p) * 0.52
         + noise(p * 2.03 + vec2(17.1, 9.2)) * 0.30
         + noise(p * 4.11 + vec2(-4.7, 12.3)) * 0.18;
}

vec2 rotate(vec2 v, float a) {
    float s = sin(a);
    float c = cos(a);
    return vec2(c * v.x - s * v.y, s * v.x + c * v.y);
}

float linearDepth(float d, float n, float f) {
    float z = d * 2.0 - 1.0;
    return (2.0 * n * f) / (f + n - z * (f - n));
}

void main() {
    float variant = floor(flowCoord.x * 0.5);
    float variantSeed = mod(variant, 997.0);
    vec2 uv = vec2(flowCoord.x - variant * 2.0, flowCoord.y);
    vec2 q = uv * 2.0 - 1.0;
    float r2 = dot(q, q);
    if (r2 >= 1.30) {
        discard;
    }

    float phase = FlowTime * 0.104719755;
    float spinDir = mod(variant, 2.0) < 0.5 ? 1.0 : -1.0;
    float spin = spinDir * phase * 0.28 + variant * 1.17;
    vec2 rq = rotate(q, spin);
    vec2 drift = vec2(sin(phase * 0.72 + variant * 0.61), cos(phase * 0.58 + variant * 1.23)) * 0.72;
    vec2 seed = vec2(variantSeed * 0.731, variantSeed * 0.417);

    // Two-stage domain warp gives each card an irregular, slowly rolling silhouette
    // instead of a clipped ellipse.
    vec2 warp = vec2(
        fbm3(rq * 1.42 + drift + seed) - 0.5,
        fbm3(rq * 1.42 - drift * 0.82 + seed + vec2(4.2, 1.9)) - 0.5
    );
    float billow = fbm3(rq * 1.72 + warp * 1.20 + seed - vec2(0.0, FlowTime * 0.032));
    float detail = noise(rq * 4.35 + warp * 2.25 + seed + vec2(FlowTime * 0.045, -FlowTime * 0.028));

    // Main body plus an off-centre secondary lobe breaks up radial symmetry.
    vec2 lobe = vec2(sin(variant * 2.9 + phase * 0.32),
                     cos(variant * 1.7 - phase * 0.27)) * 0.20;
    float bodyDist = length(q + warp * 0.34 - lobe);
    float body = 1.0 - smoothstep(0.18, 0.90, bodyDist + (0.5 - billow) * 0.42);
    body = smoothstep(0.04, 0.92, body);
    float density = body * (0.62 + 0.38 * billow) * (0.80 + 0.20 * detail);
    float envelope = exp(-r2 * 2.15) * (1.0 - smoothstep(0.92, 1.28, r2));
    float vapor = density * envelope;
    if (vapor < 0.012) {
        discard;
    }

    // Soft spherical volume cue: lit crown and dark underside rather than a flat sprite.
    vec3 n = normalize(vec3(q.x * 0.80, q.y * 0.80,
                            sqrt(max(0.12, 1.0 - r2 * 0.82))));
    vec3 lightDir = normalize(vec3(-0.34, 0.60, 0.72));
    float diffuse = clamp(dot(n, lightDir), 0.0, 1.0);
    float core = smoothstep(0.16, 0.94, density);
    float lit = mix(0.56, 0.93, diffuse) + core * 0.15;
    float rim = pow(1.0 - clamp(n.z, 0.0, 1.0), 2.4) * 0.22;

    vec4 tint = vertexColor * ColorModulator;
    vec3 albedo = tint.rgb * (lit + rim);
    float cool = clamp(1.0 - NightBrightness, 0.0, 1.0) * 0.16;
    albedo = mix(albedo, albedo * vec3(0.86, 0.94, 1.10), cool);

    float opacity = tint.a * vapor;
    float soft = 1.0;
    if (HazeDepthReady > 0.5 && HazeNear > 0.001 && HazeFar > HazeNear) {
        vec2 screenUv = gl_FragCoord.xy / max(OutSize, vec2(1.0));
        float sceneDepth = texture(SceneDepth, screenUv).r;
        float fragLinear = linearDepth(gl_FragCoord.z, HazeNear, HazeFar);
        float sceneLinear = linearDepth(sceneDepth, HazeNear, HazeFar);
        // Fade where a puff meets terrain or solid geometry, like a soft particle.
        soft = clamp((sceneLinear - fragLinear) / 1.15, 0.0, 1.0);
        soft = soft * soft * (3.0 - 2.0 * soft);
        // Dissolve cards that drift right in front of the lens.
        soft *= smoothstep(0.06, 0.85, fragLinear);
    }
    if (soft <= 0.001) {
        discard;
    }
    fragColor = vec4(albedo * NightBrightness, opacity * soft);
}
