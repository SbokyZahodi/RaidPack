package com.example.examplemod.pda;

import com.example.examplemod.ExampleMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Server-authoritative faction reputation lifecycle.
 *
 * <p>Reputation is awarded by the quest that the faction issued and is copied
 * across death/respawn exactly like the global rating. Client snapshots travel
 * inside {@code SyncPdaRatingPacket}, so this class never opens its own
 * network channel.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYFactionReputation {
    private ProjectYFactionReputation() {
    }

    public static int get(Player player, int factionIndex) {
        return player == null ? 0
                : FactionReputationData.get(player.getPersistentData(), factionIndex);
    }

    public static int[] all(Player player) {
        int[] empty = new int[ProjectYPdaCatalog.FACTIONS.size()];
        return player == null ? empty : FactionReputationData.all(player.getPersistentData());
    }

    /** Award points to the issuing faction; returns the delta actually earned after the cap. */
    public static int add(ServerPlayer player, int factionIndex, int delta) {
        if (player == null || delta == 0) {
            return 0;
        }
        return FactionReputationData.add(player.getPersistentData(), factionIndex, delta);
    }

    /** Sets an exact value for operator commands; returns the stored value. */
    public static int set(ServerPlayer player, int factionIndex, int value) {
        if (player == null) {
            return 0;
        }
        return FactionReputationData.set(player.getPersistentData(), factionIndex, value);
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        FactionReputationData.copy(event.getOriginal().getPersistentData(),
                event.getEntity().getPersistentData());
    }
}
