package com.example.examplemod.ai.awareness;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import static com.example.examplemod.ai.awareness.ThreatSelectionRules.*;

/** Regression fixtures for distracted pack members, shared alarms and partial cover. */
public final class ThreatSelectionRulesTest {
    private static int checks;
    private static Contact contact(boolean visible, boolean combatant, double distance) {
        return new Contact(true, visible, combatant, distance * distance);
    }
    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        Contact hiddenPrey = contact(false, false, 25);
        Contact visiblePrey = contact(true, false, 3);
        Contact nearbyPlayer = contact(true, true, 4);
        Contact attacker = contact(false, true, 70);
        check(replace(hiddenPrey, nearbyPlayer, false, Signal.SIGHT),
                "a living remembered prey cannot suppress a point-blank player");
        check(replace(visiblePrey, nearbyPlayer, false, Signal.SIGHT),
                "close hostile humans outrank prey even when the prey remains visible");
        check(replace(hiddenPrey, attacker, false, Signal.ALLY_HIT),
                "shooting a pack mate replaces a stale target without requiring personal sight");
        check(replace(visiblePrey, attacker, false, Signal.ALLY_HIT),
                "a pack under fire stops being distracted by its hunt");
        check(replace(contact(false, true, 30), attacker, false, Signal.ALLY_HIT),
                "human operators abandon unseen old enemies to assist their faction");
        check(!replace(Contact.NONE, attacker, false, Signal.GUNSHOT),
                "generic hidden gunfire is investigated rather than acquiring an unseen enemy");
        check(!replace(nearbyPlayer, attacker, false, Signal.ALLY_HIT),
                "an operator already in a visible close fight does not turn away for a distant alarm");
        check(replace(nearbyPlayer, attacker, false, Signal.DIRECT_HIT), "direct wounds are never suppressed");
        check(!replace(nearbyPlayer, Contact.NONE, false, Signal.DIRECT_HIT),
                "invalid or friendly actors cannot become targets even through a direct hit");
        check(replace(nearbyPlayer, nearbyPlayer, true, Signal.ALLY_HIT), "repeated group alarms renew the same threat");
        // Repeat the sight scan with changing distances: a present target never disables reassessment.
        for (int distance = 1; distance <= 8; distance++)
            check(replace(hiddenPrey, contact(true, true, distance), false, Signal.SIGHT),
                    "every close approach can interrupt distracted pursuit");
        check(!replace(contact(true, true, 10), contact(true, true, 9), false, Signal.SIGHT),
                "similar enemies do not cause constant target switching");
        check(replace(contact(true, true, 25), nearbyPlayer, false, Signal.SIGHT), "a much closer enemy wins");

        Vec3 source = new Vec3(0, .8, 0), eyes = new Vec3(4, 1.62, 0), chest = new Vec3(4, 1, 0);
        AABB eyeObstruction = new AABB(1.9, 1.15, -.5, 2.1, 1.35, .5);
        check(!clear(source, eyes, List.of(eyeObstruction)), "fixture obscures the original eye-to-eye ray");
        check(CombatPerception.visible(source, eyes, chest, (from, to) -> clear(from, to, List.of(eyeObstruction))),
                "an exposed torso remains detectable by a low mutant");
        AABB wall = new AABB(1.9, 0, -.5, 2.1, 3, .5);
        check(!CombatPerception.visible(source, eyes, chest, (from, to) -> clear(from, to, List.of(wall))),
                "the extra sight line cannot detect through a solid wall");
        check(CombatPerception.visible(source, eyes, chest, (from, to) -> clear(from, to, List.of())),
                "open point-blank contact remains visible");
        System.out.println("Threat selection: " + checks + " regression checks passed (no world or game started).");
    }
    private static boolean clear(Vec3 from, Vec3 to, List<AABB> obstacles) {
        return obstacles.stream().noneMatch(box -> box.contains(from) || box.clip(from, to).isPresent());
    }
}
