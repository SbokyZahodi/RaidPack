package com.example.examplemod.atmosphere;

/** Audio-side sampling of the Hysteria puddle mask, without a GPU readback. */
public record RainPuddleProfile(float wettingSeconds, float dryingSeconds, float coverage, Mask mask) {
    public static final RainPuddleProfile OUTDOOR = new RainPuddleProfile(7.0F, 30.0F, 0.75F, null);

    public float advance(float wetness, float rain, float elapsedSeconds) {
        float halfLife = rain > wetness ? wettingSeconds : dryingSeconds;
        if (halfLife <= 0.0F) return rain;
        float change = (float) -Math.expm1(-Math.log(2.0) * elapsedSeconds / halfLife);
        return wetness + (rain - wetness) * change;
    }

    public float amount(float wetness, double x, double z, int skyLight, int blockLight) {
        float sky = skyLight / 15.0F;
        float torch = blockLight / 15.0F;
        float pattern = mask == null ? 1.0F : mask.coverage(x, z);
        return coverage * pattern * wetness * sky * sky * sky * sky * sky * (1.0F - torch * torch * torch);
    }

    public record Mask(int width, int height, byte[] alpha) {
        public float coverage(double worldX, double worldZ) {
            double x = worldX * 0.025 * width - 0.5;
            double y = worldZ * 0.025 * height - 0.5;
            int x0 = (int) Math.floor(x);
            int y0 = (int) Math.floor(y);
            float top = lerp(alpha(x0, y0), alpha(x0 + 1, y0), (float) (x - x0));
            float bottom = lerp(alpha(x0, y0 + 1), alpha(x0 + 1, y0 + 1), (float) (x - x0));
            float noise = lerp(top, bottom, (float) (y - y0));
            return Math.max(0.0F, Math.min(1.0F, (noise - 0.45F) / 0.10F));
        }

        private float alpha(int x, int y) {
            int texel = Math.floorMod(y, height) * width + Math.floorMod(x, width);
            return Byte.toUnsignedInt(alpha[texel]) / 255.0F;
        }

        private static float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }
    }
}
