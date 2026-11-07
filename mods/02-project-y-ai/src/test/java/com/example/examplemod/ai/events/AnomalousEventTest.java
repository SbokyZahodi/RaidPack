package com.example.examplemod.ai.events;

import com.example.examplemod.infection.InfectionChannel;
import com.example.examplemod.infection.InfectionType;

/** Gameplay state and actual fractional contamination math, without a world or client. */
public final class AnomalousEventTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) {
        var rift = new AnomalousEventRules.Rift();
        check(!rift.claim() && !rift.start(0, false), "guarded device cannot start or pay out");
        check(!rift.waveDue(100000, true) && !rift.complete(100000, true), "idle event never advances itself");
        check(rift.start(100, true) && !rift.start(101, true), "cleared installation starts once");
        long first = 100 + AnomalousEventRules.WARMUP;
        check(!rift.waveDue(first - 1, true) && rift.waveDue(first, true), "warmup gives preparation time");
        // A failed world placement does not call waveSpawned: no wave or reward is skipped.
        check(rift.waveDue(first + 100, true) && rift.waves() == 0, "placement failure stays retryable");
        rift.waveSpawned(first + 100);
        check(!rift.waveDue(first + 100000, false) && !rift.complete(first + 100000, false), "living mutants block progress");
        long cleared = first + 200000;
        rift.observeCleared(cleared, true);
        check(!rift.waveDue(cleared + AnomalousEventRules.INTERMISSION - 1, true), "rest begins after last death, not wave spawn");
        rift.observeCleared(cleared + 100, true);
        long second = cleared + AnomalousEventRules.INTERMISSION;
        check(rift.waveDue(second, true), "repeated empty scans do not postpone intermission");
        rift.waveSpawned(second);
        check(!rift.complete(second + 100000, false) && !rift.claim(), "second wave must actually be defeated");
        rift.observeCleared(second + 100000, true);
        long finish = second + 100000 + AnomalousEventRules.INTERMISSION;
        check(!rift.complete(finish - 1, true) && rift.complete(finish, true), "final stabilization follows second wave");
        check(!rift.waveDue(finish + 100000, true) && rift.waves() == 2 && rift.progress(true) == 100, "exactly two waves");
        check(rift.claim() && !rift.claim() && !rift.complete(finish + 1, true), "reward cannot be claimed or completed twice");
        for (int i = 0; i < 100; i++) check(AnomalousEventRules.epicUnstableReward(i) == (i >= 80), "rare/epic threshold");
        InfectionChannel dose = new InfectionChannel(0, 0), filtered = dose;
        for (int tick = 0; tick < 20 * 60; tick++) {
            dose = dose.expose(AnomalousEventRules.CARRIED_DOSE, 1F / 20);
            filtered = filtered.expose(AnomalousEventRules.CARRIED_DOSE, .5F / 20);
        }
        check(dose.level() == 60 && filtered.level() == 30, "carried leak is mild and suit filtration retains fractional doses");
        check(dose.advance(InfectionType.RADIATION, 0, 1, 20, 20).level() < dose.level(), "dropping the source allows recovery");
        System.out.println("Anomalous events: guard gate, two waves, placement retries, intermissions, single reward, rarity and fractional radiation passed; no game started.");
    }
}
