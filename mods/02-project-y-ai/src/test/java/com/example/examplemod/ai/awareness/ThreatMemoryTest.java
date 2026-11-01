package com.example.examplemod.ai.awareness;

import static com.example.examplemod.ai.awareness.ThreatSelectionRules.Signal.*;

/** Offline pursuit intervals, renewed reports, target changes and eventual disengagement. */
public final class ThreatMemoryTest {
    public static void main(String[] args) {
        ThreatMemory memory = new ThreatMemory();
        check(!memory.active(), "a new NPC has no remembered threat");
        for (var signal : new ThreatSelectionRules.Signal[]{SIGHT, GUNSHOT}) {
            memory.notice(signal, false);
            hidden(memory, 199);
            check(memory.active(), "ordinary contact retains its ten-second memory");
            hidden(memory, 1);
            check(!memory.active(), "ordinary contact eventually expires");
        }
        for (var signal : new ThreatSelectionRules.Signal[]{DIRECT_HIT, ALLY_HIT}) {
            memory.notice(signal, false);
            hidden(memory, 220);
            check(memory.active(), "a squad member can continue a detour after ten seconds out of sight");
            memory.notice(SIGHT, true);
            hidden(memory, 599);
            check(memory.active(), "a later sight scan cannot downgrade the confirmed attack memory");
            hidden(memory, 1);
            check(!memory.active(), "an attack report expires after thirty seconds without contact");
        }
        memory.notice(ALLY_HIT, false);
        hidden(memory, 590);
        memory.notice(ALLY_HIT, true);
        hidden(memory, 590);
        check(memory.active(), "renewed fire on a squad member renews pursuit");
        memory.tick(true);
        hidden(memory, 599);
        check(memory.active(), "personally seeing the same attacker refreshes pursuit");
        memory.notice(SIGHT, false);
        hidden(memory, 200);
        check(!memory.active(), "a different target does not inherit the previous attack report");
        memory.notice(SIGHT, false);
        memory.notice(DIRECT_HIT, true);
        hidden(memory, 599);
        check(memory.active(), "a direct wound upgrades an existing sight contact");
        memory.clear();
        memory.tick(true);
        check(!memory.active(), "stopping combat clears both duration and remaining memory");
        System.out.println("Threat memory: shared attack pursuit, refresh and expiry passed (no game started).");
    }

    private static void hidden(ThreatMemory memory, int ticks) {
        for (int tick = 0; tick < ticks; tick++) memory.tick(false);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
