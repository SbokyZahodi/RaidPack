package com.raidpack.combat;

import com.raidpack.client.PlayerDeathBloodPattern;
import com.raidpack.combat.PlayerDeathRadio.RadioCause;
import com.raidpack.combat.PlayerDeathScenario.Cue;
import com.raidpack.combat.PlayerDeathScenario.Frame;
import com.raidpack.combat.PlayerDeathScenario.Kind;

import java.util.EnumSet;
import java.util.Random;

/** Offline verification for death scenario curves, scarlet blood masks, and radio messages. */
public final class PlayerDeathSequenceTest {
    public static void main(String[] args) {
        testCurvesAndCues();
        testScarletBloodPattern();
        testRadioMessages();
        testDeathReport();
        System.out.println("PlayerDeathSequenceTest: OK");
    }

    private static void testCurvesAndCues() {
        for (Kind kind : Kind.values()) {
            Frame start = PlayerDeathScenario.sample(kind, 0.0F);
            Frame end = PlayerDeathScenario.sample(kind, kind.deathDuration());
            check(Math.abs(start.eyeHeight() - PlayerDeathScenario.STANDING_EYE_Y) < 0.02F,
                    kind + " must start at standing eye height");
            check(start.blackout() <= 0.01F, kind + " must start visible");
            check(end.blackout() >= 0.99F, kind + " must finish in full blackout");
            check(end.modelBlood() >= 0.99F, kind + " must finish fully bloodied");
            check(kind.respawnRequestTime() > kind.deathDuration(),
                    kind + " must hold black briefly before requesting respawn");

            // Verify continuity and finite values across 100 steps
            Frame prev = start;
            for (int i = 1; i <= 100; i++) {
                float t = (kind.deathDuration() * i) / 100.0F;
                Frame cur = PlayerDeathScenario.sample(kind, t);
                check(Float.isFinite(cur.eyeHeight()) && cur.eyeHeight() > 0.1F && cur.eyeHeight() <= 1.7F,
                        kind + " eyeHeight out of bounds at t=" + t);
                check(Float.isFinite(cur.pitchDelta()) && Float.isFinite(cur.roll()),
                        kind + " non-finite angles at t=" + t);
                check(cur.blackout() >= -0.001F && cur.blackout() <= 1.001F,
                        kind + " blackout out of [0,1]");
                check(Math.abs(cur.eyeHeight() - prev.eyeHeight()) < 0.25F,
                        kind + " eyeHeight jumped discontinuously at t=" + t);
                prev = cur;
            }

            Cue[] cues = PlayerDeathScenario.cues(kind);
            check(cues.length >= 2, kind + " must have at least 2 cues");
            EnumSet<PlayerDeathScenario.CueKind> seen = EnumSet.noneOf(PlayerDeathScenario.CueKind.class);
            float lastTime = -1.0F;
            for (Cue cue : cues) {
                check(cue.timeSeconds() >= 0.0F && cue.timeSeconds() <= kind.deathDuration(),
                        kind + " cue outside deathDuration: " + cue);
                check(cue.timeSeconds() >= lastTime, kind + " cues must be sorted by time");
                check(seen.add(cue.kind()), kind + " duplicate cue kind: " + cue.kind());
                lastTime = cue.timeSeconds();
            }
        }

        // Contamination & Torso drop down to ground level; Contamination heartbeat starts before cough
        check(PlayerDeathScenario.sample(Kind.CONTAMINATION, Kind.CONTAMINATION.deathDuration()).eyeHeight() < 0.35F,
                "Contamination must drop near ground");
        check(PlayerDeathScenario.sample(Kind.TORSO, Kind.TORSO.deathDuration()).eyeHeight() < 0.35F,
                "Torso must drop near ground");
        Cue[] cCues = PlayerDeathScenario.cues(Kind.CONTAMINATION);
        check(cCues[0].kind() == PlayerDeathScenario.CueKind.HEARTBEAT_1
                && cCues[1].kind() == PlayerDeathScenario.CueKind.CONTAM_COUGH,
                "Contamination heartbeat must begin before the cough");
        // Verify arms keep natural WatchArmScene orientation (never flipped +90) and right arm stays hidden
        Frame cMid = PlayerDeathScenario.sample(Kind.CONTAMINATION, 1.3F);
        check(cMid.leftArm().y() > -0.35F && cMid.leftArm().rx() >= -25.0F && cMid.leftArm().rx() <= 10.0F,
                "Contamination left arm must stay naturally upright without cut shoulder exposure");
        check(cMid.rightArm().y() <= -1.04F, "Contamination right arm must stay off-screen");
        Frame tMid = PlayerDeathScenario.sample(Kind.TORSO, 0.7F);
        check(tMid.leftArm().y() > -0.50F && tMid.leftArm().rx() >= -30.0F && tMid.leftArm().rx() <= 10.0F,
                "Torso left arm must reach diagonally across chest without flipping");
        check(tMid.rightArm().y() <= -1.04F, "Torso right arm must stay off-screen");
        Frame hMid = PlayerDeathScenario.sample(Kind.HEADSHOT, 0.05F);
        check(hMid.leftArm().y() <= -1.04F && hMid.rightArm().y() <= -1.04F,
                "Headshot must keep both arms off-screen");
    }

    private static void testScarletBloodPattern() {
        byte[] skinMask = PlayerDeathBloodPattern.mask(64, 64, 0, true);
        int skinNonZero = 0;
        for (byte b : skinMask) if (b != 0) skinNonZero++;
        check(skinNonZero > 200, "Player skin blood mask should stain multiple regions");

        byte[] armorMask = PlayerDeathBloodPattern.mask(256, 256, 1, false);
        int armorNonZero = 0;
        for (byte b : armorMask) if (b != 0) armorNonZero++;
        check(armorNonZero > 2000, "Armor atlas blood mask should cover whole suit");

        // Transparent pixel stays transparent
        check(PlayerDeathBloodPattern.stainScarlet(0x00405060, 255) == 0x00405060,
                "Transparent pixels must stay untouched");

        // Opaque grey pixel becomes bright fresh scarlet (R >> G, B)
        int stained = PlayerDeathBloodPattern.stainScarlet(0xFF606060, 255);
        int r = stained & 255;
        int g = (stained >>> 8) & 255;
        int b = (stained >>> 16) & 255;
        check((stained >>> 24) == 255, "Opaque pixel alpha must be preserved");
        check(r >= 180 && r > g * 4 && r > b * 4, "Blood tint must be bright scarlet, got RGB=" + r + "," + g + "," + b);
    }

    private static void testRadioMessages() {
        Random rng = new Random(42L);
        for (int i = 0; i < 10; i++) {
            String sender = PlayerDeathRadio.pickSender(rng);
            check(PlayerDeathRadio.UNKNOWN_STALKER.equals(sender),
                    "Radio sender must always be unknown stalker, got: " + sender);
        }
        for (RadioCause cause : RadioCause.values()) {
            String msg = PlayerDeathRadio.formatMessage(cause, "Меченый", rng);
            check(msg != null && msg.contains("Меченый"),
                    "Radio message for " + cause + " must contain player name: " + msg);
            check(!msg.contains("%s"), "Radio message must not leave format specifiers: " + msg);
        }
        String headshotMsg = PlayerDeathRadio.formatMessage(RadioCause.HEADSHOT, "Меченый", rng);
        check(headshotMsg.contains("всё в округе в кровище") && headshotMsg.contains("голову мужику прострелили")
                && headshotMsg.contains("Жуткое зрелище"),
                "Headshot radio message mismatch: " + headshotMsg);
    }

    private static void testDeathReport() {
        for (RadioCause cause : RadioCause.values()) {
            var component = PlayerDeathReport.forRadioCause(cause);
            check(component != null && !component.getString().isBlank(),
                    "Death report cause for " + cause + " must not be blank");
        }
        for (PlayerHitZone zone : PlayerHitZone.values()) {
            var shot = PlayerDeathReport.formatGunfire(
                    net.minecraft.network.chat.Component.literal("Бандит (Ветеран рейда)"),
                    net.minecraft.network.chat.Component.literal("АК-47"),
                    zone);
            String key = "death.raidpack.summary.gun." + zone.name().toLowerCase(java.util.Locale.ROOT) + ".attacker_weapon";
            check(shot.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
                            && tc.getKey().equals(key) && tc.getArgs().length == 2,
                    "Gunfire summary key mismatch for " + zone + ": " + shot);
        }
        var forcedHead = PlayerDeathReport.fromForced(new PlayerDeathEvents.Classification(
                Kind.HEADSHOT, PlayerDeathScenario.ImpactStyle.BULLET, RadioCause.HEADSHOT));
        check(forcedHead.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tcH
                        && "death.raidpack.summary.gun.head".equals(tcH.getKey()),
                "Forced headshot summary mismatch: " + forcedHead);
        var forcedTorso = PlayerDeathReport.fromForced(new PlayerDeathEvents.Classification(
                Kind.TORSO, PlayerDeathScenario.ImpactStyle.BULLET, RadioCause.GUNFIRE));
        check(forcedTorso.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tcB
                        && "death.raidpack.summary.gun.body".equals(tcB.getKey()),
                "Forced torso summary mismatch: " + forcedTorso);
        var forcedMutant = PlayerDeathReport.fromForced(new PlayerDeathEvents.Classification(
                Kind.TORSO, PlayerDeathScenario.ImpactStyle.MUTANT, RadioCause.MUTANT_GENERIC));
        check(forcedMutant.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tcM
                        && "death.raidpack.summary.mutant.generic".equals(tcM.getKey()),
                "Forced mutant summary mismatch: " + forcedMutant);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
