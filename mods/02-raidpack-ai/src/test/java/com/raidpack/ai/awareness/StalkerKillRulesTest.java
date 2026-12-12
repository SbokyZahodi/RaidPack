package com.raidpack.ai.awareness;

import com.raidpack.pda.FactionReputationData;
import com.raidpack.pda.RatingData;
import com.raidpack.simulation.api.Faction;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/** Offline checks for the stalker-kill penalty and the squad killer mark. */
public final class StalkerKillRulesTest {
    public static void main(String[] args) {
        check(StalkerKillRules.KILL_REPUTATION_PENALTY == -75,
                "a stalker kill costs 75 reputation");
        CompoundTag playerData = new CompoundTag();
        RatingData.change(playerData, 200);
        check(RatingData.change(playerData, StalkerKillRules.KILL_REPUTATION_PENALTY) == 125,
                "a stalker kill reduces global character rating by 75");
        FactionReputationData.set(playerData, 0, 100);
        check(FactionReputationData.add(playerData, 0, StalkerKillRules.KILL_REPUTATION_PENALTY) == -75
                        && FactionReputationData.get(playerData, 0) == 25,
                "a stalker kill reduces stalker-channel reputation by 75");
        check(StalkerKillRules.penalizes(Faction.STALKER, true),
                "a player killing a stalker is penalized");
        check(!StalkerKillRules.penalizes(Faction.BANDIT, true),
                "killing another faction's fighter carries no stalker penalty");
        check(!StalkerKillRules.penalizes(Faction.STALKER, false),
                "NPC-on-NPC deaths never cost the player reputation");
        check(!StalkerKillRules.penalizes(Faction.NONE, true),
                "factionless victims are not stalkers");

        CompoundTag data = new CompoundTag();
        UUID killer = UUID.randomUUID();
        UUID bystander = UUID.randomUUID();
        check(!StalkerKillRules.isMarkedKiller(data, killer, 100),
                "an unmarked squadmate treats fellow stalkers as off-limits");
        StalkerKillRules.markKiller(data, killer, 100);
        check(StalkerKillRules.isMarkedKiller(data, killer, 100),
                "the killer is remembered immediately after the death");
        check(StalkerKillRules.isMarkedKiller(data, killer,
                        100 + StalkerKillRules.MARK_TICKS - 1),
                "the mark lasts for its full window");
        check(!StalkerKillRules.isMarkedKiller(data, killer,
                        100 + StalkerKillRules.MARK_TICKS),
                "the mark expires instead of a permanent vendetta");
        check(!StalkerKillRules.isMarkedKiller(data, bystander, 101),
                "only the killer becomes a legitimate target");
        System.out.println("Stalker kills: penalty and squad killer mark passed (no game started).");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
