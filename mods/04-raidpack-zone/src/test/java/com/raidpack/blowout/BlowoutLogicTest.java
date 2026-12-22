package com.raidpack.blowout;

import com.raidpack.armor.ArmorStats;
import com.raidpack.infection.InfectionChannel;
import com.raidpack.infection.InfectionLevels;
import com.raidpack.infection.InfectionTier;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.nbt.CompoundTag;

/** Standalone blowout checks. Deliberately does not start Minecraft. */
public final class BlowoutLogicTest {
    private static int checks;

    private BlowoutLogicTest() {
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        // Phase contract: stable ids, unknown input degrades to IDLE.
        check(BlowoutPhase.fromId("warning") == BlowoutPhase.WARNING, "warning id resolves");
        check(BlowoutPhase.fromId("STRIKE") == BlowoutPhase.STRIKE, "phase ids are case-insensitive");
        check(BlowoutPhase.fromId("nope") == BlowoutPhase.IDLE, "unknown phase degrades to IDLE");
        check(BlowoutPhase.fromId(null) == BlowoutPhase.IDLE, "null phase degrades to IDLE");
        check(BlowoutPhase.STRIKE.active() && !BlowoutPhase.IDLE.active(), "active flags");
        check(!BlowoutPhase.PRESSURE.active(), "pressure precursor stays off the HUD");
        check(BlowoutBalance.intensity(BlowoutPhase.PRESSURE, 600L, 3000L) == 0.0F,
                "pressure keeps the sky clear");

        // Calm interval: inside bounds, tolerant to swapped config.
        Random random = new Random(1234L);
        for (int index = 0; index < 50; index++) {
            long calm = BlowoutBalance.rollCalmTicks(random, 1080, 1800);
            check(calm >= 1080L * 20L && calm <= 1800L * 20L, "calm interval inside bounds");
        }
        long swapped = BlowoutBalance.rollCalmTicks(random, 1800, 1080);
        check(swapped >= 1080L * 20L && swapped <= 1800L * 20L, "swapped bounds still valid");

        // Rain: a pending emission waits for a dry sky, keeping its full precursor.
        check(BlowoutBalance.holdForRain(1000L, 3000L)
                        == 1000L + 3000L + BlowoutBalance.WEATHER_HOLD_POLL_TICKS,
                "rain holds the pending emission one poll step beyond the precursor");
        check(BlowoutBalance.holdForRain(1000L, -5L)
                        == 1000L + BlowoutBalance.WEATHER_HOLD_POLL_TICKS,
                "negative precursor lead is clamped");
        check(BlowoutBalance.holdForRain(1000L, 0L) > 1000L,
                "rain never leaves the trigger in the past");

        // Rewound world clock: a copied save can carry a timetable from a
        // game time far beyond anything play can reach; it must be flagged.
        check(!BlowoutBalance.timetableUnreachable(185447L, 221447L, 185400L, 1800L),
                "normal schedule within the horizon is kept");
        check(!BlowoutBalance.timetableUnreachable(100000L, 136000L, 0L, 1800L),
                "fresh calm roll is kept");
        check(BlowoutBalance.timetableUnreachable(185447L, 29158109L, 29139889L, 1800L),
                "carried deadline from a larger game clock is unreachable");
        check(BlowoutBalance.timetableUnreachable(185447L, 221447L, 29139889L, 1800L),
                "past event stored beyond the current clock marks the rewind");
        check(!BlowoutBalance.timetableUnreachable(185447L, 221447L, 185446L, 1800L),
                "retick point exactly at the save tick is a normal past");
        check(!BlowoutBalance.timetableUnreachable(50000L, 225000L, 0L, 7200L),
                "large configured interval keeps its full horizon");

        long warningTicks = BlowoutBalance.warningDuration(3000L);
        check(warningTicks == 1800L, "the warning opens the strike after ninety seconds");
        check(BlowoutBalance.warningRemaining(1201L, 3000L) == 1L
                        && BlowoutBalance.warningRemaining(1200L, 3000L) == 0L,
                "a saved 150-second warning transitions on the same tick");
        check(BlowoutBalance.warningDuration(100L) == 100L, "a short operator preview keeps its timing");
        check(BlowoutBalance.radiationPerSecond(BlowoutPhase.WARNING, warningTicks, warningTicks) == 0,
                "the warning opens without radiation");
        check(BlowoutBalance.radiationPerSecond(BlowoutPhase.WARNING, 901L, warningTicks) == 0,
                "the first half of the default warning stays safe");
        check(BlowoutBalance.radiationPerSecond(BlowoutPhase.WARNING, 900L, warningTicks) == 2,
                "low radiation starts halfway through the default warning");
        check(BlowoutBalance.radiationPerSecond(BlowoutPhase.WARNING, 51L, 100L) == 0
                        && BlowoutBalance.radiationPerSecond(BlowoutPhase.WARNING, 50L, 100L) == 2,
                "a short operator warning starts giving a dose at its own midpoint");
        check(BlowoutBalance.radiationPerSecond(BlowoutPhase.WARNING, 1L, warningTicks) == 2,
                "low radiation continues until the strike");
        check(BlowoutBalance.radiationPerSecond(BlowoutPhase.STRIKE, 1200L, warningTicks) == 100
                        && BlowoutBalance.radiationPerSecond(BlowoutPhase.STRIKE, 1L, warningTicks) == 100,
                "the strike holds the full 100-unit rate");
        check(BlowoutBalance.radiationPerSecond(BlowoutPhase.FADING, 300L, warningTicks) == 100
                        && BlowoutBalance.radiationPerSecond(BlowoutPhase.FADING, 1L, warningTicks) == 100,
                "the full rate stays through the last tick of fading");
        check(BlowoutBalance.radiationPerSecond(BlowoutPhase.FADING, 0L, warningTicks) == 0
                        && BlowoutBalance.radiationPerSecond(BlowoutPhase.IDLE, 300L, warningTicks) == 0,
                "radiation stops as soon as the active phases are over");

        // Trading no suit for a roof: the emission outranks every suit tier,
        // so the dose always lands and only a shelter stops it.
        check(BlowoutBalance.RADIATION_TIER == InfectionTier.TIER_4
                        && ArmorStats.protectionLevel(ArmorStats.MAX_PROTECTION)
                        < BlowoutBalance.RADIATION_TIER.requiredLevel(),
                "no suit reaches the emission tier, so radiation always builds outside");

        InfectionChannel openGround = new InfectionChannel(0, 0);
        InfectionChannel sealed = new InfectionChannel(0, 0);
        int peakRate = BlowoutBalance.PEAK_RADIATION_PER_SECOND;
        for (int tick = 1; tick <= 40; tick++) {
            openGround = openGround.expose(peakRate, 1.0F / 20.0F);
            sealed = sealed.expose(peakRate, (1.0F - ArmorStats.MAX_PROTECTION) / 20.0F);
            if (tick == 20) {
                check(openGround.level() == 100 && sealed.level() == 5,
                        "first second gives 100 units on open ground and 5 at max filtration");
            }
        }
        check(openGround.level() == InfectionLevels.DAMAGE_THRESHOLD,
                "two unprotected seconds at peak reach the damage threshold from zero");

        // Overlay intensity stays in readable bands.
        check(BlowoutBalance.intensity(BlowoutPhase.STRIKE, 100L, 1200L) == 1.0F, "strike holds full red");
        float warnStart = BlowoutBalance.intensity(BlowoutPhase.WARNING, 3000L, 3000L);
        float warnEnd = BlowoutBalance.intensity(BlowoutPhase.WARNING, 0L, 3000L);
        check(warnStart == 0.0F, "warning opens without an instant red grade");
        check(BlowoutBalance.intensity(BlowoutPhase.WARNING, 400L, 1800L) == 0.0F,
                "the sky starts reddening twenty seconds before the strike");
        check(Math.abs(BlowoutBalance.intensity(BlowoutPhase.WARNING, 200L, 1800L) - 0.45F) < 0.001F,
                "the sky is halfway red ten seconds before the strike");
        check(BlowoutBalance.intensity(BlowoutPhase.WARNING, 1L, 1800L) >= 0.89F,
                "the sky reaches red as peak radiation begins");
        check(BlowoutBalance.intensity(BlowoutPhase.WARNING, 0L, 100L) >= 0.89F,
                "short operator previews reach red before the strike");
        check(warnEnd >= 0.89F && warnEnd <= 0.91F, "warning nearly reaches strike red");
        check(BlowoutBalance.intensity(BlowoutPhase.FADING, 300L, 300L) == 1.0F, "fading starts at strike brightness");
        check(BlowoutBalance.intensity(BlowoutPhase.FADING, 0L, 300L) == 0.0F, "fading fully releases");
        check(Math.abs(warnEnd - BlowoutBalance.intensity(BlowoutPhase.STRIKE, 1200L, 1200L)) < 0.001F,
                "warning/strike boundary has no color jump");
        check(BlowoutPresentation.trauma(BlowoutPhase.WARNING, 0.80F, false) == 0.0F,
                "warning has no early camera shake");
        check(BlowoutPresentation.trauma(BlowoutPhase.STRIKE, 0.05F, false) >= 0.26F,
                "strike opens with continuous shake");
        check(BlowoutPresentation.trauma(BlowoutPhase.STRIKE, 0.50F, false) >= 0.26F
                && BlowoutPresentation.trauma(BlowoutPhase.STRIKE, 0.50F, false) <= 0.35F,
                "sustained shake stays moderate");
        check(BlowoutPresentation.trauma(BlowoutPhase.STRIKE, 0.50F, true)
                < BlowoutPresentation.trauma(BlowoutPhase.STRIKE, 0.50F, false) * 0.4F,
                "shelter attenuates the peak");
        check(BlowoutPresentation.trauma(BlowoutPhase.FADING, 0.0F, false) == 0.0F,
                "fading introduces no new camera shake");
        for (int step = 0; step <= 100; step++) {
            float p = step / 100.0F;
            float warning = BlowoutPresentation.intensity(BlowoutPhase.WARNING, p, 3000L);
            float fading = BlowoutPresentation.intensity(BlowoutPhase.FADING, p, 300L);
            check(warning >= 0.0F && warning <= 1.0F && fading >= 0.0F && fading <= 1.0F,
                    "phase curves stay bounded");
            if (step > 0) {
                check(warning >= BlowoutPresentation.intensity(BlowoutPhase.WARNING, p - 0.01F, 3000L),
                        "warning darkens monotonically");
                check(fading <= BlowoutPresentation.intensity(BlowoutPhase.FADING, p - 0.01F, 300L),
                        "fading clears monotonically");
            }
        }
        for (int channel = 0; channel < 3; channel++) {
            check(BlowoutPresentation.lightMultiplier(0, channel) == 1.0F, "idle leaves world light unchanged");
            check(BlowoutPresentation.lightMultiplier(1, channel) > 0.0F
                    && BlowoutPresentation.lightMultiplier(1, channel) < 1.0F, "peak darkens every channel");
        }
        check(BlowoutPresentation.lightMultiplier(1, 0) > BlowoutPresentation.lightMultiplier(1, 1),
                "world illumination becomes red");
        check(BlowoutPresentation.progress(100L, 200L) == BlowoutPresentation.progress(1000L, 2000L),
                "manual phase duration preserves effect timing");
        check(BlowoutPresentation.progress(-20L, 200L) == 1.0F, "overdue phases clamp at their end");
        check(BlowoutPresentation.progress(300L, 200L) == 0.0F, "future start clamps at zero");
        check(BlowoutPresentation.progress(0L, 0L) == 0.0F, "zero duration is safe");
        check(BlowoutBalance.intensity(BlowoutPhase.IDLE, 0L, 0L) == 0.0F, "idle is invisible");
        check(BlowoutBalance.secondsLeft(100L, 140L) == 2L, "seconds round up");

        // The rain deadline survives reload; older saves start without an owned rain timer.
        BlowoutSavedData saved = BlowoutSavedData.load(new CompoundTag());
        check(saved.aftermathRainUntil() == 0L, "old saves have no aftermath rain deadline");
        saved.setAftermathRainUntil(5400L);
        CompoundTag encoded = saved.save(new CompoundTag());
        check(encoded.getInt("schema") == BlowoutBalance.SCHEMA_VERSION, "current weather schema saved");
        check(BlowoutSavedData.load(encoded).aftermathRainUntil() == 5400L, "rain deadline round trips");
        saved.setAftermathRainUntil(0L);
        check(BlowoutSavedData.load(saved.save(new CompoundTag())).aftermathRainUntil() == 0L,
                "manual stop/new emission cancels the persisted deadline");

        // Pending raid aftermath survives reload, consumes once, and clears on a fresh cycle.
        saved.beginFertile(5000L, 12000L);
        check(saved.blowoutCycle() == 1L && saved.lastStrikeEndGameTime() == 5000L
                        && saved.isRaidAftermathPending(),
                "beginFertile marks a fresh blowout pending for the next raid");
        BlowoutSavedData reloadedPending = BlowoutSavedData.load(saved.save(new CompoundTag()));
        check(reloadedPending.blowoutCycle() == 1L && reloadedPending.lastStrikeEndGameTime() == 5000L
                        && reloadedPending.isRaidAftermathPending(),
                "pending raid aftermath survives world reload");
        reloadedPending.consumeRaidAftermath();
        reloadedPending.refreshFertileWindow(9000L, 12000L);
        BlowoutSavedData reloadedConsumed = BlowoutSavedData.load(reloadedPending.save(new CompoundTag()));
        check(!reloadedConsumed.isRaidAftermathPending()
                        && reloadedConsumed.blowoutCycle() == 1L
                        && reloadedConsumed.lastStrikeEndGameTime() == 5000L
                        && reloadedConsumed.fertileUntilGameTime() == 21000L,
                "consuming pending aftermath opens reticks without allowing a second raid claim");
        reloadedConsumed.clearFertile();
        check(!reloadedConsumed.isRaidAftermathPending()
                        && reloadedConsumed.lastStrikeEndGameTime() == 0L
                        && reloadedConsumed.fertileUntilGameTime() == 0L,
                "clearFertile drops pending aftermath");
        long nextCycle = reloadedConsumed.advanceBlowoutCycle();
        check(nextCycle == 2L && BlowoutSavedData.load(reloadedConsumed.save(new CompoundTag())).blowoutCycle() == 2L,
                "advancing blowout cycle persists for unloaded-chunk cleanup");
        CompoundTag oldStrike = new CompoundTag();
        oldStrike.putString("phase", "strike");
        oldStrike.putLong("phaseEnd", 4500L);
        oldStrike.putLong("warningTicks", 3000L);
        BlowoutSavedData resumed = BlowoutSavedData.load(oldStrike);
        check(resumed.phase() == BlowoutPhase.WARNING
                        && BlowoutBalance.warningRemaining(resumed.phaseEndGameTime() - 4400L,
                                resumed.warningTicks()) == 100L,
                "resuming a saved strike preserves the warning grace");

        // Shelter column: any sturdy ceiling within reach counts, trees do not.
        check(!BlowoutShelter.columnSheltered(null), "null column is open sky");
        check(!BlowoutShelter.columnSheltered(List.of()), "empty column is open sky");
        check(!BlowoutShelter.columnSheltered(List.of(false, false, false)), "air column is open sky");
        check(BlowoutShelter.columnSheltered(List.of(false, true, false)), "slab roof counts");
        check(BlowoutShelter.columnSheltered(List.of(true)), "low ceiling counts");
        List<Boolean> deepRoof = new ArrayList<>();
        for (int index = 0; index < BlowoutShelter.SCAN_HEIGHT; index++) {
            deepRoof.add(index == BlowoutShelter.SCAN_HEIGHT - 1);
        }
        check(BlowoutShelter.columnSheltered(deepRoof), "highest scanned block counts");
        List<Boolean> tooHigh = new ArrayList<>();
        for (int index = 0; index <= BlowoutShelter.SCAN_HEIGHT + 4; index++) {
            tooHigh.add(index == BlowoutShelter.SCAN_HEIGHT + 2);
        }
        check(!BlowoutShelter.columnSheltered(tooHigh), "ceiling beyond reach does not count");
        check(BlowoutShelter.coverageSheltered(5, 5), "full roof coverage counts");
        check(BlowoutShelter.coverageSheltered(3, 5), "small roof edge gap is tolerated");
        check(!BlowoutShelter.coverageSheltered(2, 5), "open majority is not shelter");
        check(!BlowoutShelter.coverageSheltered(0, 0), "empty sample set is not shelter");

        // Audio profile: silence in IDLE, monotonic warning build-up, distinct shelter
        // acoustics, full peak in STRIKE and smooth decay to zero in FADING.
        BlowoutAudioProfile.Beds idleBeds = BlowoutAudioProfile.activeBeds(BlowoutPhase.IDLE, 0.5F, false, 1.0F);
        check(idleBeds.equals(BlowoutAudioProfile.Beds.SILENT), "idle keeps all blowout audio beds silent");

        BlowoutAudioProfile.Beds warnEarlyOpen = BlowoutAudioProfile.activeBeds(BlowoutPhase.WARNING, 0.1F, false, 1.0F);
        BlowoutAudioProfile.Beds warnLateOpen = BlowoutAudioProfile.activeBeds(BlowoutPhase.WARNING, 0.95F, false, 1.0F);
        check(warnLateOpen.wind() > warnEarlyOpen.wind()
                        && warnLateOpen.rumble() > warnEarlyOpen.rumble()
                        && warnLateOpen.storm() > 0.0F
                        && warnLateOpen.shelter() == 0.0F,
                "open-air warning builds wind, rumble and pre-strike storm without shelter bed");

        BlowoutAudioProfile.Beds warnLateShelter = BlowoutAudioProfile.activeBeds(BlowoutPhase.WARNING, 0.95F, true, 1.0F);
        check(warnLateShelter.shelter() > 0.7F && warnLateShelter.wind() < warnLateOpen.wind() * 0.4F,
                "shelter swaps harsh outdoor wind for the muffled shelter bed");

        BlowoutAudioProfile.Beds strikeOpen = BlowoutAudioProfile.activeBeds(BlowoutPhase.STRIKE, 0.5F, false, 1.0F);
        BlowoutAudioProfile.Beds strikeShelter = BlowoutAudioProfile.activeBeds(BlowoutPhase.STRIKE, 0.5F, true, 1.0F);
        check(strikeOpen.storm() >= 0.85F && strikeOpen.psy() >= 0.35F && strikeOpen.shelter() == 0.0F,
                "open-air strike drives full storm and audible psi pressure");
        check(strikeShelter.shelter() >= 0.80F
                        && strikeShelter.storm() < strikeOpen.storm() * 0.5F
                        && strikeShelter.psy() < strikeOpen.psy() * 0.35F,
                "sheltered strike shifts acoustics into the heavy indoor shelter bed");

        BlowoutAudioProfile.Beds fadeStart = BlowoutAudioProfile.fadingBeds(0.0F, false, 1.0F);
        BlowoutAudioProfile.Beds fadeMid = BlowoutAudioProfile.fadingBeds(0.5F, false, 1.0F);
        BlowoutAudioProfile.Beds fadeEnd = BlowoutAudioProfile.fadingBeds(1.0F, false, 1.0F);
        check(fadeStart.storm() > fadeMid.storm() && fadeEnd.equals(BlowoutAudioProfile.Beds.SILENT),
                "fading beds decay smoothly to silence");

        check(BlowoutAudioProfile.crackVolume(BlowoutPhase.WARNING, 0.2F, false) == 0.0F,
                "early warning has no electrical cracks");
        check(BlowoutAudioProfile.crackVolume(BlowoutPhase.WARNING, 0.9F, false) > 0.4F,
                "late warning introduces electrical sky cracks");
        check(BlowoutAudioProfile.crackVolume(BlowoutPhase.STRIKE, 0.5F, true)
                        < BlowoutAudioProfile.crackVolume(BlowoutPhase.STRIKE, 0.5F, false) * 0.55F,
                "shelter strongly muffles electrical sky cracks");
        check(BlowoutAudioProfile.nextWarningBoomTicks(0.95F, 0.5F)
                        < BlowoutAudioProfile.nextWarningBoomTicks(0.05F, 0.5F),
                "warning booms accelerate as the strike approaches");

        BlowoutAudioProfile.Beds strikeDeep = BlowoutAudioProfile.applyUnderground(strikeShelter, 1.0F);
        check(strikeDeep.wind() == 0.0F && strikeDeep.storm() == 0.0F,
                "deep underground labs silence surface blowout wind and storm");
        check(strikeDeep.rumble() >= 0.22F && strikeDeep.rumble() < strikeShelter.rumble()
                        && strikeDeep.shelter() >= 0.55F && strikeDeep.shelter() < strikeShelter.shelter(),
                "deep underground labs preserve structural rumble and muffled shelter bed");
        check(BlowoutAudioProfile.applyUnderground(strikeOpen, 0.0F).equals(strikeOpen),
                "surface blowout beds remain untouched at zero underground weight");
        check(BlowoutAudioProfile.sirenScale(1.0F) == 0.0F
                        && BlowoutAudioProfile.surfaceWeatherScale(1.0F) == 0.0F
                        && BlowoutAudioProfile.deepImpactScale(1.0F) > 0.4F
                        && BlowoutAudioProfile.deepBoomScale(1.0F) > 0.3F,
                "underground mutes siren/wind surges while keeping muffled seismic impacts");

        System.out.println("Blowout protocol: " + checks + " checks passed (no Minecraft started).");
    }
}
