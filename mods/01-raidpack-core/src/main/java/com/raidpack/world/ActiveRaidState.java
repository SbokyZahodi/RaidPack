package com.raidpack.world;

import com.raidpack.ExampleMod;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Server-owned holder for the currently active singleplayer raid modifier
 * and optional operator override for the next raid.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ActiveRaidState {
    private static volatile boolean active;
    private static volatile RaidModifier current = RaidModifier.NONE;
    private static volatile RaidModifier queuedOverride;
    private static volatile String activeLocationId = "";

    private ActiveRaidState() {
    }

    public static void begin(String locationId, RaidModifier modifier) {
        active = true;
        activeLocationId = locationId == null ? "" : locationId;
        current = enabledOrNone(modifier);
    }

    public static void setModifier(RaidModifier modifier) {
        if (active) {
            current = enabledOrNone(modifier);
        }
    }

    private static RaidModifier enabledOrNone(RaidModifier modifier) {
        return modifier == null || !modifier.isEnabled() ? RaidModifier.NONE : modifier;
    }

    public static void clear() {
        active = false;
        activeLocationId = "";
        current = RaidModifier.NONE;
    }

    public static boolean isActive() {
        return active;
    }

    public static RaidModifier current() {
        return active ? current : RaidModifier.NONE;
    }

    public static String activeLocationId() {
        return activeLocationId;
    }

    public static void queueOverride(RaidModifier modifier) {
        queuedOverride = modifier;
    }

    /** Pre-rolls and caches the next raid modifier without consuming it so the hideout radio can forecast it honestly. */
    public static RaidModifier peekOrRollNext(java.util.function.IntUnaryOperator nextInt) {
        if (queuedOverride == null) {
            queuedOverride = RaidModifier.roll(nextInt);
        }
        return enabledOrNone(queuedOverride);
    }

    /** Returns the already queued/pre-rolled modifier for the next raid, or null if none is decided yet. */
    public static RaidModifier peekNext() {
        return queuedOverride == null ? null : enabledOrNone(queuedOverride);
    }

    public static RaidModifier consumeOverrideOrRoll(java.util.function.IntUnaryOperator nextInt) {
        RaidModifier override = queuedOverride;
        queuedOverride = null;
        if (override != null) {
            return override;
        }
        return RaidModifier.roll(nextInt);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clear();
        queuedOverride = null;
    }
}
