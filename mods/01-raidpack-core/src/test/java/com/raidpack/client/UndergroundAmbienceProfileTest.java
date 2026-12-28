package com.raidpack.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Offline: underground laboratory/bunker geometry classification, X-18 mix curves,
 * frog/surface-leak filter, spatial one-shot scheduling, and OGG resource verification.
 */
public final class UndergroundAmbienceProfileTest {
    public static void main(String[] args) {
        testEnvironmentClassification();
        testLeakSoundFiltering();
        testMixAndYieldCurves();
        testOneShotScheduling();
        testAmbientSoundsBridgeSafeStopAll();
        verifyManifestAndResources();
        System.out.println("Underground ambience: 25 resources, lab/bunker detector, frog filter, safe AmbientSounds flush, and X-18 mix verified.");
    }

    private static void testEnvironmentClassification() {
        // Open surface and courtyards must stay surface.
        var courtyard = UndergroundAmbienceProfile.classifyEnvironment(
                true, false, false, 15, 15, 0, 0, 0, -1);
        check(courtyard.targetWeight() == 0.0F && !courtyard.suppressSurface(),
                "open courtyard must remain surface");

        // Large surface hangar/depot (e.g. Svalka Depot: tall roof 24m above, single-block roof, no earth).
        var depot = UndergroundAmbienceProfile.classifyEnvironment(
                true, false, false, 0, 0, 24, 1, 0, 7);
        check(depot.targetWeight() == 0.0F,
                "large single-roof surface hangar/depot must not trigger underground ambience");

        // Multi-storey surface building ground floor (thick floors above, but at street level and no earth).
        var surfaceBldg = UndergroundAmbienceProfile.classifyEnvironment(
                true, false, false, 2, 3, 15, 7, 0, -1);
        check(surfaceBldg.targetWeight() == 0.0F,
                "surface multi-storey building must not trigger underground ambience");

        // Safe zone hides X-18 horror ambience even below ground.
        var safeBunker = UndergroundAmbienceProfile.classifyEnvironment(
                true, true, true, 0, 0, 15, 10, 8, 12);
        check(safeBunker.targetWeight() == 0.0F,
                "safe zone must never trigger X-18 underground ambience");

        // NII Agroprom upper lab tier (Y=62 under Y=70 yard, 4 solid blocks, 3 earth).
        var niiUpper = UndergroundAmbienceProfile.classifyEnvironment(
                true, false, true, 0, 0, 8, 4, 3, 8);
        check(niiUpper.targetWeight() >= 0.95F && niiUpper.suppressSurface() && niiUpper.labCharacter(),
                "NII upper lab must engage full underground lab ambience");

        // NII upper north stairs bottom (concrete slabs overhead, no earth, 6m below yard).
        var niiStairs = UndergroundAmbienceProfile.classifyEnvironment(
                true, false, false, 0, 1, 6, 5, 0, 6);
        check(niiStairs.targetWeight() >= 0.90F && niiStairs.suppressSurface(),
                "NII upper stairs under concrete slab must engage underground ambience");

        // NII lower main hall (Y=49, 21m roof, 17 solid, 16 earth, 19m below terrain).
        var niiLower = UndergroundAmbienceProfile.classifyEnvironment(
                true, false, true, 0, 0, 21, 17, 16, 19);
        check(niiLower.targetWeight() == 1.0F && niiLower.depthIntensity() > niiUpper.depthIntensity(),
                "NII lower lab must reach deeper intensity than upper tier");

        // Agroprom hillside tunnel (earth overburden directly overhead even when slope dips nearby).
        var tunnel = UndergroundAmbienceProfile.classifyEnvironment(
                true, false, false, 0, 0, 6, 4, 4, 2);
        check(tunnel.targetWeight() >= 0.95F && tunnel.suppressSurface(),
                "earth-covered hillside tunnel must engage underground ambience");

        // B-12 forest bunker, Granit bunker, Svalka RES T-tunnel, X-18 underground bunker.
        var b12 = UndergroundAmbienceProfile.classifyEnvironment(true, false, false, 0, 0, 12, 9, 7, 11);
        var granit = UndergroundAmbienceProfile.classifyEnvironment(true, false, false, 0, 0, 22, 16, 15, 17);
        var resTunnel = UndergroundAmbienceProfile.classifyEnvironment(true, false, true, 0, 0, 8, 4, 3, 8);
        var x18 = UndergroundAmbienceProfile.classifyEnvironment(true, false, false, 0, 0, 10, 9, 6, 10);
        check(b12.targetWeight() >= 0.95F && granit.targetWeight() >= 0.95F
                && resTunnel.targetWeight() >= 0.95F && x18.targetWeight() >= 0.95F,
                "all underground bunkers and tunnels must engage underground ambience");

        // Region descriptor matching.
        check(UndergroundAmbienceProfile.isUndergroundRegionDescriptor("agroprom_nii_lab_rad", "anomaly_zone_electra"),
                "NII lab region id recognized");
        check(UndergroundAmbienceProfile.isUndergroundRegionDescriptor("granit_dungeon_lab", "underground_lab"),
                "Granit dungeon region recognized");
        check(UndergroundAmbienceProfile.isUndergroundRegionDescriptor("svalka_res_tunnel_rad_t2", "anomaly_zone_electra_t2"),
                "RES tunnel region id recognized");
        check(UndergroundAmbienceProfile.isUndergroundRegionDescriptor("custom_01", "underground_lab"),
                "generic underground_lab type recognized");
        check(!UndergroundAmbienceProfile.isUndergroundRegionDescriptor("svalka_carousel_dense", "anomaly_zone_carousel_dense_t2"),
                "surface anomaly zone not misclassified as underground");

        // Immediate single-column subterranean detection (tick 1 teleport, safe-zone bunkers, spectator).
        check(!UndergroundAmbienceProfile.isSubterraneanImmediate(false, 15, 0, 0, 0),
                "open surface must not trigger immediate subterranean flag");
        check(!UndergroundAmbienceProfile.isSubterraneanImmediate(false, 0, 24, 1, 0),
                "surface hangar single-block roof must not trigger immediate subterranean flag");
        check(!UndergroundAmbienceProfile.isSubterraneanImmediate(false, 0, 6, 2, 0),
                "shallow 2-layer surface roof must not trigger immediate subterranean flag");
        check(UndergroundAmbienceProfile.isSubterraneanImmediate(true, 0, 33, 30, 29),
                "Granit dungeon must trigger immediate subterranean flag on tick 1");
        check(UndergroundAmbienceProfile.isSubterraneanImmediate(false, 0, 12, 9, 7),
                "unmarked buried bunker must trigger immediate subterranean flag");
    }

    private static void testLeakSoundFiltering() {
        // Cave frogs are always blocked.
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("ambientsounds", "animals.frog-cave1", 15, 0.0F),
                "cave frogs must always be blocked");
        // Swamp frogs blocked indoors/underground, allowed outdoors.
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("ambientsounds", "animals.frog1", 0, 0.0F),
                "swamp frogs blocked in closed indoor/underground spaces");
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("ambientsounds", "animals.frog2", 3, 0.8F),
                "swamp frogs blocked underground");
        check(!UndergroundAmbienceProfile.shouldBlockWorldSound("ambientsounds", "animals.frog1", 15, 0.0F),
                "swamp frogs remain allowed outdoors in open marsh");
        // AmbientSounds crows and outdoor birds blocked inside dark rooms/bunkers and underground, allowed outdoors.
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("ambientsounds", "animals.crow", 0, 0.0F),
                "AmbientSounds crows blocked inside dark enclosed rooms/bunkers even before full ramp");
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("ambientsounds", "animals.crow", 0, 0.0F, true),
                "AmbientSounds crows blocked immediately when physically underground");
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("ambientsounds", "animals.bird-ambience1", 2, 0.0F),
                "AmbientSounds forest birds blocked inside sealed dark interiors");
        check(!UndergroundAmbienceProfile.shouldBlockWorldSound("ambientsounds", "animals.crow", 15, 0.0F),
                "AmbientSounds crows remain allowed outdoors");
        // RaidPack distant crows and roars blocked underground and immediately on physical burial, allowed outdoors.
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("raidpack", "blowout_crows", 0, 0.8F),
                "RaidPack distant crows blocked when underground immersion is active");
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("raidpack", "blowout_crows", 0, 0.0F, true),
                "RaidPack distant crows blocked immediately when physically underground");
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("raidpack", "zone_distant_roar", 0, 0.0F, true),
                "RaidPack distant roars blocked immediately when physically underground");
        check(!UndergroundAmbienceProfile.shouldBlockWorldSound("raidpack", "blowout_crows", 15, 0.0F, false),
                "RaidPack distant crows allowed outdoors");
        // AmbientSounds cave loops blocked; outdoor wind blocked underground but allowed outside.
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("ambientsounds", "cave.cave1", 15, 0.0F),
                "AmbientSounds cave loops must be blocked");
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("ambientsounds", "wind.light-wind", 0, 0.7F),
                "surface wind blocked deep underground");
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("ambientsounds", "wind.light-wind", 0, 0.0F, true),
                "surface wind blocked immediately when physically underground");
        check(!UndergroundAmbienceProfile.shouldBlockWorldSound("ambientsounds", "wind.light-wind", 15, 0.0F),
                "surface wind allowed outdoors");
        // Vanilla cave stingers blocked underground.
        check(UndergroundAmbienceProfile.shouldBlockWorldSound("minecraft", "ambient.cave", 0, 0.8F),
                "vanilla minecraft cave stingers blocked underground");
        // Gameplay sounds never blocked.
        check(!UndergroundAmbienceProfile.shouldBlockWorldSound("raidpack", "geiger_click", 0, 1.0F, true),
                "geiger clicks never blocked");
        check(!UndergroundAmbienceProfile.shouldBlockWorldSound("tacz", "gun", 0, 1.0F, true),
                "gunfire never blocked");
    }

    private static void testMixAndYieldCurves() {
        check(UndergroundAmbienceProfile.computeMix(0.0F, 0.0F, false, 100L, false, false, 0.0F)
                .equals(UndergroundAmbienceProfile.MixTargets.SILENT), "surface mix must be silent");

        var shallow = UndergroundAmbienceProfile.computeMix(0.95F, 0.30F, false, 100L, false, false, 0.0F);
        var deepLab = UndergroundAmbienceProfile.computeMix(1.0F, 0.95F, true, 100L, false, false, 0.0F);
        var blowoutStrike = UndergroundAmbienceProfile.computeMix(1.0F, 0.95F, true, 100L, true, true, 0.0F);
        var combat = UndergroundAmbienceProfile.computeMix(1.0F, 0.95F, true, 100L, false, false, 0.85F);
        check(shallow.roomVolume() > 0.50F && shallow.droneVolume() == 0.0F && shallow.oneShotScale() > 0.50F,
                "shallow underground engages single-stream concrete bed and spatial cues");
        check(deepLab.roomVolume() > shallow.roomVolume() && deepLab.droneVolume() == 0.0F
                        && deepLab.oneShotScale() > shallow.oneShotScale(),
                "deep underground lab strengthens concrete bed and spatial cue presence");
        check(blowoutStrike.roomVolume() > 0.0F && blowoutStrike.roomVolume() < deepLab.roomVolume() * 0.50F
                        && blowoutStrike.oneShotScale() == 0.0F,
                "blowout strike ducks concrete bed and suppresses random spatial one-shots");
        check(combat.roomVolume() < deepLab.roomVolume() && combat.oneShotScale() < deepLab.oneShotScale(),
                "active combat tension ducks underground ambience so gunfire and footsteps stay clear");

        check(UndergroundAmbienceProfile.surfaceRainScale(0.0F) == 1.0F,
                "surface rain untouched above ground");
        check(UndergroundAmbienceProfile.surfaceRainScale(0.85F) == 0.0F,
                "surface rain muted inside underground labs");

        float ramped = UndergroundAmbienceProfile.stepWeight(0.0F, 1.0F);
        check(ramped > 0.0F && ramped < 0.05F, "immersion weight ramps smoothly instead of popping");
    }

    private static void testOneShotScheduling() {
        Set<UndergroundAmbienceProfile.OneShotFamily> shallowSeen = EnumSet.noneOf(UndergroundAmbienceProfile.OneShotFamily.class);
        Set<UndergroundAmbienceProfile.OneShotFamily> deepSeen = EnumSet.noneOf(UndergroundAmbienceProfile.OneShotFamily.class);
        for (int i = 0; i < 100; i++) {
            float u = i / 99.0F;
            shallowSeen.add(UndergroundAmbienceProfile.pickOneShotFamily(0.48F, 0.25F, false, null, u));
            deepSeen.add(UndergroundAmbienceProfile.pickOneShotFamily(1.0F, 0.95F, true, null, u));
        }
        check(!shallowSeen.contains(UndergroundAmbienceProfile.OneShotFamily.EERIE),
                "eerie deep cues stay gated off near entrances");
        check(deepSeen.contains(UndergroundAmbienceProfile.OneShotFamily.EERIE),
                "eerie deep cues appear inside full underground labs");
        for (var fam : UndergroundAmbienceProfile.OneShotFamily.values()) {
            for (int i = 0; i < 20; i++) {
                var picked = UndergroundAmbienceProfile.pickOneShotFamily(1.0F, 1.0F, true, fam, i / 19.0F);
                check(picked != fam, "one-shot family must not repeat immediately: " + fam);
            }
        }
        int deepDelay = UndergroundAmbienceProfile.nextOneShotDelayTicks(1.0F, 0.5F);
        int shallowDelay = UndergroundAmbienceProfile.nextOneShotDelayTicks(0.0F, 0.5F);
        check(deepDelay < shallowDelay && deepDelay >= 10 * 20,
                "deep lab fires slightly denser one-shots without spamming");
    }

    private static void testAmbientSoundsBridgeSafeStopAll() {
        final class FakeStream {
            boolean finished;

            public void onFinished() {
                finished = true;
            }
        }
        final class FakeEngine {
            private final List<FakeStream> sounds = new ArrayList<>();
            int stoppedCount;

            public void stop(FakeStream stream) {
                stoppedCount++;
                synchronized (sounds) {
                    sounds.remove(stream);
                }
            }

            // Mirrors AmbientSounds 6.3.8's buggy stopAll() that throws CME for >1 stream.
            @SuppressWarnings("unused")
            public void stopAll() {
                synchronized (sounds) {
                    for (FakeStream s : sounds) {
                        stop(s);
                        s.onFinished();
                    }
                }
            }
        }
        FakeEngine engine = new FakeEngine();
        FakeStream s1 = new FakeStream();
        FakeStream s2 = new FakeStream();
        FakeStream s3 = new FakeStream();
        engine.sounds.add(s1);
        engine.sounds.add(s2);
        engine.sounds.add(s3);
        try {
            boolean ok = AmbientSoundsBridge.stopAllSafely(engine);
            check(ok, "safe stopAll must handle AmbientSoundEngine sounds list");
            check(engine.sounds.isEmpty(), "all streams must be removed without CME");
            check(engine.stoppedCount == 3, "every stream must be stopped");
            check(s1.finished && s2.finished && s3.finished, "onFinished must fire for every stream");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("safe stopAll failed reflectively", e);
        }
    }

    private static void verifyManifestAndResources() {
        try (var input = UndergroundAmbienceProfileTest.class.getResourceAsStream("/assets/raidpack/sounds.json")) {
            check(input != null, "sound manifest exists");
            var json = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
            String[][] expected = {
                    {"underground_room_loop", "1"},
                    {"underground_drone_1", "1"},
                    {"underground_drone_2", "1"},
                    {"underground_drone_3", "1"},
                    {"underground_fx_metal", "4"},
                    {"underground_fx_thud", "4"},
                    {"underground_fx_drip", "4"},
                    {"underground_fx_draft", "3"},
                    {"underground_fx_electric", "3"},
                    {"underground_fx_eerie", "3"}
            };
            for (String[] entry : expected) {
                String event = entry[0];
                int expectedCount = Integer.parseInt(entry[1]);
                check(json.has(event), "missing sound event: " + event);
                var sounds = json.getAsJsonObject(event).getAsJsonArray("sounds");
                check(sounds.size() == expectedCount, event + " expected " + expectedCount + " sounds, got " + sounds.size());
                for (JsonElement element : sounds) {
                    String id = element.isJsonObject()
                            ? element.getAsJsonObject().get("name").getAsString()
                            : element.getAsString();
                    check(id.startsWith("raidpack:underground/"), event + " uses underground assets: " + id);
                    String path = "/assets/raidpack/sounds/" + id.substring("raidpack:".length()) + ".ogg";
                    try (var audio = UndergroundAmbienceProfileTest.class.getResourceAsStream(path)) {
                        check(audio != null, "missing audio file: " + path);
                        byte[] header = audio.readNBytes(4);
                        check(header.length == 4 && header[0] == 'O' && header[1] == 'g'
                                && header[2] == 'g' && header[3] == 'S',
                                path + " must be a valid Ogg Vorbis stream");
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
