package com.raidpack.ai.awareness;

import com.raidpack.simulation.api.Faction;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/**
 * Consequences of a player killing a fellow stalker: the stalker channel
 * loses reputation, and the victim's living squadmates remember the killer
 * for a while, so they may fight back despite sharing the player's faction.
 */
public final class StalkerKillRules {
    public static final int KILL_REPUTATION_PENALTY = -75;
    public static final String KILLER_KEY = "project_y_squad_killer";
    public static final String KILLER_EXPIRY_KEY = "project_y_squad_killer_until";
    /** How long squadmates keep counting the killer as a legitimate target (5 minutes). */
    public static final long MARK_TICKS = 6000L;

    private StalkerKillRules() {}

    public static boolean penalizes(Faction victimFaction, boolean killerIsPlayer) {
        return killerIsPlayer && victimFaction == Faction.STALKER;
    }

    public static void markKiller(CompoundTag data, UUID killerId, long now) {
        data.putUUID(KILLER_KEY, killerId);
        data.putLong(KILLER_EXPIRY_KEY, now + MARK_TICKS);
    }

    public static boolean isMarkedKiller(CompoundTag data, UUID threatId, long now) {
        return data != null && threatId != null && data.hasUUID(KILLER_KEY)
                && data.getLong(KILLER_EXPIRY_KEY) > now
                && threatId.equals(data.getUUID(KILLER_KEY));
    }
}
