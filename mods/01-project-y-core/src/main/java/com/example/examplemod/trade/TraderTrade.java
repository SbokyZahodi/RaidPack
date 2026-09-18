package com.example.examplemod.trade;

import com.example.examplemod.ExampleMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

import java.util.Optional;

/**
 * Shared trader contract between the AI-owned entity and the server-side
 * purchase validation. The entity class itself lives in the AI module; this
 * helper only relies on the core-registered entity type and the persistent
 * trader id so the network layer never depends on AI classes.
 */
public final class TraderTrade {
    /** Persistent-data key holding the PDA trader id (e.g. {@code "centa"}). */
    public static final String KEY_TRADER_ID = "project_y_trader_id";
    /**
     * The only contact who trades. Every base NPC opens through the same
     * shop code, but only the merchant's id unlocks the screen — all other
     * contacts are quest-givers and redirect the player to the PDA board.
     */
    public static final String MERCHANT_TRADER_ID = "centa";
    /** A buyer must stand within this distance of the trader to purchase. */
    public static final double INTERACT_RANGE = 5.0D;

    private TraderTrade() {
    }

    /** Finds a living trader with the given id near the player. */
    public static Optional<Entity> findNearby(ServerPlayer player, String traderId) {
        if (player == null || traderId == null || traderId.isBlank()) {
            return Optional.empty();
        }
        AABB box = player.getBoundingBox().inflate(INTERACT_RANGE);
        for (Entity candidate : player.serverLevel().getEntities(
                ExampleMod.TRADER.get(), box, Entity::isAlive)) {
            if (traderId.equals(candidate.getPersistentData().getString(KEY_TRADER_ID))) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    /**
     * OFT Legacy suit id worn as the trader's body. The renderer draws the
     * full-body suit model directly, so no Steve skin and no armor-layer
     * equipment are involved on either side.
     */
    public static String suitIdForTrader(String traderId) {
        if (traderId == null) {
            return "seva";
        }
        return switch (traderId) {
            case "grinch" -> "berill";
            case "umnik" -> "zarya";
            case "skif" -> "gorka";
            case "voron" -> "albatros_scout";
            default -> "seva";
        };
    }
}
