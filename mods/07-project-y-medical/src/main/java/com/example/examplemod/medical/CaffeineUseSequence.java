package com.example.examplemod.medical;

/** Shared timing and camera-space trajectory for the blister / palm / mouth sequence. */
public final class CaffeineUseSequence {
    public static final int POP_TICK = 12;
    public static final int SWALLOW_TICK = 31;
    public static final float DROP_START = POP_TICK / (float) MedicalBalance.CAFFEINE_USE_TICKS;
    public static final float DROP_END = 0.42F;
    public static final float TOSS_START = 0.70F;
    public static final float TOSS_END = 0.80F;

    public record Point(float x, float y, float z) {
        public Point offset(float x, float y, float z) {
            return new Point(this.x + x, this.y + y, this.z + z);
        }
    }

    public record Pose(Point pack, Point palm, Point tablet, float press, float lift,
                       float toss, float lower, boolean tabletVisible) {
    }

    private CaffeineUseSequence() {
    }

    public static Pose at(float progress) {
        float bring = phase(progress, 0.0F, 0.18F);
        float press = phase(progress, 0.22F, DROP_START)
                * (1.0F - phase(progress, DROP_END, 0.50F));
        float retract = phase(progress, DROP_END, 0.59F);
        float lift = phase(progress, 0.48F, TOSS_START);
        float toss = phase(progress, TOSS_START, TOSS_END);
        float lower = phase(progress, 0.84F, 1.0F);
        Point pack = mix(new Point(0.56F, -0.52F, -0.72F),
                new Point(0.02F, -0.27F, -0.76F), bring);
        pack = mix(pack, new Point(0.44F, -0.52F - lower * 0.28F, -0.70F), retract);
        pack = pack.offset(0.0F, -press * 0.035F, 0.0F);
        Point palm = mix(new Point(-0.14F, -0.46F, -0.72F),
                new Point(-0.04F, -0.16F, -0.30F), lift);
        palm = palm.offset(toss * 0.025F, toss * 0.06F, toss * 0.04F);
        palm = mix(palm, new Point(-0.32F, -0.80F, -0.55F), lower);
        Point tablet;
        if (progress < DROP_END) {
            tablet = mix(pack.offset(-0.08F, -0.04F, 0.0F), palm.offset(0.0F, 0.08F, 0.0F),
                    phase(progress, DROP_START, DROP_END));
        } else {
            // Remain on the receiving palm, then leave it on an arc toward the mouth.
            tablet = mix(palm.offset(0.0F, 0.08F, 0.0F), new Point(0.0F, 0.04F, -0.13F), toss);
            tablet = tablet.offset(0.0F, (float) Math.sin(Math.PI * toss) * 0.055F, 0.0F);
        }
        return new Pose(pack, palm, tablet, press, lift, toss, lower,
                progress >= DROP_START && progress < TOSS_END);
    }

    public static Point mix(Point from, Point to, float amount) {
        return new Point(from.x + (to.x - from.x) * amount,
                from.y + (to.y - from.y) * amount, from.z + (to.z - from.z) * amount);
    }

    private static float phase(float progress, float start, float end) {
        float value = Math.max(0.0F, Math.min(1.0F, (progress - start) / (end - start)));
        return value * value * (3.0F - 2.0F * value);
    }
}
