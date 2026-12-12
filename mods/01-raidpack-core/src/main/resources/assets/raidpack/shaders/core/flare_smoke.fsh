#version 150

uniform vec4 ColorModulator;
uniform float FlowTime;
uniform float Daylight;
uniform vec4 HazeColor;

in vec4 vertexColor;
in vec2 flowCoord;

out vec4 fragColor;

float hash(vec2 p) {
    p = mod(p, 64.0);
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 p) {
    vec2 cell = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash(cell), hash(cell + vec2(1.0, 0.0)), f.x),
        mix(hash(cell + vec2(0.0, 1.0)), hash(cell + vec2(1.0, 1.0)), f.x),
        f.y
    );
}

float fbm(vec2 p) {
    float v = noise(p) * 0.54;
    v += noise(p * 2.07 + vec2(7.3, -3.1)) * 0.29;
    v += noise(p * 4.19 + vec2(-5.7, 9.2)) * 0.17;
    return v;
}

vec2 rotate2d(vec2 v, float a) {
    float s = sin(a);
    float c = cos(a);
    return vec2(c * v.x - s * v.y, s * v.x + c * v.y);
}

void main() {
    float variant = floor(flowCoord.x * 0.5);
    vec2 uv = vec2(flowCoord.x - variant * 2.0, flowCoord.y);
    vec2 q = uv * 2.0 - 1.0;
    float r2 = dot(q, q);
    if (r2 > 1.04) {
        discard;
    }

    vec4 tint = vertexColor * ColorModulator;

    // Variant 0 renders the hot burning core at the flare canister nozzle.
    if (variant < 0.5) {
        float flicker = 0.86 + 0.14 * sin(FlowTime * 18.849556 + q.x * 3.0)
                             * cos(FlowTime * 12.566371 - q.y * 2.5);
        float turb = fbm(q * 3.2 - vec2(0.0, FlowTime * 1.92));
        float halo = exp(-r2 * 4.6) * (0.72 + 0.28 * turb);
        float core = exp(-r2 * 15.0) * flicker;
        float alpha = clamp((halo * 0.85 + core * 0.65) * tint.a, 0.0, 1.0);
        if (alpha < 0.008) {
            discard;
        }
        vec3 outerCol = vec3(0.96, 0.16, 0.08);
        vec3 innerCol = vec3(1.00, 0.72, 0.42);
        vec3 flameCol = mix(outerCol, innerCol, clamp(core * 1.15, 0.0, 1.0));
        flameCol = mix(flameCol, HazeColor.rgb, clamp(HazeColor.a * 0.85, 0.0, 0.78));
        fragColor = vec4(flameCol, alpha);
        return;
    }

    // Advection rate (64 / 200 = 0.32) wraps cleanly over 1200 seconds (6 * 64).
    // Spin rate (2*PI / 24 = 0.2617994) completes 50 full turns per 1200 seconds.
    float spinDir = mod(variant, 2.0) < 0.5 ? 1.0 : -1.0;
    float spinAngle = spinDir * FlowTime * 0.2617994 + variant * 1.43;
    vec2 rq = rotate2d(q, spinAngle);

    vec2 seedOff = vec2(
        fract(variant * 0.371) * 32.0,
        fract(variant * 0.619) * 32.0
    );
    vec2 p = rq * 2.05 + seedOff;
    vec2 upFlow = vec2(0.0, -FlowTime * 0.32);

    vec2 warp = vec2(
        fbm(p + upFlow) - 0.5,
        fbm(p * 1.13 - upFlow * 0.5 + vec2(5.1, 1.7)) - 0.5
    );
    float billow = fbm(p * 1.22 + warp * 1.55 + upFlow);
    float detail = noise(p * 4.6 + warp * 2.1 - upFlow * 0.5);

    // Directional derivative in screen-up space for soft 3D cloud self-shadowing.
    vec2 rqUp = rotate2d(q + vec2(0.06, 0.18), spinAngle);
    float billowUp = fbm((rqUp * 2.05 + seedOff) * 1.22 + warp * 1.55 + upFlow);
    float relief = clamp((billow - billowUp) * 2.4, -0.45, 0.55);

    float radial = sqrt(r2);
    float eroded = radial + (0.52 - billow) * 0.46 + (0.50 - detail) * 0.14;
    float edge = 1.0 - smoothstep(0.24, 0.96, eroded);
    if (edge < 0.008) {
        discard;
    }

    float body = exp(-r2 * 1.35);
    float density = edge * (0.46 + 0.54 * body) * (0.64 + 0.42 * billow + 0.10 * detail);
    float alpha = clamp(tint.a * density, 0.0, 0.94);
    if (alpha < 0.006) {
        discard;
    }

    // 3D puff shading: deep crimson shadows inside folds, sunlit signal-red upper rims.
    float topLight = clamp(0.46 + q.y * 0.26 + relief * 0.68 + (1.0 - radial) * 0.10, 0.0, 1.0);
    vec3 shadowCol = tint.rgb * vec3(0.44, 0.34, 0.36);
    vec3 litCol = min(vec3(1.0), tint.rgb * 1.18 + vec3(0.11, 0.04, 0.035));
    float dayScale = mix(0.36, 1.0, clamp(Daylight, 0.0, 1.0));
    vec3 smokeRgb = mix(shadowCol, litCol, topLight) * dayScale;

    // Distant aerial perspective dissolves the plume naturally into world fog and rain.
    smokeRgb = mix(smokeRgb, HazeColor.rgb, clamp(HazeColor.a, 0.0, 0.88));
    fragColor = vec4(smokeRgb, alpha);
}
