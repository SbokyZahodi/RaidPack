#version 150

uniform sampler2D Sampler0;
uniform vec2 OutSize;
uniform float EffectTime;
// x = bio, y = thermal, z = radiation, w = psi (total visual intensity including field contact).
uniform vec4 Contamination;
// x = bio, y = thermal, z = radiation, w = psi (actual internal bodily dose, scaled by config).
uniform vec4 BodyDose;
// x = overall sickness (0..1), y = lub-dub heartbeat pulse (0..1),
// z = cough/groan spasm (0..1), w = drug toxicity distress (0..1).
uniform vec4 Physiology;

out vec4 fragColor;

// --- Hash & organic noise helpers ---

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 hash32(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    q += dot(q, q.yxz + 33.33);
    return fract((q.xxy + q.yzz) * q.zyx);
}

float vnoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm2(vec2 p) {
    float v = 0.0;
    v += 0.62 * vnoise(p);
    p = mat2(1.6, -1.2, 1.2, 1.6) * p + vec2(13.7, 7.1);
    v += 0.38 * vnoise(p);
    return v;
}

float ridged2(vec2 p) {
    float a = 1.0 - abs(vnoise(p) * 2.0 - 1.0);
    p = mat2(1.7, -1.1, 1.1, 1.7) * p + vec2(5.3, 19.4);
    float b = 1.0 - abs(vnoise(p) * 2.0 - 1.0);
    return pow(clamp(a * 0.62 + b * 0.38, 0.0001, 1.0), 2.6);
}

vec3 sampleClamped(vec2 uv) {
    vec2 halfPixel = 0.5 / OutSize;
    return texture(Sampler0, clamp(uv, halfPixel, 1.0 - halfPixel)).rgb;
}

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

// --- Bio: refracting viscous acidic droplets & slow drips on the periphery ---

struct BioLens {
    vec2 slope;
    float coverage;
    float radius;
    float tint;
};

BioLens evaluateBioDroplets(vec2 p, vec2 aspect, float strength) {
    BioLens lens = BioLens(vec2(0.0), 0.0, 0.0, 0.0);
    vec2 rel = (p / aspect - 0.5) * vec2(1.0, 1.12);
    float radial = length(rel);
    float edgeDensity = smoothstep(0.24, 0.62, radial);
    if (edgeDensity <= 0.001) return lens;

    // Layer 1: slowly sliding viscous acidic drops (checks only 3 vertical neighbors).
    const float grid = 8.0;
    vec2 cell = floor(p * grid);
    for (int dy = -1; dy <= 1; ++dy) {
        vec2 id = cell + vec2(0.0, float(dy));
        vec3 rnd = hash32(id + vec2(11.3, 47.9));
        float threshold = min(0.95, (0.28 + strength * 0.62) * edgeDensity);
        if (rnd.z > threshold) continue;

        float dur = mix(10.0, 19.0, rnd.y);
        float shifted = EffectTime + rnd.x * dur;
        float cycle = floor(shifted / dur);
        float age = shifted - cycle * dur;
        float prog = age / dur;
        float life = smoothstep(0.0, 0.14, prog) * (1.0 - smoothstep(0.72, 1.0, prog));
        if (life <= 0.001) continue;

        vec3 var = hash32(id + cycle * 19.13 + vec2(3.7, 29.1));
        vec2 origin = (id + vec2(0.22 + var.x * 0.56, 0.30 + var.y * 0.45)) / grid;
        float slide = pow(max(0.0001, prog), 1.55) * 0.68 / grid;
        vec2 center = origin - vec2(sin(prog * 6.0 + var.x * 6.28318) * 0.0025, slide);
        float radius = mix(0.075, 0.215, var.z * var.z) / grid;

        vec2 raw = (p - center) / (radius * vec2(1.0, 1.28 + var.y * 0.32));
        if (abs(raw.x) <= 1.45 && abs(raw.y) <= 1.35) {
            float wobble = 1.0 - 0.18 * raw.y + 0.07 * sin(raw.y * 3.4 + var.x * 6.28318);
            vec2 q = vec2(raw.x / wobble, raw.y);
            float r2 = dot(q, q);
            float aa = clamp(1.6 / max(1.0, OutSize.y * radius), 0.002, 0.45);
            float cov = (1.0 - smoothstep(1.0 - aa, 1.0 + aa, r2)) * life;
            if (cov > lens.coverage) {
                float dome = sqrt(max(0.03, 1.0 - r2));
                lens.slope = q * (0.55 / dome);
                lens.coverage = cov;
                lens.radius = radius;
                lens.tint = 0.72 + 0.28 * var.z;
            }
        }

        // Thin viscous residue trail above the sliding drop.
        float behind = p.y - center.y;
        float trailLen = slide * 0.82;
        if (behind > 0.0 && behind < trailLen && trailLen > 0.001) {
            float t = behind / trailLen;
            float tw = radius * mix(0.32, 0.08, t);
            float qx = (p.x - center.x) / max(0.0005, tw);
            if (abs(qx) < 1.25) {
                float aa = clamp(1.4 / max(1.0, OutSize.y * tw), 0.002, 0.65);
                float tCov = (1.0 - smoothstep(1.0 - aa, 1.0 + aa, abs(qx))) * life * (1.0 - t) * 0.65;
                if (tCov > lens.coverage) {
                    float dome = sqrt(max(0.04, 1.0 - qx * qx));
                    lens.slope = vec2(qx * (0.36 / dome), 0.0);
                    lens.coverage = tCov;
                    lens.radius = tw;
                    lens.tint = 0.55;
                }
            }
        }
    }

    // Layer 2: fine peripheral condensation beads (single cell lookup).
    const float microGrid = 23.0;
    vec2 mid = floor(p * microGrid);
    vec3 mrnd = hash32(mid + vec2(71.4, 17.2));
    if (mrnd.z < min(0.92, (0.22 + strength * 0.65) * edgeDensity)) {
        float mdur = mix(7.0, 14.0, mrnd.y);
        float mshift = EffectTime + mrnd.x * mdur;
        float mcyc = floor(mshift / mdur);
        float mprog = fract(mshift / mdur);
        float mlife = smoothstep(0.0, 0.16, mprog) * (1.0 - smoothstep(0.68, 1.0, mprog));
        vec3 mvar = hash32(mid + mcyc * 23.7 + vec2(9.1, 61.3));
        vec2 mcenter = (mid + 0.25 + mvar.xy * 0.50) / microGrid;
        float mrad = mix(0.045, 0.145, mvar.z * mvar.z) / microGrid;
        vec2 mq = (p - mcenter) / (mrad * vec2(1.0, 1.15));
        float mr2 = dot(mq, mq);
        float maa = clamp(1.5 / max(1.0, OutSize.y * mrad), 0.002, 0.50);
        float mcov = (1.0 - smoothstep(1.0 - maa, 1.0 + maa, mr2)) * mlife * 0.85;
        if (mcov > lens.coverage) {
            float mdome = sqrt(max(0.04, 1.0 - mr2));
            lens.slope = mq * (0.46 / mdome);
            lens.coverage = mcov;
            lens.radius = mrad;
            lens.tint = 0.60;
        }
    }
    return lens;
}

// --- Bio: airborne peripheral spore motes ---

float bioSpores(vec2 p, float radial, float strength) {
    float mask = smoothstep(0.28, 0.72, radial);
    if (mask <= 0.001) return 0.0;
    vec2 drift = vec2(-EffectTime * 0.025, EffectTime * 0.048);
    vec2 g = (p + drift) * 14.0;
    vec2 cell = floor(g);
    vec3 r = hash32(cell + vec2(31.7, 83.2));
    if (r.z > 0.25 + strength * 0.45) return 0.0;
    vec2 pos = 0.22 + 0.56 * r.xy + 0.10 * vec2(sin(EffectTime * 1.4 + r.x * 6.28318),
                                                 cos(EffectTime * 1.1 + r.y * 6.28318));
    float d = length(fract(g) - pos);
    float sz = mix(0.035, 0.095, r.x);
    float glow = (1.0 - smoothstep(sz * 0.2, sz, d));
    float twinkle = 0.55 + 0.45 * sin(EffectTime * (2.2 + r.y * 3.0) + r.z * 6.28318);
    return glow * twinkle * mask * min(1.0, strength);
}

// --- Thermal: sparse, slow, drifting embers near outer edges ---

float thermalEmbers(vec2 p, float radial, float strength) {
    float mask = smoothstep(0.36, 0.82, radial);
    if (mask <= 0.001) return 0.0;
    // Sparse coarse grid with per-cell lifetimes and slow buoyant meandering drift.
    const float grid = 8.5;
    vec2 drift = vec2(0.0, -EffectTime * 0.055);
    vec2 g = (p + drift) * grid;
    vec2 cell = floor(g);
    vec3 r = hash32(cell + vec2(97.1, 41.3));
    if (r.z > 0.07 + min(1.0, strength) * 0.16) return 0.0;

    float lifePeriod = mix(4.2, 7.8, r.y);
    float age = fract((EffectTime + r.x * 23.0) / lifePeriod);
    float life = smoothstep(0.0, 0.22, age) * (1.0 - smoothstep(0.65, 1.0, age));
    if (life <= 0.001) return 0.0;

    float swayX = sin(EffectTime * (1.1 + r.x * 0.9) + r.z * 6.28318) * 0.14
            + sin(EffectTime * 2.3 + r.y * 6.28318) * 0.04;
    float bobY = sin(EffectTime * (1.4 + r.y * 0.8) + r.x * 6.28318) * 0.06;
    vec2 pos = clamp(vec2(0.24 + 0.52 * r.x + swayX, 0.24 + 0.52 * r.y + bobY), vec2(0.10), vec2(0.90));
    vec2 diff = (fract(g) - pos) * vec2(1.05, 0.92);
    float d = length(diff);
    float sz = mix(0.022, 0.048, r.y);
    float core = 1.0 - smoothstep(sz * 0.22, sz, d);
    float halo = (1.0 - smoothstep(sz * 0.5, sz * 2.4, d)) * 0.35;
    float glowPulse = 0.62 + 0.38 * sin(EffectTime * (2.6 + r.x * 2.8) + r.z * 19.0);
    return (core + halo) * life * glowPulse * mask * min(1.0, strength);
}

// --- Radiation: multi-scale scintillation flecks & gamma hot-pixels ---

vec2 radiationScintillation(vec2 uv, vec2 aspect, float radial, float strength, float radDose) {
    // Returns vec2(brightFleck, fineSnow).
    float scale1080 = max(0.75, OutSize.y / 1080.0);

    // Layer A: crisp intermittent white/cyan gamma strikes (45..135 ms).
    vec2 gridA = uv * aspect * 13.5;
    vec2 cellA = floor(gridA);
    float seedA = hash12(cellA + 19.7);
    float periodA = mix(0.75, 1.75, seedA);
    float clockA = (EffectTime + seedA * 17.0) / periodA;
    float cycleA = floor(clockA);
    float phaseA = fract(clockA) * periodA;
    vec2 keyA = cellA + vec2(cycleA * 37.0, cycleA * 11.0);
    vec2 posA = 0.16 + 0.68 * vec2(hash12(keyA), hash12(keyA + 83.2));
    vec2 offA = (fract(gridA) - posA) * OutSize.y / 13.5;
    float radiusA = mix(0.85, 2.05, hash12(keyA + 7.3)) * scale1080;
    float dA = length(offA);
    float fleck = 0.0;
    if (dA <= radiusA + 2.6 * scale1080) {
        float durA = mix(0.045, 0.135, hash12(keyA + 29.1));
        float pulseA = smoothstep(0.0, 0.010, phaseA) * (1.0 - smoothstep(durA * 0.42, durA, phaseA));
        float densityA = step(hash12(keyA + 51.2), min(0.90, 0.18 + strength * 0.52));
        float centerClear = mix(0.22 + radDose * 0.16, 1.0, smoothstep(0.16, 0.56, radial));
        float coreA = 1.0 - smoothstep(radiusA * 0.30, radiusA + 0.65, dA);
        float glowA = (1.0 - smoothstep(radiusA, radiusA + 2.5 * scale1080, dA)) * 0.22;
        fleck = clamp((coreA + glowA) * pulseA * densityA * centerClear * min(1.0, strength * 1.9), 0.0, 0.92);
    }

    // Layer B: sparse fine scintillation specks concentrated near periphery (never a full-screen snowstorm).
    float snowFrame = floor(EffectTime * 18.0);
    vec2 pixelCell = floor(gl_FragCoord.xy / max(1.0, scale1080 * 1.8));
    float snowHash = hash12(pixelCell + vec2(snowFrame * 13.7, snowFrame * 29.3));
    float snowThreshold = 0.9990 - clamp(strength * 0.0014 + radDose * 0.0022, 0.0, 0.0036);
    float snowEdge = mix(0.10 + radDose * 0.12, 1.0, smoothstep(0.24, 0.72, radial));
    float snow = smoothstep(snowThreshold, 1.0, snowHash) * snowEdge * min(1.0, strength * 1.2);

    return vec2(fleck, snow);
}

void main() {
    vec2 uv = gl_FragCoord.xy / OutSize;
    vec2 aspect = vec2(OutSize.x / max(1.0, OutSize.y), 1.0);
    vec2 p = uv * aspect;
    vec2 centered = (uv - 0.5) * aspect;
    float radial = length(centered);
    vec2 radialDir = radial > 0.0001 ? centered / radial : vec2(0.0);
    float scale1080 = max(0.5, OutSize.y / 1080.0);

    vec4 exposure = clamp(Contamination, vec4(0.0), vec4(1.5));
    vec4 dose = clamp(BodyDose, vec4(0.0), vec4(1.5));
    float bio = exposure.x;
    float therm = exposure.y;
    float rad = exposure.z;
    float psi = exposure.w;

    float bioDose = min(1.0, dose.x);
    float thermDose = min(1.0, dose.y);
    float radDose = min(1.0, dose.z);
    float psiDose = min(1.0, dose.w);

    float sick = clamp(Physiology.x, 0.0, 1.0);
    float pulse = clamp(Physiology.y, 0.0, 1.0);
    float spasm = clamp(Physiology.z, 0.0, 1.0);
    float tox = clamp(Physiology.w, 0.0, 1.0);

    // Organic peripheral masks — keep central aiming zone readable even at critical levels.
    float periphWide = smoothstep(0.16, 0.86, radial);
    float periphTight = smoothstep(0.32, 0.90, radial);
    float aimProtect = smoothstep(0.08, 0.34, radial);

    // Slow physiological nausea / focus-loss wave when seriously ill.
    float nauseaWave = (0.5 + 0.5 * sin(EffectTime * 1.35 + 0.8 * sin(EffectTime * 0.57)))
            * smoothstep(0.30, 0.95, sick);

    // --- 1. Unified geometric UV warp (heat mirage, psi ripples, sickness swim) ---
    vec2 sceneUV = uv;

    if (therm > 0.001) {
        // Broad, liquid rising heat-haze mirage so the air visibly swims across the view.
        float thermPower = min(1.35, therm) * (0.72 + 0.48 * thermDose);
        float heatReach = mix(0.32 + 0.68 * periphWide, 0.52 + 0.48 * periphWide, thermDose);
        // Stronger convective shimmer rising from below, softly swimming across mid-screen too.
        float lowerBias = mix(1.18, 0.85, uv.y);
        vec2 plumeCoord = vec2(p.x * 3.4, p.y * 2.6 - EffectTime * 0.72);
        float plumeA = fbm2(plumeCoord);
        float plumeB = fbm2(vec2(p.x * 5.8 + plumeA * 1.4, p.y * 4.5 - EffectTime * 1.18) + vec2(9.2, 3.7));
        // Smooth liquid wave + delicate secondary rising ripple (no jittery high-freq buzz).
        float waveX = (plumeA - 0.5) * 6.8 + sin(p.y * 13.0 - EffectTime * 2.5 + plumeB * 4.2) * 2.6;
        float waveY = (plumeB - 0.5) * 5.2 + cos(p.x * 9.5 + p.y * 8.0 - EffectTime * 2.0 + plumeA * 3.4) * 1.8;
        vec2 miragePx = vec2(waveX, waveY) * heatReach * lowerBias * thermPower;
        sceneUV += miragePx * scale1080 / OutSize;
    }

    if (psi > 0.001) {
        // Concentric mental reality-warp ripple + occasional horizontal slice tear.
        float ripple = sin(radial * 24.0 - EffectTime * 3.4) * periphWide;
        vec2 warpPx = radialDir * ripple * (3.6 * min(1.3, psi) + 2.4 * psiDose);
        // Brief unpredictable horizontal signal tear at moderate/high PSI.
        float tearRaw = max(0.0, sin(EffectTime * 2.3 + sin(EffectTime * 5.7)));
        float tear2 = tearRaw * tearRaw;
        float tear4 = tear2 * tear2;
        float tearGate = tear4 * tear4 * tear4 * tear2;
        float tearMask = smoothstep(0.25, 0.75, psi) * tearGate;
        if (tearMask > 0.005) {
            float band = floor(uv.y * 36.0);
            float sliceRnd = hash12(vec2(band, floor(EffectTime * 18.0))) - 0.5;
            warpPx.x += sliceRnd * 14.0 * tearMask * step(0.32, abs(sliceRnd));
        }
        sceneUV += warpPx * scale1080 / OutSize;
    }

    if (sick > 0.18 || spasm > 0.01 || tox > 0.10) {
        // Subtle dizzy breathing swim when character is genuinely sick or coughing.
        float swimPower = smoothstep(0.18, 1.0, sick) * (0.55 + 0.45 * nauseaWave)
                + spasm * 0.65 + tox * 0.45;
        vec2 swimPx = vec2(sin(uv.y * 7.5 + EffectTime * 2.1),
                           cos(uv.x * 6.5 - EffectTime * 1.7))
                * swimPower * (1.8 + 1.4 * periphWide);
        // Gentle radial breath pull during heartbeat / spasm.
        float radialPull = (pulse * 0.0055 * sick + spasm * 0.009) * radial;
        sceneUV += swimPx * scale1080 / OutSize - radialDir * radialPull / aspect;
    }

    // --- 2. Unified adaptive blur + chromatic aberration + double-vision sampling ---
    float blurPx = 0.0;
    // Peripheral eye-strain & nausea defocus from actual bodily sickness.
    blurPx += smoothstep(0.15, 1.0, sick) * mix(0.25, 4.6, periphWide) * (0.65 + 0.55 * nauseaWave);
    blurPx += pulse * sick * 1.35 * periphWide;
    blurPx += spasm * mix(1.3, 4.8, periphWide);
    blurPx += tox * mix(0.4, 3.2, periphWide);
    // Channel-specific optical softness.
    blurPx += bio * periphTight * (1.4 + 1.6 * bioDose);
    blurPx += therm * periphWide * (1.2 + 1.8 * thermDose);
    blurPx += rad * periphTight * (0.7 + 1.2 * radDose);
    blurPx += psi * periphWide * (1.6 + 2.2 * psiDose);
    blurPx = min(blurPx, 7.5);

    float chromaPx = 0.0;
    chromaPx += psi * (2.8 + 4.8 * psiDose) * mix(0.25, 1.0, periphWide)
            * (0.85 + 0.30 * sin(EffectTime * 4.6));
    chromaPx += rad * (0.9 + 2.4 * radDose) * periphWide;
    chromaPx += bio * (0.6 + 1.6 * bioDose) * periphTight;
    chromaPx += smoothstep(0.30, 1.0, sick) * 1.8 * periphWide;
    chromaPx += spasm * (2.4 * aimProtect + 0.6);
    chromaPx = min(chromaPx, 9.5);

    vec3 color = sampleClamped(sceneUV);
    vec3 bloomAccum = color;

    if (blurPx > 0.30 || chromaPx > 0.30) {
        // 6-tap rotated ring blur with chromatic split folded in — smooth and GPU-cheap.
        float blurR = blurPx * scale1080;
        vec3 acc = color * 0.28;
        float angle0 = hash12(floor(gl_FragCoord.xy)) * 0.65; // Breaks ring banding cleanly.
        for (int i = 0; i < 6; ++i) {
            float a = angle0 + float(i) * 1.0471975;
            vec2 off = vec2(cos(a), sin(a)) * blurR / OutSize;
            acc += sampleClamped(sceneUV + off) * 0.12;
        }
        bloomAccum = acc;
        color = mix(color, acc, smoothstep(0.30, 1.35, blurPx));

        if (chromaPx > 0.30) {
            vec2 chromaDir = mix(radialDir,
                    vec2(cos(EffectTime * 1.9), sin(EffectTime * 1.3)),
                    clamp(psi * 0.55 + spasm * 0.35, 0.0, 0.7));
            vec2 chromaOff = chromaDir * chromaPx * scale1080 / OutSize;
            float chromaMix = clamp(0.45 + 0.45 * min(1.0, chromaPx / 5.0), 0.0, 0.90);
            color.r = mix(color.r, sampleClamped(sceneUV + chromaOff).r, chromaMix);
            color.b = mix(color.b, sampleClamped(sceneUV - chromaOff).b, chromaMix);
        }
    }

    // Hallucinatory PSI double-vision & severe sickness/spasm vision split.
    float psiGhost = smoothstep(0.12, 1.0, psi) * (0.55 + 0.45 * psiDose);
    float sickGhost = smoothstep(0.46, 1.0, sick) * (0.45 + 0.55 * nauseaWave)
            + spasm * 0.55 + tox * 0.38;
    if (psiGhost > 0.01) {
        float sep = (5.5 + 11.5 * psiGhost) * scale1080;
        vec2 dirA = vec2(cos(EffectTime * 1.15), sin(EffectTime * 0.82) * 0.45);
        vec2 offA = dirA * sep / OutSize;
        vec3 echoA = sampleClamped(sceneUV + offA) * vec3(0.86, 0.72, 1.18);
        vec3 echoB = sampleClamped(sceneUV - offA * 0.85) * vec3(0.70, 0.92, 1.16);
        float ghostMix = clamp(psiGhost * mix(0.18, 0.46, periphWide), 0.0, 0.48);
        color = mix(color, (echoA + echoB) * 0.5, ghostMix);
    } else if (sickGhost > 0.02) {
        float sep = (3.5 + 6.5 * min(1.0, sickGhost)) * scale1080;
        vec2 off = vec2(sin(EffectTime * 1.6), cos(EffectTime * 1.1) * 0.35) * sep / OutSize;
        vec3 echo = sampleClamped(sceneUV + off);
        float ghostMix = clamp(sickGhost * mix(0.10, 0.30, periphWide), 0.0, 0.32);
        color = mix(color, echo, ghostMix);
    }

    // --- 3. Bio: refracting acidic droplets, creeping organic veins, spores & bilious grade ---
    if (bio > 0.001) {
        float bioVis = min(1.25, bio);
        // Refracting acidic visor droplets (only taps Sampler0 inside actual droplets).
        BioLens lens = evaluateBioDroplets(p, aspect, bioVis);
        if (lens.coverage > 0.001) {
            vec3 normal = normalize(vec3(lens.slope, 1.0));
            vec3 ray = refract(vec3(0.0, 0.0, -1.0), normal, 0.735);
            vec2 refractOff = ray.xy * lens.radius * 3.1 * min(1.2, bioVis) / aspect;
            vec3 refracted = sampleClamped(sceneUV + refractOff);
            float lum = luma(refracted);
            float omz = max(0.0, 1.0 - normal.z);
            float fresnel = omz * omz;
            vec3 halfVec = normalize(vec3(-0.35, 0.60, 1.0));
            float spec = pow(max(0.0001, dot(normal, halfVec)), 32.0);
            float illum = smoothstep(0.02, 0.45, lum);
            vec3 acidTint = mix(vec3(0.18, 0.28, 0.06), vec3(0.42, 0.56, 0.11), lens.tint);
            vec3 dropColor = mix(refracted, refracted * vec3(0.76, 0.92, 0.54) + acidTint * 0.22,
                    0.46 * lens.tint);
            dropColor += vec3(0.45, 0.62, 0.14) * fresnel * (0.28 + 0.35 * illum);
            dropColor += vec3(0.75, 0.90, 0.45) * spec * (0.14 + 0.38 * illum);
            float dropAlpha = clamp(lens.coverage * min(1.0, bioVis * 1.15) * aimProtect, 0.0, 0.92);
            color = mix(color, dropColor, dropAlpha);
        }

        // Creeping organic cellular/vascular toxic haze around edges.
        vec2 bioWarp = vec2(fbm2(p * 3.2 + vec2(EffectTime * 0.08, -EffectTime * 0.06)),
                            fbm2(p * 3.2 + vec2(-EffectTime * 0.05, EffectTime * 0.09) + 7.4));
        float veins = ridged2(p * 5.8 + bioWarp * 1.6);
        float cloud = fbm2(p * 4.4 - bioWarp * 0.9);
        float bioReach = mix(0.62, 0.34, clamp(bioVis * 0.55 + bioDose * 0.45, 0.0, 1.0));
        float edgeMask = smoothstep(bioReach, 0.94, radial + (cloud - 0.5) * 0.22);
        float breath = 0.90 + 0.10 * sin(EffectTime * 1.35 + cloud * 3.0);
        vec3 toxicDark = vec3(0.06, 0.11, 0.03);
        vec3 toxicCaustic = vec3(0.36, 0.50, 0.09);
        vec3 hazeColor = mix(toxicDark, toxicCaustic, smoothstep(0.35, 0.85, veins) * 0.72 + cloud * 0.25);
        float hazeAmt = clamp(edgeMask * breath * (0.30 * bioVis + 0.34 * bioDose), 0.0, 0.72);
        color = mix(color, hazeColor, hazeAmt);

        // Airborne peripheral spores.
        float spores = bioSpores(p, radial, bioVis);
        if (spores > 0.001) {
            color += vec3(0.46, 0.62, 0.16) * spores * 0.26;
        }

        // Sickly bilious color grading driven primarily by internal bio dose.
        float bioGrade = clamp(bioDose * 0.72 + bioVis * 0.14, 0.0, 0.78);
        float gLum = luma(color);
        vec3 sickOlive = mix(vec3(gLum), color, 1.0 - bioGrade * 0.42) * vec3(0.90, 0.98, 0.72);
        color = mix(color, sickOlive, bioGrade * 0.68);
    }

    // --- 4. Thermal: blistering heat corona, scorched bloom, embers & parched grading ---
    if (therm > 0.001) {
        float thermVis = min(1.25, therm);
        // Scorched furnace overexposure bloom on bright highlights.
        float bright = smoothstep(0.48, 0.98, luma(bloomAccum));
        float bloomPower = (0.14 * thermVis + 0.30 * thermDose) * (0.45 + 0.55 * periphWide);
        color += vec3(1.0, 0.66, 0.24) * bright * bloomPower;

        // Parched, warm amber grading without crushing dark night shadows.
        float thermGrade = clamp(thermDose * 0.65 + thermVis * 0.16, 0.0, 0.75);
        float tLum = luma(color);
        vec3 baked = mix(vec3(tLum), color, 1.0 - thermGrade * 0.26);
        baked *= mix(vec3(1.0), vec3(1.14, 0.90, 0.70), thermGrade * 0.74);
        color = mix(color, baked, thermGrade * 0.62);

        // Wavy glowing heat corona & charred crimson-amber periphery.
        float heatNoise = fbm2(vec2(p.x * 4.5, p.y * 3.6 - EffectTime * 0.85));
        float heatReach = mix(0.58, 0.30, clamp(thermVis * 0.55 + thermDose * 0.45, 0.0, 1.0));
        float corona = smoothstep(heatReach, 0.92, radial + (heatNoise - 0.5) * 0.24);
        float heatPulse = 0.86 + 0.14 * sin(EffectTime * 2.4 + heatNoise * 4.5);
        vec3 charRim = vec3(0.36, 0.055, 0.012);
        vec3 moltenInner = vec3(0.95, 0.40, 0.055);
        vec3 heatTint = mix(moltenInner, charRim, smoothstep(0.45, 0.90, radial));
        float coronaAmt = clamp(corona * heatPulse * (0.28 * thermVis + 0.34 * thermDose), 0.0, 0.70);
        color = mix(color, heatTint, coronaAmt);
        // Subtle additive hot-air rim sheen.
        color += vec3(0.85, 0.32, 0.04) * corona * heatNoise * thermVis * 0.14;

        // Sparse slow-drifting glowing embers.
        float embers = thermalEmbers(p, radial, thermVis);
        if (embers > 0.001) {
            color += vec3(1.0, 0.64, 0.18) * embers * 0.62;
        }
    }

    // --- 5. Radiation: cold desaturated drain, restrained grain, crisp gamma flecks ---
    if (rad > 0.001) {
        float radVis = min(1.25, rad);
        // Cold lifeless desaturation that preserves dark night visibility (no shadow crush).
        float radGrade = clamp(radDose * 0.78 + radVis * 0.14, 0.0, 0.82);
        float rLum = luma(color);
        float radLight = smoothstep(0.02, 0.24, rLum);
        vec3 bleached = mix(color, vec3(rLum) * vec3(0.93, 0.97, 0.92), radGrade * 0.66);
        // Gentle daylight highlight bleach only; dark shadows remain completely legible.
        bleached += vec3(0.055) * smoothstep(0.50, 0.98, rLum) * radGrade;
        // Subtle eerie exposure micro-shiver at critical radiation.
        float microFlicker = 1.0 + (hash12(vec2(floor(EffectTime * 18.0), 5.1)) - 0.5)
                * 0.045 * smoothstep(0.50, 1.0, radDose);
        color = mix(color, bleached * microFlicker, radGrade * 0.82);

        // Restrained cold desaturated ash edge (stays open and gentle in dark scenes).
        float radNoise = fbm2(p * 3.8 + vec2(EffectTime * 0.12, 0.0));
        float radEdge = smoothstep(mix(0.68, 0.46, radDose), 0.98, radial + (radNoise - 0.5) * 0.14);
        float radVigAmt = radEdge * (0.10 * radVis + 0.20 * radDose) * mix(0.45, 1.0, radLight);
        color = mix(color, vec3(0.07, 0.085, 0.075), radVigAmt);

        // Subtle dosimeter film grain (attenuated in deep night shadows so dark skies stay clean).
        float grainClock = floor(EffectTime * 22.0);
        float grain = hash12(floor(gl_FragCoord.xy / max(1.0, scale1080))
                + vec2(grainClock * 17.3, grainClock * 41.7)) - 0.5;
        float grainAmt = (0.018 * radVis + 0.036 * radDose)
                * mix(0.65, 1.15, periphWide) * mix(0.32, 1.0, radLight);
        color += vec3(grain) * grainAmt;

        // Crisp brief gamma scintillation flecks + sparse edge specks.
        vec2 scint = radiationScintillation(uv, aspect, radial, radVis, radDose);
        color = mix(color, vec3(0.94, 0.97, 1.0), scint.x * 0.85);
        color += vec3(0.84, 0.90, 0.96) * scint.y * 0.40;
    }

    // --- 6. PSI: creeping shadow tendrils, dread indigo grade & mental static ---
    if (psi > 0.001) {
        float psiVis = min(1.25, psi);
        // Oppressive desaturated indigo/bruised-violet dread grading without crushing night shadows.
        float psiGrade = clamp(psiDose * 0.74 + psiVis * 0.22, 0.0, 0.82);
        float pLum = luma(color);
        float psiLight = smoothstep(0.02, 0.24, pLum);
        vec3 dread = mix(color, vec3(pLum) * vec3(0.80, 0.74, 1.02), psiGrade * 0.62);
        color = mix(color, dread, psiGrade * 0.80);

        // Swirling dark shadow tendrils creeping in from the corners of vision.
        float swirl = fbm2(p * 3.6 + vec2(sin(EffectTime * 0.45) * 0.9, cos(EffectTime * 0.38) * 0.9));
        float wisps = ridged2(p * 5.2 + vec2(swirl * 1.8 - EffectTime * 0.25, swirl * 1.5));
        float psiReach = mix(0.62, 0.40, clamp(psiVis * 0.55 + psiDose * 0.45, 0.0, 1.0));
        float tendrilMask = smoothstep(psiReach, 0.95, radial + (swirl - 0.5) * 0.24);
        vec3 shadowCol = mix(vec3(0.05, 0.03, 0.10), vec3(0.26, 0.14, 0.42), wisps * 0.75);
        float tendrilAmt = clamp(tendrilMask * (0.24 * psiVis + 0.28 * psiDose)
                * mix(0.55, 1.0, psiLight), 0.0, 0.56);
        color = mix(color, shadowCol, tendrilAmt);

        // Subtle eerie interference bands + lavender-silver mental static.
        float psiFrame = floor(EffectTime * 24.0);
        float psiNoise = hash12(floor(gl_FragCoord.xy / max(1.0, scale1080))
                + vec2(psiFrame * 23.1, psiFrame * 59.7)) - 0.5;
        float scanBar = sin(uv.y * 160.0 + EffectTime * 11.0) * 0.5 + 0.5;
        color += vec3(0.78, 0.62, 1.0) * psiNoise * (0.020 + 0.042 * psiDose)
                * mix(0.45, 1.1, periphWide) * mix(0.35, 1.0, psiLight);
        color *= 1.0 - scanBar * 0.035 * psiVis * periphWide * mix(0.45, 1.0, psiLight);
    }

    // --- 7. Physiological sickness, heartbeat tunnel vision, cough/groan spasms & toxicity ---
    if (tox > 0.01) {
        // Bilious jaundiced fatigue from heavy drug toxicity.
        float tLum = luma(color);
        vec3 sickly = mix(color, vec3(tLum) * vec3(0.94, 0.90, 0.68), tox * 0.45);
        color = mix(color, sickly, tox * 0.65);
    }

    if (sick > 0.05 || spasm > 0.01) {
        // Overall pallor / life draining from vision as internal sickness escalates.
        float drain = smoothstep(0.14, 1.0, sick) * 0.32 + spasm * 0.12;
        float sLum = luma(color);
        float sceneLight = smoothstep(0.02, 0.26, sLum);
        color = mix(color, vec3(sLum) * vec3(0.93, 0.92, 0.89), clamp(drain, 0.0, 0.45));

        // Organic pulsing heartbeat tunnel vision (stays peripheral and adapts to night scenes).
        float vigNoise = fbm2(p * 3.1 + vec2(EffectTime * 0.15, -EffectTime * 0.11));
        float pulseTighten = pulse * (0.06 + 0.08 * sick) + spasm * 0.10;
        float tunnelInner = mix(0.64, 0.38, clamp(sick * 0.82 + pulseTighten, 0.0, 1.0));
        float tunnel = smoothstep(tunnelInner, 0.98, radial + (vigNoise - 0.5) * 0.12);
        float nightSafe = mix(0.52, 1.0, sceneLight);
        float tunnelDark = clamp(tunnel * (smoothstep(0.14, 1.0, sick) * 0.44
                + pulse * sick * 0.14 + spasm * 0.22) * nightSafe, 0.0, 0.56);

        // Subtle deep bruised blood-rush / capillary warmth at outer periphery on heartbeats & coughs.
        float bloodMask = smoothstep(0.46, 0.96, radial) * (0.55 + 0.45 * ridged2(p * 6.5 + vigNoise));
        float bloodStrength = clamp((smoothstep(0.32, 1.0, sick) * (0.18 + 0.28 * pulse)
                + spasm * 0.32) * bloodMask, 0.0, 0.46);
        vec3 tunnelColor = mix(vec3(0.015, 0.015, 0.018), vec3(0.18, 0.022, 0.024), bloodStrength);
        color = mix(color, tunnelColor, tunnelDark);

        // Gentle consciousness-wavering dimming wave (softened at night so darkness never blinds).
        float blackoutWave = (smoothstep(0.55, 1.0, sick) * nauseaWave * 0.10
                + spasm * 0.08 + pulse * smoothstep(0.65, 1.0, sick) * 0.04) * mix(0.32, 1.0, sceneLight);
        color *= 1.0 - clamp(blackoutWave, 0.0, 0.18);
    }

    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
