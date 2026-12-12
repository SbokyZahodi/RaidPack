package com.raidpack.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Offline: rain wind/shelter mix curves, distant thunder cadence, and sound resources. */
public final class RainStormAudioProfileTest {
    public static void main(String[] args) {
        check(RainStormAudioProfile.compute(0.0F, true, true, 15, 0, 1.0F, false)
                .equals(RainStormAudioProfile.Targets.SILENT), "dry weather must be silent");
        check(RainStormAudioProfile.compute(0.85F, true, true, 15, 0, 1.0F, true)
                .equals(RainStormAudioProfile.Targets.SILENT), "blowout must silence rain storm layers");
        check(RainStormAudioProfile.compute(0.85F, true, false, 15, 0, 1.0F, false)
                .equals(RainStormAudioProfile.Targets.SILENT), "non-rain biome must stay silent");

        RainStormAudioProfile.Targets drizzle =
                RainStormAudioProfile.compute(0.40F, true, true, 15, 0, 1.0F, false);
        check(drizzle.windTreesVolume() > 0.15F, "tree wind should be audible in drizzle");
        check(drizzle.windStormVolume() == 0.0F, "heavy storm wind should stay silent in light drizzle");
        check(drizzle.windShelterVolume() == 0.0F, "shelter wind should stay off outdoors");
        check(drizzle.thunderAudibility() == 1.0F, "distant thunder is eligible in drizzle");

        RainStormAudioProfile.Targets downpour =
                RainStormAudioProfile.compute(0.85F, true, true, 15, 0, 1.0F, false);
        check(downpour.windTreesVolume() > drizzle.windTreesVolume(), "tree wind grows in heavy rain");
        check(downpour.windStormVolume() > 0.20F, "open storm wind engages in heavy rain");
        check(downpour.windShelterVolume() == 0.0F, "shelter wind stays off outdoors in heavy rain");
        check(downpour.thunderAudibility() == 1.0F, "distant thunder is full strength outdoors");

        RainStormAudioProfile.Targets indoors =
                RainStormAudioProfile.compute(0.85F, false, true, 2, 5, 1.0F, false);
        check(indoors.windTreesVolume() == 0.0F, "tree wind silenced inside closed room");
        check(indoors.windStormVolume() == 0.0F, "open storm wind silenced inside closed room");
        check(indoors.windShelterVolume() > 0.25F, "muffled shelter wind audible inside surface building");
        check(indoors.thunderAudibility() > 0.5F && indoors.thunderAudibility() < 0.8F,
                "distant thunder softened indoors");

        RainStormAudioProfile.Targets porch =
                RainStormAudioProfile.compute(0.85F, false, true, 13, 3, 1.0F, false);
        check(porch.windTreesVolume() > 0.05F, "porch blends some outdoor tree wind");
        check(porch.windShelterVolume() > 0.15F, "porch keeps shelter wind presence");
        check(porch.thunderAudibility() > 0.7F, "porch keeps strong thunder audibility");

        RainStormAudioProfile.Targets bunker =
                RainStormAudioProfile.compute(0.85F, false, true, 0, 24, 1.0F, false);
        check(bunker.equals(RainStormAudioProfile.Targets.SILENT), "deep underground fades to silence");

        int drizzleDelay = RainStormAudioProfile.nextThunderDelayTicks(0.40F, 0.5F);
        int rainDelay = RainStormAudioProfile.nextThunderDelayTicks(0.85F, 0.5F);
        check(rainDelay < drizzleDelay, "heavy rain rolls distant thunder more often than drizzle");

        float drizzleVol = RainStormAudioProfile.thunderVolume(0.40F, 1.0F, 0.5F);
        float rainVol = RainStormAudioProfile.thunderVolume(0.85F, 1.0F, 0.5F);
        check(rainVol > drizzleVol, "heavy rain distant thunder is stronger than in drizzle");
        check(RainStormAudioProfile.thunderVolume(0.20F, 1.0F, 0.5F) == 0.0F,
                "very light rain below threshold plays no thunder");

        float minMod = Float.POSITIVE_INFINITY;
        float maxMod = Float.NEGATIVE_INFINITY;
        for (long t = 0; t < 2000; t += 7) {
            float mod = RainStormAudioProfile.gustModulation(t);
            minMod = Math.min(minMod, mod);
            maxMod = Math.max(maxMod, mod);
        }
        check(minMod >= 0.75F && maxMod <= 1.12F, "gust wave stays within gentle bounds");

        verifyManifestAndResources();
        System.out.println("Rain storm audio: 6 new resources, outdoor/shelter/underground profiles and thunder cadence verified.");
    }

    private static void verifyManifestAndResources() {
        try (var input = RainStormAudioProfileTest.class.getResourceAsStream("/assets/raidpack/sounds.json")) {
            check(input != null, "sound manifest exists");
            var json = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
            String[] events = {
                    "rain_wind_trees_loop",
                    "rain_wind_storm_loop",
                    "rain_wind_shelter_loop",
                    "rain_thunder_distant"
            };
            for (String event : events) {
                var sounds = json.getAsJsonObject(event).getAsJsonArray("sounds");
                int expected = event.equals("rain_thunder_distant") ? 3 : 1;
                check(sounds.size() == expected, event + " has expected clip count");
                for (JsonElement element : sounds) {
                    String id = element.isJsonObject()
                            ? element.getAsJsonObject().get("name").getAsString()
                            : element.getAsString();
                    check(id.startsWith("raidpack:weather/"), event + " uses weather assets");
                    String path = "/assets/raidpack/sounds/" + id.substring("raidpack:".length()) + ".ogg";
                    try (var audio = RainStormAudioProfileTest.class.getResourceAsStream(path)) {
                        check(audio != null && audio.readNBytes(4).length == 4, path + " exists and is non-empty");
                    }
                }
            }
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
