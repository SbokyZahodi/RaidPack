package com.raidpack.client;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Offline: detector cadence, psi volume and runtime sound resource bindings. */
public final class ContaminationSoundProfileTest {
    public static void main(String[] args) {
        check(ContaminationSoundProfile.bioIntervalTicks(0) == 0, "clean bio must be silent");
        check(ContaminationSoundProfile.psiVolume(0) == 0.0F, "clean psi must be silent");
        check(ContaminationSoundProfile.bioIntervalTicks(1) == 18, "low bio uses the 2019 slow cadence");
        check(ContaminationSoundProfile.bioIntervalTicks(1000) == 10, "high bio uses the 2019 fast cadence");
        int previousInterval = 18;
        float previousPitch = 0.90F;
        float previousVolume = 0.0F;
        for (int dose = 1; dose <= 1000; dose++) {
            int interval = ContaminationSoundProfile.bioIntervalTicks(dose);
            float pitch = ContaminationSoundProfile.bioPitch(dose);
            float volume = ContaminationSoundProfile.psiVolume(dose);
            check(interval <= previousInterval && interval >= 10, "bio cadence must increase with dose");
            check(pitch >= previousPitch && pitch <= 0.99F, "bio pitch must rise within bounds");
            check(volume >= previousVolume && volume <= 0.55F, "psi voice gain must rise within bounds");
            previousInterval = interval;
            previousPitch = pitch;
            previousVolume = volume;
        }
        check(ContaminationSoundProfile.bioIntervalTicks(1001) == 10, "bio clamps above maximum");
        check(ContaminationSoundProfile.psiVolume(-1) == 0.0F, "negative psi stays silent");
        check(ContaminationSoundProfile.psiVolume(1) > 0.0F && ContaminationSoundProfile.psiVolume(1) <= 0.04F,
                "low psi starts gently without drowning ambience");
        check(ContaminationSoundProfile.psiVolume(200) < 0.15F,
                "damage-threshold psi stays moderate before high buildup");
        check(Math.abs(ContaminationSoundProfile.psiVolume(1000) - ContaminationSoundProfile.PSI_MAX_VOLUME) < 1e-5F,
                "max psi reaches full volume");
        checkProximityProfiles();
        try (var input = ContaminationSoundProfileTest.class.getResourceAsStream("/assets/raidpack/sounds.json")) {
            check(input != null, "sound manifest exists");
            var json = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
            for (String event : new String[]{"geiger_click", "contamination_bio", "contamination_psi"}) {
                var sounds = json.getAsJsonObject(event).getAsJsonArray("sounds");
                int expected = event.equals("geiger_click") ? 8 : event.equals("contamination_psi") ? 2 : 1;
                check(sounds.size() == expected, event + " has all source recordings");
                for (var value : sounds) {
                    String id = value.getAsString();
                    check(id.startsWith("raidpack:contamination/"), event + " uses imported recordings");
                    String path = "/assets/raidpack/sounds/" + id.substring("raidpack:".length()) + ".ogg";
                    try (var audio = ContaminationSoundProfileTest.class.getResourceAsStream(path)) {
                        check(audio != null && audio.readNBytes(4).length == 4, path + " exists");
                    }
                }
            }
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        System.out.println("Contamination sounds: 11 resources, monotonic dose profiles and silence verified offline.");
    }

    private static void checkProximityProfiles() {
        check(ContaminationProximity.proximityForDistance(Double.POSITIVE_INFINITY) == 0.0F,
                "infinite distance stays silent");
        check(ContaminationProximity.proximityForDistance(Double.NaN) == 0.0F,
                "NaN distance stays silent");
        check(ContaminationProximity.proximityForDistance(ContaminationProximity.WARNING_DISTANCE) == 0.0F,
                "outer warning edge starts silent");
        check(ContaminationProximity.proximityForDistance(ContaminationProximity.WARNING_DISTANCE + 0.5D) == 0.0F,
                "beyond warning range stays silent");
        check(ContaminationProximity.proximityForDistance(0.0D) == 1.0F,
                "at border proximity reaches 1.0");
        check(ContaminationProximity.proximityForDistance(-1.0D) == 1.0F,
                "inside border clamps to 1.0");
        float prevProx = 0.0F;
        for (int step = 29; step >= 0; step--) {
            double dist = step * 0.1D;
            float p = ContaminationProximity.proximityForDistance(dist);
            check(p > prevProx && p <= 1.0F, "proximity must grow monotonically toward border");
            prevProx = p;
        }

        check(ContaminationSoundProfile.bioIntervalTicks(0, 0.0F) == 0, "clean bio with no proximity stays silent");
        check(ContaminationSoundProfile.bioVolume(0, 0.0F) == 0.0F, "clean bio volume is zero");
        check(ContaminationSoundProfile.geigerIntervalMs(0, 0.0F) == 0L, "clean geiger with no proximity stays silent");
        check(ContaminationSoundProfile.geigerVolume(0, 0.0F) == 0.0F, "clean geiger volume is zero");

        int prevBioInt = 28;
        float prevBioPitch = 0.84F;
        float prevBioVol = 0.24F;
        long prevGeigerInt = 1500L;
        float prevGeigerVol = 0.34F;
        for (int step = 1; step <= 100; step++) {
            float p = step / 100.0F;
            int bioInt = ContaminationSoundProfile.bioIntervalTicks(0, p);
            float bioPitch = ContaminationSoundProfile.bioPitch(0, p);
            float bioVol = ContaminationSoundProfile.bioVolume(0, p);
            long geigerInt = ContaminationSoundProfile.geigerIntervalMs(0, p);
            float geigerVol = ContaminationSoundProfile.geigerVolume(0, p);
            check(bioInt <= prevBioInt && bioInt >= 18, "bio approach cadence must tighten to 18 ticks");
            check(bioPitch >= prevBioPitch && bioPitch <= 0.9001F, "bio approach pitch must rise to 0.90");
            check(bioVol >= prevBioVol && bioVol <= ContaminationSoundProfile.BIO_VOLUME,
                    "bio approach volume must rise without exceeding dose volume");
            check(geigerInt <= prevGeigerInt && geigerInt >= ContaminationSoundProfile.GEIGER_CALM_INTERVAL_MS,
                    "geiger approach cadence must tighten to calm dose cadence");
            check(geigerVol >= prevGeigerVol && geigerVol <= ContaminationSoundProfile.GEIGER_VOLUME,
                    "geiger approach volume must rise without exceeding dose volume");
            prevBioInt = bioInt;
            prevBioPitch = bioPitch;
            prevBioVol = bioVol;
            prevGeigerInt = geigerInt;
            prevGeigerVol = geigerVol;
        }
        check(ContaminationSoundProfile.bioIntervalTicks(0, 1.0F) == ContaminationSoundProfile.bioIntervalTicks(1),
                "bio border cadence must meet dose=1 seamlessly");
        check(ContaminationSoundProfile.geigerIntervalMs(0, 1.0F) == ContaminationSoundProfile.GEIGER_CALM_INTERVAL_MS,
                "geiger border cadence must meet calm dose seamlessly");
        check(ContaminationSoundProfile.bioIntervalTicks(500, 1.0F) == ContaminationSoundProfile.bioIntervalTicks(500),
                "actual bio dose takes precedence over proximity");
        check(ContaminationSoundProfile.geigerIntervalMs(1000, 0.0F) == ContaminationSoundProfile.GEIGER_PANIC_INTERVAL_MS,
                "actual radiation dose still drives panic cadence");
        check(ContaminationSoundProfile.geigerVolume(10, 0.1F) == ContaminationSoundProfile.GEIGER_VOLUME,
                "actual radiation dose uses full geiger volume");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
