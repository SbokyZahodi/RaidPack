package com.example.examplemod.client;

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
        try (var input = ContaminationSoundProfileTest.class.getResourceAsStream("/assets/examplemod/sounds.json")) {
            check(input != null, "sound manifest exists");
            var json = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
            for (String event : new String[]{"geiger_click", "contamination_bio", "contamination_psi"}) {
                var sounds = json.getAsJsonObject(event).getAsJsonArray("sounds");
                int expected = event.equals("geiger_click") ? 8 : event.equals("contamination_psi") ? 2 : 1;
                check(sounds.size() == expected, event + " has all source recordings");
                for (var value : sounds) {
                    String id = value.getAsString();
                    check(id.startsWith("examplemod:contamination/"), event + " uses imported recordings");
                    String path = "/assets/examplemod/sounds/" + id.substring("examplemod:".length()) + ".ogg";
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

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
