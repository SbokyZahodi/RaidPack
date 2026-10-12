package com.example.examplemod.medical;

/** Normalized treatment choreography shared by both camera perspectives. */
public final class MedkitUseSequence {
    public record Point(float x, float y, float z) {
        public Point offset(float x, float y, float z) {
            return new Point(this.x + x, this.y + y, this.z + z);
        }
    }

    public record Pose(Point kit, Point workingHand, float open, float reach,
                       float extract, float treat, float press, float close, float lower) {
        public boolean dressingVisible() {
            return extract > 0.0F && close < 1.0F;
        }
    }

    private MedkitUseSequence() {
    }

    public static Pose at(float progress) {
        float open = phase(progress, 0.12F, 0.25F);
        float reach = phase(progress, 0.25F, 0.33F);
        float extract = phase(progress, 0.33F, 0.43F);
        float treat = phase(progress, 0.43F, 0.54F);
        float close = phase(progress, 0.80F, 0.91F);
        float lower = phase(progress, 0.91F, 1.0F);
        // Two distinct compressions, with stillness before and after contact.
        float press = pulse(progress, 0.55F, 0.60F, 0.65F)
                + pulse(progress, 0.67F, 0.72F, 0.78F);
        Point kit = new Point(0.20F, -0.43F, -0.92F);
        kit = mix(kit, new Point(0.32F, -0.62F, -0.83F), treat * (1.0F - close));
        kit = kit.offset(lower * 0.16F, -lower * 0.42F, lower * 0.10F);
        Point hand = mix(new Point(-0.18F, -0.39F, -0.83F),
                new Point(0.14F, -0.30F, -0.92F), open);
        hand = mix(hand, new Point(0.13F, -0.39F, -0.91F), reach);
        hand = mix(hand, new Point(-0.06F, -0.24F, -0.82F), extract);
        hand = mix(hand, new Point(0.18F, -0.43F - press * 0.018F, -0.73F), treat);
        hand = mix(hand, new Point(0.14F, -0.30F, -0.92F), close);
        hand = hand.offset(-lower * 0.32F, -lower * 0.55F, lower * 0.12F);
        return new Pose(kit, hand, open * (1.0F - close), reach, extract, treat,
                press, close, lower);
    }

    public static Point mix(Point from, Point to, float amount) {
        return new Point(from.x + (to.x - from.x) * amount,
                from.y + (to.y - from.y) * amount, from.z + (to.z - from.z) * amount);
    }

    private static float pulse(float progress, float start, float peak, float end) {
        return phase(progress, start, peak) * (1.0F - phase(progress, peak, end));
    }

    private static float phase(float progress, float start, float end) {
        float value = Math.max(0.0F, Math.min(1.0F, (progress - start) / (end - start)));
        return value * value * (3.0F - 2.0F * value);
    }
}
