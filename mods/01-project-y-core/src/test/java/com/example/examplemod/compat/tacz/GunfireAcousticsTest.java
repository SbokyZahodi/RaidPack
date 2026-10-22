package com.example.examplemod.compat.tacz;

/** Pure distance curve regression: no world, client or audio device. */
public final class GunfireAcousticsTest {
    public static void main(String[] args) {
        require(GunfireAcoustics.HEARING_DISTANCE == 124, "raid gunfire hearing range is 124 blocks");
        float previous = GunfireAcoustics.volume(0);
        require(previous > .8F && previous <= 1, "close gunfire keeps its attack");
        require(GunfireAcoustics.volume(16) == previous, "near field keeps a stable level");
        for (int distance = 17; distance <= GunfireAcoustics.HEARING_DISTANCE; distance++) {
            float gain = GunfireAcoustics.volume(distance);
            require(gain >= 0 && gain < previous, "gain falls continuously with distance: " + distance);
            previous = gain;
        }
        require(GunfireAcoustics.volume(70) > 0 && GunfireAcoustics.volume(70) < .3F,
                "mid-distance reports are audible and substantially quieter");
        require(GunfireAcoustics.volume(97) > 0 && GunfireAcoustics.volume(97) < .1F,
                "far reports recede into the background");
        require(GunfireAcoustics.volume(123) > 0 && GunfireAcoustics.volume(123) < .0001F,
                "hearing boundary fades without an abrupt cut");
        for (double distance : new double[] {124, 125, 384, 500, Double.NaN, Double.POSITIVE_INFINITY})
            require(GunfireAcoustics.volume(distance) == 0, "outside/invalid distance is silent");
        System.out.println("Gunfire acoustics: monotonic distance fade, near field, distant level and hearing boundary passed (no Minecraft/audio started).");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
