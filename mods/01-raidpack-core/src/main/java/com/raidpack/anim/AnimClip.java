package com.raidpack.anim;

import com.raidpack.anim.AnimMath.Quatd;
import com.raidpack.anim.AnimMath.Vec3d;
import com.raidpack.anim.HumanoidSkeleton.SkeletonPose;
import com.raidpack.anim.HumanoidSkeleton.WorldTransforms;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * C1-continuous Cubic Hermite keyframe clip format with per-bone masks, smooth fading,
 * single-fire event markers, and built-in Project Y tactical/NPC clips.
 */
public final class AnimClip {
    public record Key(double t, double pitchDeg, double yawDeg, double rollDeg) {
    }

    public record EventMarker(double t, String name) {
    }

    public record FiredEvent(String name, String clipId, double t) {
    }

    public record Track(int boneIdx, double[] times, double[] rx, double[] ry, double[] rz) {
    }

    public final String id;
    public final double duration;
    public final boolean loop;
    public final boolean additive;
    public final double blendIn;
    public final double blendOut;
    public final double defaultWeight;
    public final float[] mask;
    public final float[] authoredMask;
    public final boolean propRifle;
    public final boolean propAds;
    public final boolean propLooting;
    public final Track[] tracks;
    public final EventMarker[] events;

    private AnimClip(Builder b) {
        this.id = b.id;
        this.duration = Math.max(0.05, b.duration);
        this.loop = b.loop;
        this.additive = b.additive;
        this.blendIn = AnimMath.clamp(b.blendIn, 0.01, 2.0);
        this.blendOut = AnimMath.clamp(b.blendOut, 0.01, 2.0);
        this.defaultWeight = AnimMath.clamp(b.weight, 0.0, 1.0);
        this.mask = b.mask.clone();
        this.propRifle = b.propRifle;
        this.propAds = b.propAds;
        this.propLooting = b.propLooting;

        this.authoredMask = new float[HumanoidSkeleton.BONE_COUNT];
        List<Track> compiled = new ArrayList<>();
        for (Map.Entry<Integer, List<Key>> entry : b.tracks.entrySet()) {
            int boneIdx = entry.getKey();
            List<Key> keys = new ArrayList<>(entry.getValue());
            if (keys.isEmpty() || boneIdx < 0 || boneIdx >= HumanoidSkeleton.BONE_COUNT) {
                continue;
            }
            keys.sort(Comparator.comparingDouble(Key::t));
            int n = keys.size();
            double[] times = new double[n];
            double[] rx = new double[n];
            double[] ry = new double[n];
            double[] rz = new double[n];
            for (int i = 0; i < n; i++) {
                Key k = keys.get(i);
                times[i] = k.t();
                rx[i] = k.pitchDeg() * AnimMath.DEG2RAD;
                ry[i] = k.yawDeg() * AnimMath.DEG2RAD;
                rz[i] = k.rollDeg() * AnimMath.DEG2RAD;
            }
            compiled.add(new Track(boneIdx, times, rx, ry, rz));
            this.authoredMask[boneIdx] = this.mask[boneIdx];
        }
        this.tracks = compiled.toArray(Track[]::new);

        List<EventMarker> sortedEvents = new ArrayList<>(b.events);
        sortedEvents.sort(Comparator.comparingDouble(EventMarker::t));
        this.events = sortedEvents.toArray(EventMarker[]::new);
    }

    public void sampleInto(double t, SkeletonPose outPose) {
        outPose.reset();
        for (Track tr : tracks) {
            double pitch = AnimMath.evalHermiteTrack(tr.times(), tr.rx(), t, loop, duration);
            double yaw = AnimMath.evalHermiteTrack(tr.times(), tr.ry(), t, loop, duration);
            double roll = AnimMath.evalHermiteTrack(tr.times(), tr.rz(), t, loop, duration);
            outPose.rot[tr.boneIdx()] = Quatd.fromEulerYXZ(pitch, yaw, roll);
        }
    }

    public static final class Instance {
        public final AnimClip clip;
        public double time;
        public double prevTime;
        public double fade;
        public double prevFade;
        public boolean stopping;
        public boolean finished;
        public double targetWeight;
        private final SkeletonPose poseBuf = new SkeletonPose();
        public final List<FiredEvent> firedEvents = new ArrayList<>(4);

        public Instance(AnimClip clip) {
            this.clip = clip;
            this.targetWeight = clip.defaultWeight;
        }

        public void requestStop() {
            this.stopping = true;
        }

        public void step(double dt) {
            firedEvents.clear();
            if (finished || dt <= 0.0) {
                return;
            }
            prevTime = time;
            prevFade = fade;

            double dur = clip.duration;
            double nextTime = time + dt;

            if (clip.events.length > 0) {
                if (clip.loop && nextTime >= dur) {
                    double wrapped = nextTime % dur;
                    for (EventMarker ev : clip.events) {
                        if ((ev.t() > prevTime && ev.t() <= dur) || (ev.t() >= 0.0 && ev.t() <= wrapped)) {
                            firedEvents.add(new FiredEvent(ev.name(), clip.id, ev.t()));
                        }
                    }
                } else {
                    for (EventMarker ev : clip.events) {
                        if (ev.t() > prevTime && ev.t() <= nextTime) {
                            firedEvents.add(new FiredEvent(ev.name(), clip.id, ev.t()));
                        }
                    }
                }
            }

            if (clip.loop) {
                time = nextTime % dur;
            } else {
                time = Math.min(dur, nextTime);
                if (time >= dur - clip.blendOut) {
                    stopping = true;
                }
            }

            if (stopping) {
                fade = Math.max(0.0, fade - dt / Math.max(0.02, clip.blendOut));
                if (fade <= 0.0001 && (clip.loop || time >= dur - 0.001)) {
                    fade = 0.0;
                    finished = true;
                }
            } else {
                fade = Math.min(1.0, fade + dt / Math.max(0.02, clip.blendIn));
            }
        }

        public void applyTo(SkeletonPose targetPose, double partial) {
            double wFade = AnimMath.smoothstep(0.0, 1.0, prevFade + (fade - prevFade) * partial);
            double w = wFade * targetWeight;
            if (w <= 0.0005) {
                return;
            }
            double sampleT = time;
            if (partial < 0.999) {
                double dur = clip.duration;
                double dt = time - prevTime;
                if (clip.loop && dt < 0.0) {
                    dt += dur;
                }
                sampleT = (prevTime + dt * partial) % dur;
            }
            clip.sampleInto(sampleT, poseBuf);
            if (clip.additive) {
                targetPose.applyAdditive(poseBuf, w, clip.authoredMask);
            } else {
                targetPose.blendOver(poseBuf, w, clip.authoredMask);
            }
        }
    }

    private static final class Builder {
        final String id;
        double duration = 1.0;
        boolean loop;
        boolean additive;
        double blendIn = 0.22;
        double blendOut = 0.25;
        double weight = 1.0;
        float[] mask = HumanoidSkeleton.MASK_UPPER_BODY.clone();
        boolean propRifle;
        boolean propAds;
        boolean propLooting;
        final Map<Integer, List<Key>> tracks = new LinkedHashMap<>();
        final List<EventMarker> events = new ArrayList<>();

        Builder(String id) {
            this.id = id;
        }

        Builder duration(double d) { duration = d; return this; }
        Builder loop(boolean l) { loop = l; return this; }
        Builder additive(boolean a) { additive = a; return this; }
        Builder blend(double in, double out) { blendIn = in; blendOut = out; return this; }
        Builder rifle() { propRifle = true; return this; }
        Builder ads() { propRifle = true; propAds = true; return this; }
        Builder looting() { propLooting = true; return this; }
        Builder maskPreset(float[] m) { mask = m.clone(); return this; }
        Builder clearMask() { mask = new float[HumanoidSkeleton.BONE_COUNT]; return this; }
        Builder maskBone(int bone, float w) { mask[bone] = w; return this; }
        Builder maskArms(float w) {
            for (int b : new int[]{HumanoidSkeleton.CLAVICLE_L, HumanoidSkeleton.UPPER_ARM_L, HumanoidSkeleton.FOREARM_L, HumanoidSkeleton.HAND_L,
                    HumanoidSkeleton.CLAVICLE_R, HumanoidSkeleton.UPPER_ARM_R, HumanoidSkeleton.FOREARM_R, HumanoidSkeleton.HAND_R}) {
                mask[b] = w;
            }
            return this;
        }
        Builder track(int bone, double... txyz) {
            List<Key> keys = new ArrayList<>(txyz.length / 4);
            for (int i = 0; i + 3 < txyz.length; i += 4) {
                keys.add(new Key(txyz[i], txyz[i + 1], txyz[i + 2], txyz[i + 3]));
            }
            tracks.put(bone, keys);
            return this;
        }
        Builder event(double t, String name) {
            events.add(new EventMarker(t, name));
            return this;
        }
        AnimClip build() { return new AnimClip(this); }
    }

    // ---- Built-in Project Y clip library (1:1 calibrated with anim-studio) ----

    public static final AnimClip LOW_READY = new Builder("low_ready")
            .duration(2.6).loop(true).blend(0.28, 0.30).rifle()
            .clearMask().maskBone(HumanoidSkeleton.SPINE, 0.30F).maskBone(HumanoidSkeleton.CHEST, 0.65F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,       0.0,  4,  -6,   0,  1.3,  5.0,  -6.5,  0.4,  2.6,  4,  -6,   0)
            .track(HumanoidSkeleton.CHEST,       0.0,  6, -10,   0,  1.3,  7.0, -10.5,  0.4,  2.6,  6, -10,   0)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0,   8,  -4,  1.3,  0,     8,   -5.0,  2.6,  0,   8,  -4)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,-29,  28, -11,  1.3,-30.5,  28,  -11.5,  2.6,-29,  28, -11)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,-90,  27,   0,  1.3,-91.5,  27,    0,    2.6,-90,  27,   0)
            .track(HumanoidSkeleton.HAND_R,      0.0,  8,   0,  -6,  1.3,  9,     0,   -6,    2.6,  8,   0,  -6)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0, -16,   4,  1.3,  0,   -16,    5.0,  2.6,  0, -16,   4)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0,-53, -16,   8,  1.3,-54.5, -16,    8.5,  2.6,-53, -16,   8)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-28, -19,   0,  1.3,-29.5, -19,    0,    2.6,-28, -19,   0)
            .track(HumanoidSkeleton.HAND_L,      0.0, -6,   8,  10,  1.3, -5,     8,   10,    2.6, -6,   8,  10)
            .build();

    public static final AnimClip TAC_SPRINT = new Builder("tac_sprint")
            .duration(1.0).loop(true).blend(0.22, 0.24).rifle()
            .clearMask().maskBone(HumanoidSkeleton.SPINE, 0.22F).maskBone(HumanoidSkeleton.CHEST, 0.55F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,       0.0,  7,  -6,   0,  0.5,  8,   -7,   0,  1.0,  7,  -6,   0)
            .track(HumanoidSkeleton.CHEST,       0.0,  9, -10,  -1,  0.5, 10,  -11,  -0.5, 1.0,  9, -10,  -1)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0,   6,  -6,  0.5,  0,    6,  -7,  1.0,  0,   6,  -6)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,-32,  35, -11,  0.5,-36,   36, -12,  1.0,-32,  35, -11)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,-91,  26,   0,  0.5,-94,   27,   0,  1.0,-91,  26,   0)
            .track(HumanoidSkeleton.HAND_R,      0.0, 10,   0,  -8,  0.5, 12,    0,  -8,  1.0, 10,   0,  -8)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0, -20,   6,  0.5,  0,  -21,   7,  1.0,  0, -20,   6)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0,-49, -13,  12,  0.5,-53,  -14,  13,  1.0,-49, -13,  12)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-95, -11,   0,  0.5,-98,  -12,   0,  1.0,-95, -11,   0)
            .track(HumanoidSkeleton.HAND_L,      0.0,-10,  10,  12,  0.5,-12,   10,  12,  1.0,-10,  10,  12)
            .build();

    public static final AnimClip ADS = new Builder("ads")
            .duration(2.8).loop(true).blend(0.18, 0.22).ads()
            .clearMask()
            .maskBone(HumanoidSkeleton.SPINE, 0.45F).maskBone(HumanoidSkeleton.CHEST, 0.85F)
            .maskBone(HumanoidSkeleton.NECK, 0.35F).maskBone(HumanoidSkeleton.HEAD, 0.40F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,       0.0,   3,-10,   0,  1.4,   3.5,-10,   0,  2.8,   3,-10,   0)
            .track(HumanoidSkeleton.CHEST,       0.0,   4,-18,   0,  1.4,   4.5,-18,   0,  2.8,   4,-18,   0)
            .track(HumanoidSkeleton.NECK,        0.0,   2, 10,  -3,  1.4,   2.0, 10,  -3,  2.8,   2, 10,  -3)
            .track(HumanoidSkeleton.HEAD,        0.0,   1, 18,  -5,  1.4,   1.0, 18,  -5,  2.8,   1, 18,  -5)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,   0, 14,  -4,  1.4,   0.0, 14,  -4.5,2.8,   0, 14,  -4)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0, -50, 31, -14,  1.4, -50.5, 31, -14,  2.8, -50, 31, -14)
            .track(HumanoidSkeleton.FOREARM_R,   0.0, -98, 31,   0,  1.4, -98.5, 31,   0,  2.8, -98, 31,   0)
            .track(HumanoidSkeleton.HAND_R,      0.0,  10,  0,  -6,  1.4,  10.0,  0,  -6,  2.8,  10,  0,  -6)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,   0,-24,   4,  1.4,   0.0,-24,   4.5,2.8,   0,-24,   4)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0, -65,-16,  16,  1.4, -65.5,-16,  16,  2.8, -65,-16,  16)
            .track(HumanoidSkeleton.FOREARM_L,   0.0, -53,-12,   0,  1.4, -53.5,-12,   0,  2.8, -53,-12,   0)
            .track(HumanoidSkeleton.HAND_L,      0.0,  -6,  8,  12,  1.4,  -6.0,  8,  12,  2.8,  -6,  8,  12)
            .build();

    public static final AnimClip CHECK_WATCH = new Builder("check_watch")
            .duration(2.1).loop(false).blend(0.24, 0.34).maskPreset(HumanoidSkeleton.MASK_LEFT_ARM_AND_HEAD)
            .track(HumanoidSkeleton.CHEST,       0.0,  2,  0,  0,  0.45,  5, -6,  1,  1.45,  5, -6,  1,  2.1,  2,  0,  0)
            .track(HumanoidSkeleton.NECK,        0.0,  0,  0,  0,  0.42, 12,  9, -2,  1.50, 13, 10, -2,  2.1,  0,  0,  0)
            .track(HumanoidSkeleton.HEAD,        0.0,  0,  0,  0,  0.46, 18, 12, -3,  1.52, 19, 13, -3,  2.1,  0,  0,  0)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0,  0,  0,  0.42,  0, -6,  4,  1.55,  0, -6,  4,  2.1,  0,  0,  0)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0,-10,  0,  8,  0.42,-42,-22, 10,  1.52,-44,-24, 11,  2.1,-10,  0,  8)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-20,-10,  0,  0.45,-68,-34, 24,  1.52,-70,-36, 26,  2.1,-20,-10,  0)
            .track(HumanoidSkeleton.HAND_L,      0.0,  0,  0,  0,  0.48,  6, 12,  8,  1.52,  6, 12,  8,  2.1,  0,  0,  0)
            .event(0.45, "watch_read_start")
            .event(1.55, "watch_read_end")
            .build();

    public static final AnimClip RADIO_CALL = new Builder("radio_call")
            .duration(2.4).loop(false).blend(0.22, 0.30).maskPreset(HumanoidSkeleton.MASK_LEFT_ARM_AND_HEAD)
            .track(HumanoidSkeleton.NECK,        0.0,  0,  0,  0,  0.38,  6, 10, -7,  1.85,  7, 11, -8,  2.4,  0,  0,  0)
            .track(HumanoidSkeleton.HEAD,        0.0,  0,  0,  0,  0.40,  8, 12,-10,  1.85,  9, 13,-11,  2.4,  0,  0,  0)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0,  0,  0,  0.36,  0, -6, 10,  1.85,  0, -6, 10,  2.4,  0,  0,  0)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0, -8,  0,  8,  0.38,-68,-28, 32,  1.85,-66,-28, 31,  2.4, -8,  0,  8)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-18,-10,  0,  0.40,-126,-34, 0,  1.85,-128,-36, 0,  2.4,-18,-10,  0)
            .track(HumanoidSkeleton.HAND_L,      0.0,  0,  0,  0,  0.42,-14, 15,  0,  1.85,-14, 15,  0,  2.4,  0,  0,  0)
            .event(0.40, "radio_ptt_press")
            .event(1.88, "radio_ptt_release")
            .build();

    public static final AnimClip WAVE_SIGNAL = new Builder("wave_signal")
            .duration(1.55).loop(false).blend(0.16, 0.26).maskPreset(HumanoidSkeleton.MASK_RIGHT_ARM)
            .track(HumanoidSkeleton.CHEST,       0.0,  0,  0,  0,  0.30,  -2, -6, -2,  0.72,  3,  5,  1,  1.15,  -1, -4, -1,  1.55,  0,  0,  0)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0,  0,  0,  0.30,   0,  4,-14,  0.70,  0,-10, -8,  1.05,   0,  4,-13,  1.55,  0,  0,  0)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0, -8,  0, -8,  0.30,-128,-10,-22,  0.68,-78, 12,-16,  1.02,-122, -8,-20,  1.55, -8,  0, -8)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,-18, 12,  0,  0.30, -42, 18,  0,  0.68,-92, 26,  0,  1.02, -46, 18,  0,  1.55,-18, 12,  0)
            .track(HumanoidSkeleton.HAND_R,      0.0,  0,  0,  0,  0.32, -16,  0,  0,  0.70, 22,  0, -6,  1.04, -14,  0,  0,  1.55,  0,  0,  0)
            .event(0.30, "signal_raise")
            .event(0.68, "signal_beckon")
            .build();

    public static final AnimClip LOOT_CORPSE = new Builder("loot_corpse")
            .duration(4.0).loop(true).blend(0.38, 0.30).looting()
            .clearMask()
            .maskBone(HumanoidSkeleton.SPINE, 0.90F).maskBone(HumanoidSkeleton.CHEST, 1.0F)
            .maskBone(HumanoidSkeleton.NECK, 1.0F).maskBone(HumanoidSkeleton.HEAD, 1.0F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,
                    0.00, 22,  2, -1,   0.55, 25,  4, -2,   1.35, 24,  1, -1,   1.90, 12, -8,  2,
                    2.50, 14,  7, -1,   3.15, 26, -5,  2,   3.68, 14, -4,  1,   4.00, 22,  2, -1)
            .track(HumanoidSkeleton.CHEST,
                    0.00, 20,  3, -1,   0.55, 24,  7, -3,   1.05, 23, -2, -1,   1.40, 23,  4, -2,
                    1.92, 10,-13,  3,   2.50, 12, 12, -2,   3.15, 24, -8,  3,   3.68, 12, -7,  2,   4.00, 20,  3, -1)
            .track(HumanoidSkeleton.NECK,
                    0.00,-10,  2,  0,   0.65, -6,  5, -1,   1.40, -5,  2,  0,   1.92,  2, -8,  2,
                    2.48,-24, 16, -2,   2.86,-16,  8, -1,   3.20, -4, -6,  2,   4.00,-10,  2,  0)
            .track(HumanoidSkeleton.HEAD,
                    0.00,-12,  4, -1,   0.65, -6,  8, -2,   1.40, -4,  4, -1,   1.92,  6,-12,  3,
                    2.48,-34, 28, -5,   2.86,-20, 12, -2,   3.20, -4,-10,  3,   4.00,-12,  4, -1)
            .track(HumanoidSkeleton.CLAVICLE_L,
                    0.00,  0,-10, -3,   0.65,  0,-14, -5,   1.50,  0,-12, -4,
                    2.45,  0,-14, -4,   3.20,  0, -8, -2,   4.00,  0,-10, -3)
            .track(HumanoidSkeleton.UPPER_ARM_L,
                    0.00,-74, -6, -3,   0.55,-82,-10, -5,   1.05,-76, -4, -2,   1.50,-80, -6, -3,
                    2.00,-62, -6, -1,   2.50,-68, -8, -4,   3.18,-74,-12, -5,   4.00,-74, -6, -3)
            .track(HumanoidSkeleton.FOREARM_L,
                    0.00,-14, -8,  0,   0.55,-10,-10,  0,   1.05,-22, -6,  0,   1.50,-12,-10,  0,
                    2.00,-26, -8,  0,   2.50,-16,-12,  0,   3.18,-18,-14,  0,   4.00,-14, -8,  0)
            .track(HumanoidSkeleton.HAND_L,
                    0.00, 14,  6,  6,   0.60, 22, 10,  8,   1.50, 16,  8,  6,
                    2.50, 18, 10,  8,   3.20, 12,  8,  6,   4.00, 14,  6,  6)
            .track(HumanoidSkeleton.CLAVICLE_R,
                    0.00,  0, 10,  3,   0.55,  0, 16,  5,   1.40,  0, 14,  4,   1.92,  0, -4, -6,
                    2.50,  0,  8,  3,   3.15,  0, 14,  5,   3.68,  0, -2, -5,   4.00,  0, 10,  3)
            .track(HumanoidSkeleton.UPPER_ARM_R,
                    0.00,-76, 14, 10,   0.48,-84, 20, 14,   0.92,-72,  8,  8,   1.40,-84, 16, 12,
                    1.92,-26, 22,-10,   2.48,-64, 10,  8,   3.15,-82,  8,  8,   3.68,-30, 18, -8,   4.00,-76, 14, 10)
            .track(HumanoidSkeleton.FOREARM_R,
                    0.00,-14, 10,  0,   0.48,-10, 14,  0,   0.92,-24,  8,  0,   1.40,-10, 12,  0,
                    1.92,-112,34,  0,   2.48,-22,  8,  0,   3.15,-12, 10,  0,   3.68,-104,30,  0,   4.00,-14, 10,  0)
            .track(HumanoidSkeleton.HAND_R,
                    0.00, 16, -6, -6,   0.48, 24,-12, -8,   1.40, -4, -8,-12,   1.92,-18,  8,  6,
                    2.48, 14, -6, -6,   3.15, 20, -8, -8,   3.68,-14,  6,  4,   4.00, 16, -6, -6)
            .event(0.45, "loot_pat_chest")
            .event(1.40, "loot_grab_item")
            .event(1.92, "loot_stow_item")
            .event(2.48, "loot_scan_around")
            .event(3.15, "loot_search_pocket")
            .event(3.80, "loot_cycle_done")
            .build();

    // ---- 22-bone articulated social postures & additive gestures for Traders, Fence, Hub Workers & Informants ----

    public static final AnimClip TRADER_IDLE = new Builder("trader_idle")
            .duration(4.4).loop(true).blend(0.45, 0.45)
            .clearMask().maskBone(HumanoidSkeleton.SPINE, 0.35F).maskBone(HumanoidSkeleton.CHEST, 0.45F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,       0.0,  1.5, -2.0,  0.5,  2.2,  0.8, -1.5, -0.5,  4.4,  1.5, -2.0,  0.5)
            .track(HumanoidSkeleton.CHEST,       0.0,  2.0, -3.0,  0.5,  2.2,  1.0, -2.0, -0.5,  4.4,  2.0, -3.0,  0.5)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0.0,  2.0, -2.0,  2.2,  0.0,  3.0, -3.8,  4.4,  0.0,  2.0, -2.0)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0, -9.0,  6.0,-11.0,  2.2,-11.0,  7.0,-12.5,  4.4, -9.0,  6.0,-11.0)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,-28.0, 12.0,  0.0,  2.2,-31.0, 13.0,  0.0,  4.4,-28.0, 12.0,  0.0)
            .track(HumanoidSkeleton.HAND_R,      0.0,  4.0,  0.0, -4.0,  2.2,  5.0,  0.0, -5.0,  4.4,  4.0,  0.0, -4.0)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0.0, -2.0,  2.0,  2.2,  0.0, -3.0,  3.6,  4.4,  0.0, -2.0,  2.0)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0, -5.0, -4.0, 10.5,  2.2, -7.0, -5.0, 11.8,  4.4, -5.0, -4.0, 10.5)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-19.0, -8.0,  0.0,  2.2,-22.0, -9.0,  0.0,  4.4,-19.0, -8.0,  0.0)
            .track(HumanoidSkeleton.HAND_L,      0.0,  3.0,  0.0,  4.0,  2.2,  4.0,  0.0,  5.0,  4.4,  3.0,  0.0,  4.0)
            .build();

    public static final AnimClip TRADER_TRADING = new Builder("trader_trading")
            .duration(3.8).loop(true).blend(0.36, 0.40)
            .clearMask().maskBone(HumanoidSkeleton.SPINE, 0.55F).maskBone(HumanoidSkeleton.CHEST, 0.70F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,       0.0,  3.0, -3.5,  0.0,  1.9,  3.8, -2.5,  0.4,  3.8,  3.0, -3.5,  0.0)
            .track(HumanoidSkeleton.CHEST,       0.0,  4.2, -5.0,  0.0,  1.9,  5.2, -3.5,  0.5,  3.8,  4.2, -5.0,  0.0)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0.0,  5.0, -3.0,  1.9,  0.0,  6.0, -4.5,  3.8,  0.0,  5.0, -3.0)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,-22.0, 10.0,-14.0,  1.9,-25.0, 12.0,-15.5,  3.8,-22.0, 10.0,-14.0)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,-54.0, 16.0,  0.0,  1.9,-58.0, 18.0,  0.0,  3.8,-54.0, 16.0,  0.0)
            .track(HumanoidSkeleton.HAND_R,      0.0, -6.0, -8.0,-10.0,  1.9, -8.0,-10.0,-12.0,  3.8, -6.0, -8.0,-10.0)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0.0, -3.0,  2.5,  1.9,  0.0, -4.0,  3.5,  3.8,  0.0, -3.0,  2.5)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0,-13.0, -6.0, 12.0,  1.9,-15.0, -7.0, 13.0,  3.8,-13.0, -6.0, 12.0)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-34.0,-12.0,  0.0,  1.9,-37.0,-13.0,  0.0,  3.8,-34.0,-12.0,  0.0)
            .track(HumanoidSkeleton.HAND_L,      0.0,  2.0,  4.0,  6.0,  1.9,  3.0,  5.0,  7.0,  3.8,  2.0,  4.0,  6.0)
            .build();

    public static final AnimClip FENCE_IDLE = new Builder("fence_idle")
            .duration(4.8).loop(true).blend(0.48, 0.48)
            .clearMask().maskBone(HumanoidSkeleton.SPINE, 0.65F).maskBone(HumanoidSkeleton.CHEST, 0.75F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,       0.0,  5.2,  2.5, -0.6,  2.4,  4.2,  3.2,  0.6,  4.8,  5.2,  2.5, -0.6)
            .track(HumanoidSkeleton.CHEST,       0.0,  6.8,  4.0, -0.8,  2.4,  5.5,  4.8,  0.8,  4.8,  6.8,  4.0, -0.8)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0.0,  6.0, -3.5,  2.4,  0.0,  7.0, -5.0,  4.8,  0.0,  6.0, -3.5)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,-15.0, 11.0,-14.0,  2.4,-17.0, 12.0,-15.5,  4.8,-15.0, 11.0,-14.0)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,-42.0, 18.0,  0.0,  2.4,-46.0, 19.0,  0.0,  4.8,-42.0, 18.0,  0.0)
            .track(HumanoidSkeleton.HAND_R,      0.0,  5.0, -4.0, -6.0,  2.4,  6.0, -5.0, -7.0,  4.8,  5.0, -4.0, -6.0)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0.0, -5.0,  3.0,  2.4,  0.0, -6.0,  4.5,  4.8,  0.0, -5.0,  3.0)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0,-12.0, -9.0, 13.5,  2.4,-14.0,-10.0, 15.0,  4.8,-12.0, -9.0, 13.5)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-36.0,-15.0,  0.0,  2.4,-40.0,-16.0,  0.0,  4.8,-36.0,-15.0,  0.0)
            .track(HumanoidSkeleton.HAND_L,      0.0,  4.0,  4.0,  6.0,  2.4,  5.0,  5.0,  7.0,  4.8,  4.0,  4.0,  6.0)
            .build();

    public static final AnimClip FENCE_TRADING = new Builder("fence_trading")
            .duration(4.0).loop(true).blend(0.38, 0.42)
            .clearMask().maskBone(HumanoidSkeleton.SPINE, 0.75F).maskBone(HumanoidSkeleton.CHEST, 0.85F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,       0.0,  7.2,  2.0,  0.0,  2.0,  8.2,  2.8, -0.5,  4.0,  7.2,  2.0,  0.0)
            .track(HumanoidSkeleton.CHEST,       0.0,  9.2,  3.0,  0.0,  2.0, 10.4,  4.0, -0.6,  4.0,  9.2,  3.0,  0.0)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0.0,  8.0, -4.0,  2.0,  0.0,  9.0, -5.0,  4.0,  0.0,  8.0, -4.0)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,-28.0, 14.0,-15.0,  2.0,-31.0, 16.0,-16.0,  4.0,-28.0, 14.0,-15.0)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,-60.0, 22.0,  0.0,  2.0,-64.0, 24.0,  0.0,  4.0,-60.0, 22.0,  0.0)
            .track(HumanoidSkeleton.HAND_R,      0.0, -4.0, -8.0, -8.0,  2.0, -6.0,-10.0,-10.0,  4.0, -4.0, -8.0, -8.0)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0.0, -7.0,  3.5,  2.0,  0.0, -8.0,  4.5,  4.0,  0.0, -7.0,  3.5)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0,-22.0,-12.0, 14.5,  2.0,-25.0,-14.0, 15.5,  4.0,-22.0,-12.0, 14.5)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-52.0,-19.0,  0.0,  2.0,-56.0,-21.0,  0.0,  4.0,-52.0,-19.0,  0.0)
            .track(HumanoidSkeleton.HAND_L,      0.0, -3.0,  8.0,  8.0,  2.0, -5.0, 10.0, 10.0,  4.0, -3.0,  8.0,  8.0)
            .build();

    public static final AnimClip TRADER_INSPECT_GEAR = new Builder("trader_inspect_gear")
            .duration(4.6).loop(true).blend(0.45, 0.45)
            .clearMask().maskBone(HumanoidSkeleton.SPINE, 0.40F).maskBone(HumanoidSkeleton.CHEST, 0.55F)
            .maskBone(HumanoidSkeleton.NECK, 0.55F).maskBone(HumanoidSkeleton.HEAD, 0.60F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,       0.0,  2.5, -2.0,  0.0,  2.3,  3.5, -3.5,  0.8,  4.6,  2.5, -2.0,  0.0)
            .track(HumanoidSkeleton.CHEST,       0.0,  4.0, -4.0,  0.5,  2.3,  5.2, -6.0,  1.2,  4.6,  4.0, -4.0,  0.5)
            .track(HumanoidSkeleton.NECK,        0.0,  8.0,  6.0, -1.0,  2.3, 10.0,  8.0, -2.0,  4.6,  8.0,  6.0, -1.0)
            .track(HumanoidSkeleton.HEAD,        0.0, 15.0, 10.0, -2.0,  2.3, 18.0, 12.0, -3.0,  4.6, 15.0, 10.0, -2.0)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0.0, -8.0,  4.0,  2.3,  0.0,-10.0,  5.0,  4.6,  0.0, -8.0,  4.0)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0,-36.0,-16.0, 14.0,  2.3,-40.0,-19.0, 15.0,  4.6,-36.0,-16.0, 14.0)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-72.0,-24.0, 12.0,  2.3,-78.0,-28.0, 16.0,  4.6,-72.0,-24.0, 12.0)
            .track(HumanoidSkeleton.HAND_L,      0.0,  6.0, 10.0, 10.0,  2.3, 10.0, 14.0, 14.0,  4.6,  6.0, 10.0, 10.0)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0.0,  3.0, -2.0,  2.3,  0.0,  4.0, -3.0,  4.6,  0.0,  3.0, -2.0)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,-12.0,  7.0,-12.0,  2.3,-15.0,  9.0,-13.0,  4.6,-12.0,  7.0,-12.0)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,-38.0, 14.0,  0.0,  2.3,-42.0, 16.0,  0.0,  4.6,-38.0, 14.0,  0.0)
            .track(HumanoidSkeleton.HAND_R,      0.0,  4.0,  0.0, -4.0,  2.3,  5.0,  0.0, -5.0,  4.6,  4.0,  0.0, -4.0)
            .build();

    public static final AnimClip FENCE_INSPECT_GEAR = new Builder("fence_inspect_gear")
            .duration(4.8).loop(true).blend(0.45, 0.45)
            .clearMask().maskBone(HumanoidSkeleton.SPINE, 0.65F).maskBone(HumanoidSkeleton.CHEST, 0.75F)
            .maskBone(HumanoidSkeleton.NECK, 0.55F).maskBone(HumanoidSkeleton.HEAD, 0.60F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,       0.0,  6.5,  2.0,  0.0,  2.4,  7.8,  1.0,  0.8,  4.8,  6.5,  2.0,  0.0)
            .track(HumanoidSkeleton.CHEST,       0.0,  8.5,  3.0,  0.0,  2.4, 10.0,  1.5,  1.0,  4.8,  8.5,  3.0,  0.0)
            .track(HumanoidSkeleton.NECK,        0.0,  9.0,  0.0, -2.0,  2.4, 11.5, -3.0,  2.0,  4.8,  9.0,  0.0, -2.0)
            .track(HumanoidSkeleton.HEAD,        0.0, 16.0, -2.0, -3.0,  2.4, 19.5,  4.0,  3.0,  4.8, 16.0, -2.0, -3.0)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0.0,  9.0, -4.0,  2.4,  0.0, 11.0, -5.0,  4.8,  0.0,  9.0, -4.0)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,-30.0, 16.0,-15.0,  2.4,-34.0, 18.0,-16.0,  4.8,-30.0, 16.0,-15.0)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,-68.0, 24.0,  0.0,  2.4,-74.0, 28.0,  0.0,  4.8,-68.0, 24.0,  0.0)
            .track(HumanoidSkeleton.HAND_R,      0.0, -4.0, -6.0,-12.0,  2.4,  6.0,-12.0, -6.0,  4.8, -4.0, -6.0,-12.0)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0.0, -8.0,  3.5,  2.4,  0.0,-10.0,  4.5,  4.8,  0.0, -8.0,  3.5)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0,-26.0,-14.0, 14.5,  2.4,-29.0,-16.0, 15.5,  4.8,-26.0,-14.0, 14.5)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-62.0,-22.0,  0.0,  2.4,-66.0,-25.0,  0.0,  4.8,-62.0,-22.0,  0.0)
            .track(HumanoidSkeleton.HAND_L,      0.0,  4.0,  8.0, 10.0,  2.4, -4.0, 12.0, 14.0,  4.8,  4.0,  8.0, 10.0)
            .build();

    public static final AnimClip NPC_SURVEY_ROOM = new Builder("npc_survey_room")
            .duration(5.4).loop(true).blend(0.48, 0.48)
            .clearMask().maskBone(HumanoidSkeleton.SPINE, 0.40F).maskBone(HumanoidSkeleton.CHEST, 0.50F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,       0.0,  1.5, -4.0,  0.0,  2.7,  1.5,  4.0,  0.0,  5.4,  1.5, -4.0,  0.0)
            .track(HumanoidSkeleton.CHEST,       0.0,  2.0, -7.0,  0.5,  2.7,  2.0,  7.0, -0.5,  5.4,  2.0, -7.0,  0.5)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0.0,  4.0, -3.0,  2.7,  0.0,  3.0, -2.5,  5.4,  0.0,  4.0, -3.0)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,-13.0,  8.0,-13.0,  2.7,-11.0,  7.0,-12.0,  5.4,-13.0,  8.0,-13.0)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,-38.0, 15.0,  0.0,  2.7,-35.0, 14.0,  0.0,  5.4,-38.0, 15.0,  0.0)
            .track(HumanoidSkeleton.HAND_R,      0.0,  4.0,  0.0, -4.0,  2.7,  3.0,  0.0, -4.0,  5.4,  4.0,  0.0, -4.0)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0.0, -3.0,  2.5,  2.7,  0.0, -4.0,  3.0,  5.4,  0.0, -3.0,  2.5)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0,-11.0, -7.0, 12.0,  2.7,-13.0, -8.0, 13.0,  5.4,-11.0, -7.0, 12.0)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-34.0,-14.0,  0.0,  2.7,-37.0,-15.0,  0.0,  5.4,-34.0,-14.0,  0.0)
            .track(HumanoidSkeleton.HAND_L,      0.0,  3.0,  0.0,  4.0,  2.7,  4.0,  0.0,  4.0,  5.4,  3.0,  0.0,  4.0)
            .build();

    public static final AnimClip NPC_ADJUST_POSTURE = new Builder("npc_adjust_posture")
            .duration(3.8).loop(true).blend(0.40, 0.45)
            .clearMask().maskBone(HumanoidSkeleton.SPINE, 0.55F).maskBone(HumanoidSkeleton.CHEST, 0.70F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,       0.0,  2.0,  0.0,  0.0,  1.2, -2.0,  0.0,  0.0,  2.5, -1.0,  0.0,  0.0,  3.8,  2.0,  0.0,  0.0)
            .track(HumanoidSkeleton.CHEST,       0.0,  3.0,  0.0,  0.0,  1.2, -3.5,  0.0,  0.0,  2.5, -1.5,  0.0,  0.0,  3.8,  3.0,  0.0,  0.0)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0.0,  2.0, -2.0,  1.1,  0.0, -4.0,-10.0,  2.4,  0.0,  4.0, -4.0,  3.8,  0.0,  2.0, -2.0)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,-10.0,  6.0,-12.0,  1.2,-22.0, 10.0,-17.0,  2.4,-16.0,  8.0,-14.0,  3.8,-10.0,  6.0,-12.0)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,-28.0, 12.0,  0.0,  1.2,-48.0, 18.0,  0.0,  2.4,-36.0, 14.0,  0.0,  3.8,-28.0, 12.0,  0.0)
            .track(HumanoidSkeleton.HAND_R,      0.0,  4.0,  0.0, -4.0,  1.2,  8.0, -4.0, -6.0,  2.4,  5.0,  0.0, -4.0,  3.8,  4.0,  0.0, -4.0)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0.0, -2.0,  2.0,  1.1,  0.0,  4.0, 10.0,  2.4,  0.0, -4.0,  4.0,  3.8,  0.0, -2.0,  2.0)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0, -8.0, -5.0, 11.5,  1.2,-20.0, -9.0, 16.5,  2.4,-14.0, -7.0, 13.5,  3.8, -8.0, -5.0, 11.5)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-24.0,-10.0,  0.0,  1.2,-44.0,-16.0,  0.0,  2.4,-32.0,-12.0,  0.0,  3.8,-24.0,-10.0,  0.0)
            .track(HumanoidSkeleton.HAND_L,      0.0,  3.0,  0.0,  4.0,  1.2,  7.0,  4.0,  6.0,  2.4,  4.0,  0.0,  4.0,  3.8,  3.0,  0.0,  4.0)
            .build();

    public static final AnimClip INFORMANT_IDLE = new Builder("informant_idle")
            .duration(4.5).loop(true).blend(0.45, 0.45)
            .clearMask().maskBone(HumanoidSkeleton.SPINE, 0.45F).maskBone(HumanoidSkeleton.CHEST, 0.55F).maskArms(1.0F)
            .track(HumanoidSkeleton.SPINE,       0.0,  3.5, -3.0,  0.0,  2.25,  2.5, -2.0,  0.4,  4.5,  3.5, -3.0,  0.0)
            .track(HumanoidSkeleton.CHEST,       0.0,  4.5, -5.0,  0.0,  2.25,  3.5, -3.5,  0.6,  4.5,  4.5, -5.0,  0.0)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0.0,  4.0, -3.0,  2.25,  0.0,  5.0, -4.0,  4.5,  0.0,  4.0, -3.0)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,-12.0,  8.0,-12.5,  2.25,-14.0,  9.0,-13.5,  4.5,-12.0,  8.0,-12.5)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,-32.0, 14.0,  0.0,  2.25,-36.0, 15.0,  0.0,  4.5,-32.0, 14.0,  0.0)
            .track(HumanoidSkeleton.HAND_R,      0.0,  4.0, -3.0, -5.0,  2.25,  5.0, -4.0, -6.0,  4.5,  4.0, -3.0, -5.0)
            .track(HumanoidSkeleton.CLAVICLE_L,  0.0,  0.0, -5.0,  3.0,  2.25,  0.0, -6.0,  4.2,  4.5,  0.0, -5.0,  3.0)
            .track(HumanoidSkeleton.UPPER_ARM_L, 0.0,-18.0,-10.0, 13.0,  2.25,-20.0,-11.0, 14.0,  4.5,-18.0,-10.0, 13.0)
            .track(HumanoidSkeleton.FOREARM_L,   0.0,-46.0,-18.0,  0.0,  2.25,-50.0,-19.0,  0.0,  4.5,-46.0,-18.0,  0.0)
            .track(HumanoidSkeleton.HAND_L,      0.0,  5.0,  6.0,  6.0,  2.25,  6.0,  7.0,  7.0,  4.5,  5.0,  6.0,  6.0)
            .build();

    public static final AnimClip NPC_GREET_NOD = new Builder("npc_greet_nod")
            .duration(1.15).loop(false).additive(true).blend(0.14, 0.28)
            .clearMask().maskBone(HumanoidSkeleton.CHEST, 0.85F)
            .maskBone(HumanoidSkeleton.NECK, 1.0F).maskBone(HumanoidSkeleton.HEAD, 1.0F)
            .maskBone(HumanoidSkeleton.CLAVICLE_R, 1.0F).maskBone(HumanoidSkeleton.UPPER_ARM_R, 1.0F)
            .maskBone(HumanoidSkeleton.FOREARM_R, 1.0F).maskBone(HumanoidSkeleton.HAND_R, 1.0F)
            .track(HumanoidSkeleton.CHEST,       0.0,  0.0,  0.0,  0.0,  0.38,  2.4,  0.0,  0.0,  0.80,  0.4,  0.0,  0.0,  1.15,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.NECK,        0.0,  0.0,  0.0,  0.0,  0.36,  6.0,  0.0,  0.0,  0.76, -1.0,  0.0,  0.0,  1.15,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.HEAD,        0.0,  0.0,  0.0,  0.0,  0.38, 13.0,  0.0,  0.0,  0.78, -2.0,  0.0,  0.0,  1.15,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0.0,  0.0,  0.0,  0.40,  0.0,  2.0, -3.5,  0.82,  0.0,  0.5, -1.0,  1.15,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,  0.0,  0.0,  0.0,  0.40,-18.0,  4.0, -5.0,  0.82, -5.0,  1.0, -1.5,  1.15,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,  0.0,  0.0,  0.0,  0.42,-28.0,  6.0,  0.0,  0.84, -8.0,  2.0,  0.0,  1.15,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.HAND_R,      0.0,  0.0,  0.0,  0.0,  0.44, -8.0, -6.0, -6.0,  0.86, -2.0, -2.0, -2.0,  1.15,  0.0,  0.0,  0.0)
            .event(0.38, "npc_greet_nod")
            .build();

    public static final AnimClip NPC_TRADE_OPEN = new Builder("npc_trade_open")
            .duration(1.25).loop(false).additive(true).blend(0.16, 0.30)
            .clearMask().maskBone(HumanoidSkeleton.CHEST, 0.85F)
            .maskBone(HumanoidSkeleton.NECK, 1.0F).maskBone(HumanoidSkeleton.HEAD, 1.0F)
            .maskBone(HumanoidSkeleton.CLAVICLE_R, 1.0F).maskBone(HumanoidSkeleton.UPPER_ARM_R, 1.0F)
            .maskBone(HumanoidSkeleton.FOREARM_R, 1.0F).maskBone(HumanoidSkeleton.HAND_R, 1.0F)
            .track(HumanoidSkeleton.CHEST,       0.0,  0.0,  0.0,  0.0,  0.48,  2.8, -2.0,  0.0,  0.90,  1.0, -0.5,  0.0,  1.25,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.NECK,        0.0,  0.0,  0.0,  0.0,  0.42,  2.5,  0.0,  0.0,  0.86,  0.5,  0.0,  0.0,  1.25,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.HEAD,        0.0,  0.0,  0.0,  0.0,  0.44,  5.5,  0.0,  0.0,  0.88,  1.0,  0.0,  0.0,  1.25,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0.0,  0.0,  0.0,  0.46,  0.0,  3.5, -4.5,  0.90,  0.0,  1.2, -1.5,  1.25,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,  0.0,  0.0,  0.0,  0.48,-18.0, -5.0, -8.0,  0.92, -6.0, -2.0, -3.0,  1.25,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,  0.0,  0.0,  0.0,  0.50,-26.0, -6.0,  0.0,  0.94, -9.0, -2.0,  0.0,  1.25,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.HAND_R,      0.0,  0.0,  0.0,  0.0,  0.52,-12.0,-10.0,-10.0,  0.94, -4.0, -3.0, -3.0,  1.25,  0.0,  0.0,  0.0)
            .event(0.48, "npc_trade_open")
            .build();

    public static final AnimClip NPC_DEAL_COMPLETE = new Builder("npc_deal_complete")
            .duration(1.45).loop(false).additive(true).blend(0.15, 0.32)
            .clearMask().maskBone(HumanoidSkeleton.CHEST, 0.85F)
            .maskBone(HumanoidSkeleton.NECK, 1.0F).maskBone(HumanoidSkeleton.HEAD, 1.0F)
            .maskBone(HumanoidSkeleton.CLAVICLE_R, 1.0F).maskBone(HumanoidSkeleton.UPPER_ARM_R, 1.0F)
            .maskBone(HumanoidSkeleton.FOREARM_R, 1.0F).maskBone(HumanoidSkeleton.HAND_R, 1.0F)
            .track(HumanoidSkeleton.CHEST,       0.0,  0.0,  0.0,  0.0,  0.34,  2.6,  0.0,  0.0,  0.82,  3.0,  0.0,  0.0,  1.45,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.NECK,        0.0,  0.0,  0.0,  0.0,  0.26,  4.5,  0.0,  0.0,  0.54,  1.0,  0.0,  0.0,  0.82,  5.0,  0.0,  0.0,  1.45,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.HEAD,        0.0,  0.0,  0.0,  0.0,  0.26, 10.5,  0.0,  0.0,  0.54,  2.0,  0.0,  0.0,  0.82, 11.5,  0.0,  0.0,  1.45,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.CLAVICLE_R,  0.0,  0.0,  0.0,  0.0,  0.46,  0.0,  4.0, -5.0,  0.92,  0.0,  2.0, -2.5,  1.45,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.UPPER_ARM_R, 0.0,  0.0,  0.0,  0.0,  0.48,-22.0,  5.0, -6.5,  0.94,-10.0,  2.0, -3.0,  1.45,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.FOREARM_R,   0.0,  0.0,  0.0,  0.0,  0.50,-36.0,  8.0,  0.0,  0.96,-16.0,  4.0,  0.0,  1.45,  0.0,  0.0,  0.0)
            .track(HumanoidSkeleton.HAND_R,      0.0,  0.0,  0.0,  0.0,  0.52,-10.0, -8.0, -8.0,  0.98, -4.0, -3.0, -3.0,  1.45,  0.0,  0.0,  0.0)
            .event(0.26, "npc_deal_confirm")
            .build();

    public static final Map<String, AnimClip> BUILTINS = Map.ofEntries(
            Map.entry(LOW_READY.id, LOW_READY),
            Map.entry(TAC_SPRINT.id, TAC_SPRINT),
            Map.entry(ADS.id, ADS),
            Map.entry(CHECK_WATCH.id, CHECK_WATCH),
            Map.entry(RADIO_CALL.id, RADIO_CALL),
            Map.entry(WAVE_SIGNAL.id, WAVE_SIGNAL),
            Map.entry(LOOT_CORPSE.id, LOOT_CORPSE),
            Map.entry(TRADER_IDLE.id, TRADER_IDLE),
            Map.entry(TRADER_TRADING.id, TRADER_TRADING),
            Map.entry(FENCE_IDLE.id, FENCE_IDLE),
            Map.entry(FENCE_TRADING.id, FENCE_TRADING),
            Map.entry(TRADER_INSPECT_GEAR.id, TRADER_INSPECT_GEAR),
            Map.entry(FENCE_INSPECT_GEAR.id, FENCE_INSPECT_GEAR),
            Map.entry(NPC_SURVEY_ROOM.id, NPC_SURVEY_ROOM),
            Map.entry(NPC_ADJUST_POSTURE.id, NPC_ADJUST_POSTURE),
            Map.entry(INFORMANT_IDLE.id, INFORMANT_IDLE),
            Map.entry(NPC_GREET_NOD.id, NPC_GREET_NOD),
            Map.entry(NPC_TRADE_OPEN.id, NPC_TRADE_OPEN),
            Map.entry(NPC_DEAL_COMPLETE.id, NPC_DEAL_COMPLETE));

    public record CorpsePlacement(Vec3d pos, double yaw) {
    }

    public static CorpsePlacement computeCorpsePlacementForLooter(Vec3d looterPos, double looterYaw, double diagYaw) {
        double corpseYaw = looterYaw + diagYaw;
        double chestTargetX = looterPos.x() + Math.sin(looterYaw) * 0.52;
        double chestTargetZ = looterPos.z() + Math.cos(looterYaw) * 0.52;
        double chestOffX = -Math.sin(corpseYaw) * 0.41;
        double chestOffZ = -Math.cos(corpseYaw) * 0.41;
        return new CorpsePlacement(new Vec3d(chestTargetX - chestOffX, looterPos.y(), chestTargetZ - chestOffZ), corpseYaw);
    }

    public static WorldTransforms buildFallenNpcWorld(Vec3d position, double yaw, SurfaceSampler terrain) {
        SkeletonPose pose = new SkeletonPose();
        double gy = terrain != null ? terrain.heightAt(position.x(), position.z(), position.y()) : position.y();
        double supineY = gy + 2.15 * HumanoidSkeleton.MC_PX;

        pose.setOffset(HumanoidSkeleton.ROOT, position.x(), 0.0, position.z());
        pose.setRot(HumanoidSkeleton.ROOT, Quatd.fromAxisAngle(Vec3d.UP, yaw));
        pose.setOffset(HumanoidSkeleton.PELVIS, 0.0, supineY - HumanoidSkeleton.PELVIS_HEIGHT, 0.0);
        pose.setEuler(HumanoidSkeleton.PELVIS, -Math.PI * 0.5, 0.0, 0.06);
        pose.setEuler(HumanoidSkeleton.SPINE, 0.04, 0.03, -0.04);
        pose.setEuler(HumanoidSkeleton.CHEST, 0.04, -0.04, 0.03);
        pose.setEuler(HumanoidSkeleton.NECK, -0.06, 0.16, 0.08);
        pose.setEuler(HumanoidSkeleton.HEAD, -0.08, 0.28, 0.14);
        pose.setEuler(HumanoidSkeleton.CLAVICLE_L, 0.0, 0.0, 0.08);
        pose.setEuler(HumanoidSkeleton.UPPER_ARM_L, -0.10, 0.12, 0.72);
        pose.setEuler(HumanoidSkeleton.FOREARM_L, -0.42, -0.28, 0.0);
        pose.setEuler(HumanoidSkeleton.HAND_L, 0.08, 0.0, 0.12);
        pose.setEuler(HumanoidSkeleton.CLAVICLE_R, 0.0, 0.0, -0.06);
        pose.setEuler(HumanoidSkeleton.UPPER_ARM_R, -0.08, -0.10, -0.44);
        pose.setEuler(HumanoidSkeleton.FOREARM_R, -0.28, 0.34, 0.0);
        pose.setEuler(HumanoidSkeleton.HAND_R, 0.06, 0.0, -0.10);
        pose.setEuler(HumanoidSkeleton.THIGH_L, -0.22, 0.08, 0.16);
        pose.setEuler(HumanoidSkeleton.SHIN_L, 0.36, 0.0, 0.0);
        pose.setEuler(HumanoidSkeleton.FOOT_L, 0.38, 0.0, 0.08);
        pose.setEuler(HumanoidSkeleton.THIGH_R, -0.05, -0.06, -0.10);
        pose.setEuler(HumanoidSkeleton.SHIN_R, 0.10, 0.0, 0.0);
        pose.setEuler(HumanoidSkeleton.FOOT_R, 0.44, 0.0, -0.06);
        return HumanoidSkeleton.computeWorldTransforms(pose);
    }
}
