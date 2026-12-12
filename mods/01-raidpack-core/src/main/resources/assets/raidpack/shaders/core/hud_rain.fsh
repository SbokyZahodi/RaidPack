#version 150

uniform sampler2D Sampler0;
uniform vec2 OutSize;
uniform float EffectTime;
uniform float LastRainTime;
uniform float Wetness;
uniform float Strength;
out vec4 fragColor;

struct WaterSurface {
    vec2 slope;
    float height;
    float coverage;
    float radius;
};

vec3 hash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    q += dot(q, q.yxz + 33.33);
    return fract((q.xxy + q.yzz) * q.zyx);
}

WaterSurface drySurface() {
    return WaterSurface(vec2(0.0), 0.0, 0.0, 0.0);
}

// A smooth maximum joins touching beads and the head of a rivulet into one lens.
void mergeSurface(inout WaterSurface water, WaterSurface bead) {
    if (bead.coverage <= 0.0) return;
    if (water.coverage <= 0.0) {
        water = bead;
        return;
    }
    float smoothing = max(0.00001, min(water.radius, bead.radius) * 0.12);
    float blend = clamp(0.5 + 0.5 * (bead.height - water.height) / smoothing, 0.0, 1.0);
    water.slope = mix(water.slope, bead.slope, blend);
    water.height = mix(water.height, bead.height, blend) + smoothing * blend * (1.0 - blend);
    water.radius = mix(water.radius, bead.radius, blend);
    water.coverage = max(water.coverage, bead.coverage);
}

// Evaluate density at the bead's origin, not at each pixel: this cannot cut a bead in half.
float edgeDensity(vec2 center, vec2 aspect) {
    vec2 relative = (center / aspect - 0.5) * vec2(1.0, 1.15);
    return mix(0.10, 1.0, smoothstep(0.15, 0.49, length(relative)));
}

float birthDensity(float choice, float threshold) {
    return 1.0 - smoothstep(threshold - 0.09, threshold, choice);
}

float lifetime(float age, float duration) {
    return smoothstep(0.0, 0.45, age) * (1.0 - smoothstep(duration * 0.65, duration, age));
}

// Pear-shaped flattened dome. Its analytic gradient supplies the water normal;
// no extra framebuffer taps are needed to reconstruct normals or blur the world.
WaterSurface beadSurface(vec2 p, vec2 center, float radius, float stretch, float phase,
                         float irregularity, float visibility) {
    vec2 raw = (p - center) / (radius * vec2(1.0, stretch));
    if (abs(raw.x) > 1.60 || abs(raw.y) > 1.30) return drySurface();
    float wave = raw.y * 3.0 + phase;
    float width = 1.0 + irregularity * (-0.20 * raw.y + 0.075 * sin(wave));
    float widthDerivative = irregularity * (-0.20 + 0.225 * cos(wave));
    float skew = irregularity * 0.065 * sin(raw.y * 4.0 + phase);
    float skewDerivative = irregularity * 0.26 * cos(raw.y * 4.0 + phase);
    vec2 q = vec2((raw.x - skew) / width, raw.y);
    float r2 = dot(q, q);
    // Analytic antialiasing in physical pixels, also for subpixel microdroplets.
    float aa = min(0.45, 1.5 / (OutSize.y * radius));
    float coverage = (1.0 - smoothstep(1.0 - aa, 1.0 + aa, r2)) * visibility;
    if (coverage <= 0.0) return drySurface();
    float dome = sqrt(max(0.025, 1.0 - r2));
    vec2 gradient = vec2(q.x / width,
            (q.y - q.x * (skewDerivative + q.x * widthDerivative) / width) / stretch);
    // A flattened water bead, rather than a glass sphere or embossed grey oval.
    return WaterSurface(gradient * (0.48 / dome),
            radius * 0.48 * sqrt(max(0.0, 1.0 - r2)), coverage, radius);
}

void slidingBeads(inout WaterSurface water, vec2 p, vec2 aspect) {
    const float grid = 9.0;
    vec2 cell = floor(p * grid);
    for (int y = -1; y <= 1; ++y) {
        for (int x = -1; x <= 1; ++x) {
            vec2 id = cell + vec2(float(x), float(y));
            vec3 random = hash(id + 7.19);
            if (random.z > Wetness * 0.90) continue;
            float duration = mix(9.0, 17.0, random.y);
            float shiftedTime = EffectTime + random.x * duration;
            float cycle = floor(shiftedTime / duration);
            float age = shiftedTime - cycle * duration;
            float born = cycle * duration - random.x * duration;
            if (born < 0.0 || born > LastRainTime) continue;
            vec3 variation = hash(id + cycle * 17.31 + 13.72);
            vec2 origin = (id + 0.25 + variation.xy * 0.50) / grid;
            float progress = age / duration;
            vec2 center = origin - vec2(0.0, progress * progress * 0.72 / grid);
            float radius = mix(0.075, 0.225, variation.z * variation.z) / grid;
            // Reject most pixels before shape, neighbour beads and lighting calculations.
            if (abs(p.x - center.x) > radius * 1.8 || abs(p.y - center.y) > radius * 2.1) continue;
            float density = birthDensity(random.z, Wetness * 0.85 * edgeDensity(origin, aspect));
            float visible = density * lifetime(age, duration);
            if (visible <= 0.0) continue;
            float phase = variation.x * 6.28318;
            mergeSurface(water, beadSurface(p, center, radius, 1.12 + variation.y * 0.38,
                    phase, 1.0, visible));
            // Attached lobes merge into an irregular larger drop, with small satellite beads.
            if (variation.z > 0.50) {
                mergeSurface(water, beadSurface(p, center + radius * vec2(0.72, -0.40),
                        radius * 0.48, 1.05, phase + 2.0, 0.55, visible));
            }
            if (variation.y > 0.55) {
                mergeSurface(water, beadSurface(p, center + radius * vec2(-1.22, 0.87),
                        radius * 0.19, 1.0, phase, 0.0, visible * 0.8));
            }
        }
    }
}

// Pinned beads stay within their cells, so these two layers need no 3x3 search.
void pinnedBeads(inout WaterSurface water, vec2 p, vec2 aspect, float grid, float seed, bool micro) {
    vec2 id = floor(p * grid);
    vec3 random = hash(id + seed);
    if (random.z > Wetness * 0.95) return;
    float duration = mix(7.0, 15.0, random.y);
    float shiftedTime = EffectTime + random.x * duration;
    float cycle = floor(shiftedTime / duration);
    float age = shiftedTime - cycle * duration;
    float born = cycle * duration - random.x * duration;
    if (born < 0.0 || born > LastRainTime) return;
    vec3 variation = hash(id + cycle * 23.17 + seed);
    vec2 center = (id + 0.27 + variation.xy * 0.46) / grid;
    float radius = mix(micro ? 0.032 : 0.040, micro ? 0.105 : 0.145,
            variation.z * variation.z) / grid;
    if (abs(p.x - center.x) > radius * 1.8 || abs(p.y - center.y) > radius * 1.8) return;
    // Coarse patch variation breaks the impression of a uniform screen-wide rain texture.
    float patch = mix(0.65, 1.0, hash(floor(center * 4.0) + seed).x);
    float density = birthDensity(random.z, Wetness * 0.90 * edgeDensity(center, aspect) * patch);
    float visible = density * lifetime(age, duration);
    if (visible <= 0.0) return;
    mergeSurface(water, beadSurface(p, center, radius, 1.0 + variation.x * 0.22,
            variation.y * 6.28318, micro ? 0.0 : 0.65, visible));
    if (!micro && variation.z > 0.7) {
        mergeSurface(water, beadSurface(p, center + radius * vec2(-1.15, -0.60),
                radius * 0.22, 1.0, 0.0, 0.0, visible * 0.75));
    }
}

void rivulets(inout WaterSurface water, vec2 p, vec2 aspect) {
    const float columns = 5.0;
    float cell = floor(p.x * columns);
    for (int neighbour = -1; neighbour <= 1; ++neighbour) {
        float id = cell + float(neighbour);
        vec3 random = hash(vec2(id, 83.71));
        if (random.z > Wetness * 0.48) continue;
        float duration = mix(16.0, 25.0, random.y);
        float shiftedTime = EffectTime + random.x * duration;
        float cycle = floor(shiftedTime / duration);
        float age = shiftedTime - cycle * duration;
        float born = cycle * duration - random.x * duration;
        if (born < 0.0 || born > LastRainTime) continue;
        vec3 variation = hash(vec2(id + cycle * 11.13, 62.43));
        float baseX = (id + 0.18 + variation.x * 0.64) / columns;
        if (abs(p.x - baseX) > 0.032) continue;
        vec2 origin = vec2(baseX, mix(0.65, 1.10, variation.y));
        float visible = birthDensity(random.z, Wetness * 0.45 * edgeDensity(origin, aspect))
                * lifetime(age, duration);
        if (visible <= 0.0) continue;
        float progress = age / duration;
        float headY = origin.y - 1.12 * pow(progress, 1.35);
        float trailLength = mix(0.10, 0.38, variation.z) * smoothstep(0.0, 0.30, progress);
        float phase = variation.z * 6.28318;
        float headWave = (headY - origin.y) * 24.0 + phase;
        float headX = baseX + 0.0035 * sin(headWave) + 0.0014 * sin(headWave * 2.17 + 1.2);
        float headRadius = mix(0.009, 0.019, variation.z);
        mergeSurface(water, beadSurface(p, vec2(headX, headY), headRadius, 1.32,
                phase, 1.0, visible));
        float behind = p.y - headY;
        if (behind < 0.0 || behind > trailLength || trailLength < 0.0001) continue;
        float wave = (p.y - origin.y) * 24.0 + phase;
        float pathX = baseX + 0.0035 * sin(wave) + 0.0014 * sin(wave * 2.17 + 1.2);
        float pathDerivative = 0.084 * cos(wave) + 0.072912 * cos(wave * 2.17 + 1.2);
        float t = behind / trailLength;
        float taper = 1.0 - smoothstep(0.60, 1.0, t);
        float width = mix(0.0011, 0.0028, variation.x) * (0.60 + 0.40 * sin(wave * 1.37))
                * mix(0.25, 1.0, taper);
        float q = (p.x - pathX) / width;
        float aa = min(0.7, 1.2 / (OutSize.y * width));
        float coverage = (1.0 - smoothstep(1.0 - aa, 1.0 + aa, abs(q))) * visible * taper;
        if (coverage <= 0.0) continue;
        float dome = sqrt(max(0.025, 1.0 - q * q));
        vec2 slope = vec2(q, -q * pathDerivative) * (0.38 / dome);
        mergeSurface(water, WaterSurface(slope,
                width * 0.38 * sqrt(max(0.0, 1.0 - q * q)), coverage, width));
    }
}

void main() {
    // Bottom-left framebuffer coordinates preserve the captured world's orientation.
    vec2 uv = gl_FragCoord.xy / OutSize;
    vec2 aspect = vec2(OutSize.x / OutSize.y, 1.0);
    vec2 p = uv * aspect;
    WaterSurface water = drySurface();
    slidingBeads(water, p, aspect);
    pinnedBeads(water, p, aspect, 21.0, 41.73, false);
    pinnedBeads(water, p, aspect, 57.0, 93.12, true);
    rivulets(water, p, aspect);

    vec3 original = texture(Sampler0, uv).rgb;
    if (water.coverage <= 0.0) {
        fragColor = vec4(original, 1.0);
        return;
    }
    float aimDistance = length((uv - 0.5) * aspect);
    float aimFade = mix(0.20, 1.0, smoothstep(0.045, 0.23, aimDistance));
    float amount = clamp(water.coverage * sqrt(Wetness) * Strength * aimFade, 0.0, 1.0);
    vec3 normal = normalize(vec3(water.slope, 1.0));
    // Snell's law for air -> water (IOR 1.333). Refraction scales with each bead, not a fixed oval offset.
    vec3 ray = refract(vec3(0.0, 0.0, -1.0), normal, 0.75019);
    vec2 offset = ray.xy * water.radius * 2.6 * Strength / aspect;
    vec2 inset = 0.5 / OutSize;
    vec3 refracted = texture(Sampler0, clamp(uv + offset, inset, 1.0 - inset)).rgb;

    // Restrained overcast reflections: a soft lobe, a small bright glint and a directional rim.
    // Reflections scale with scene luminance so night rain does not become a glowing white pattern.
    vec3 halfVector = normalize(normalize(vec3(-0.45, 0.70, 0.35)) + vec3(0.0, 0.0, 1.0));
    float specular = max(dot(normal, halfVector), 0.0);
    float fresnel = pow(1.0 - normal.z, 2.0);
    float lightSide = dot(normal.xy, normalize(vec2(-0.45, 0.70)));
    float brightRim = fresnel * pow(max(lightSide, 0.0), 3.0);
    float darkRim = fresnel * max(-lightSide, 0.0);
    float glint = 0.10 * pow(specular, 20.0) + 0.30 * pow(specular, 90.0) + 0.22 * brightRim;
    float luminance = dot(original, vec3(0.2126, 0.7152, 0.0722));
    float illumination = smoothstep(0.015, 0.45, luminance);
    vec3 waterColor = refracted * (1.0 - darkRim * 0.35)
            + vec3(glint * illumination);
    fragColor = vec4(mix(original, waterColor, amount), 1.0);
}
