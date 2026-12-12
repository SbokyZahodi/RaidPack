package com.raidpack.achievement;

import com.raidpack.ExampleMod;
import com.raidpack.armor.ArmorProgression;
import com.raidpack.content.artefact.ArtefactContainerItem;
import com.raidpack.content.artefact.ArtefactItem;
import com.raidpack.content.artefact.ArtefactProperties;
import com.raidpack.infection.InfectionLevels;
import com.raidpack.infection.PlayerInfections;
import com.raidpack.inventory.ArtefactEquipment;
import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.ShowAchievementUnlockedPacket;
import com.raidpack.network.SyncAchievementsPacket;
import com.raidpack.pda.RatingData;
import com.raidpack.pda.RatingProgression;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * Server-authoritative achievement progression, persistence and networking.
 *
 * <p>All gameplay modules funnel their confirmed events here. Progress is
 * strictly per-character (stored in persistent player data and copied across
 * death/respawn clones). Creative and spectator players do not earn
 * achievements through normal gameplay.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYAchievements {
    private ProjectYAchievements() {}

    public static AchievementState state(ServerPlayer player) {
        if (player == null) return new AchievementState();
        return AchievementState.load(player.getPersistentData().getCompound(AchievementState.ROOT_KEY));
    }

    private static void save(ServerPlayer player, AchievementState state) {
        if (player == null || state == null) return;
        player.getPersistentData().put(AchievementState.ROOT_KEY, state.save());
    }

    private static boolean eligible(ServerPlayer player) {
        return player != null && !player.isCreative() && !player.isSpectator();
    }

    private static void commitAndNotify(ServerPlayer player, AchievementState state,
                                        List<AchievementState.Unlock> unlocks, boolean sendToast) {
        save(player, state);
        sync(player, state);
        if (sendToast && unlocks != null) {
            for (AchievementState.Unlock unlock : unlocks) {
                ModNetworking.sendToPlayer(player, new ShowAchievementUnlockedPacket(unlock.id(), unlock.tier()));
            }
        }
    }

    public static void sync(ServerPlayer player) {
        if (player == null) return;
        sync(player, state(player));
    }

    private static void sync(ServerPlayer player, AchievementState state) {
        if (player == null || state == null) return;
        ModNetworking.sendToPlayer(player, SyncAchievementsPacket.fromState(state));
    }

    /** Called when a raid actually deploys to the field. */
    public static void onRaidStarted(ServerPlayer player) {
        if (player == null) return;
        AchievementState state = state(player);
        state.beginRaid();
        List<AchievementState.Unlock> unlocks = List.of();
        if (eligible(player) && hasFullMasterContainer(player)) {
            unlocks = state.unlock(AchievementCatalog.FULL_LOADOUT, System.currentTimeMillis());
        }
        commitAndNotify(player, state, unlocks, true);
    }

    /** True when the player wears a Master (tier 3) container with all 3 chambers filled. */
    public static boolean hasFullMasterContainer(ServerPlayer player) {
        if (player == null) return false;
        ItemStack equipped = ArtefactEquipment.of(player).getItem(0);
        if (!(equipped.getItem() instanceof ArtefactContainerItem container) || container.tier() < 3) {
            return false;
        }
        NonNullList<ItemStack> chambers = ArtefactContainerItem.contents(equipped);
        if (chambers.size() < ArtefactProperties.CAPACITY) return false;
        for (int i = 0; i < ArtefactProperties.CAPACITY; i++) {
            ItemStack chamber = chambers.get(i);
            if (chamber.isEmpty() || !(chamber.getItem() instanceof ArtefactItem)) {
                return false;
            }
        }
        return true;
    }

    /** Marks that the player experienced a blowout strike while inside an active raid. */
    public static void onBlowoutStrike(ServerPlayer player) {
        if (!eligible(player) || !player.isAlive() || !RatingData.hasRaid(player.getPersistentData())) return;
        AchievementState state = state(player);
        if (state.blowoutStruck()) return;
        state.markBlowoutStruck();
        save(player, state);
    }

    public static void onAirdropCaptured(ServerPlayer player) {
        if (!eligible(player)) return;
        AchievementState state = state(player);
        if (state.airdropLooted()) return;
        state.markAirdropLooted();
        save(player, state);
    }

    public static void onTipStashOpened(ServerPlayer player) {
        if (!eligible(player)) return;
        AchievementState state = state(player);
        if (state.tipStashOpened()) return;
        state.markTipStashOpened();
        save(player, state);
    }

    public static void onBossKilled(ServerPlayer player, String bossId) {
        if (!eligible(player) || !"polkovnik".equals(bossId)) return;
        AchievementState state = state(player);
        List<AchievementState.Unlock> unlocks = state.unlock(AchievementCatalog.RETIRED_COLONEL, System.currentTimeMillis());
        if (!unlocks.isEmpty()) commitAndNotify(player, state, unlocks, true);
    }

    public static void onRiftClaimed(ServerPlayer player) {
        if (!eligible(player)) return;
        AchievementState state = state(player);
        List<AchievementState.Unlock> unlocks = state.unlock(AchievementCatalog.MATTER_GENERATOR, System.currentTimeMillis());
        if (!unlocks.isEmpty()) commitAndNotify(player, state, unlocks, true);
    }

    public static void onUnstableCaseOpened(ServerPlayer player) {
        if (!eligible(player)) return;
        AchievementState state = state(player);
        List<AchievementState.Unlock> unlocks = state.unlock(AchievementCatalog.BITES_HARD, System.currentTimeMillis());
        if (!unlocks.isEmpty()) commitAndNotify(player, state, unlocks, true);
    }

    public static void onSquadAssistCompleted(ServerPlayer player) {
        if (!eligible(player)) return;
        AchievementState state = state(player);
        List<AchievementState.Unlock> unlocks = state.unlock(AchievementCatalog.LAST_RECORD, System.currentTimeMillis());
        if (!unlocks.isEmpty()) commitAndNotify(player, state, unlocks, true);
    }

    public static void onFieldTradeCompleted(ServerPlayer player) {
        if (!eligible(player)) return;
        AchievementState state = state(player);
        List<AchievementState.Unlock> unlocks = state.unlock(AchievementCatalog.CHANCE_ENCOUNTER, System.currentTimeMillis());
        if (!unlocks.isEmpty()) commitAndNotify(player, state, unlocks, true);
    }

    public static void onContractCompleted(ServerPlayer player) {
        if (!eligible(player)) return;
        AchievementState state = state(player);
        List<AchievementState.Unlock> unlocks = state.addProgress(AchievementCatalog.MERCENARY, 1, System.currentTimeMillis());
        commitAndNotify(player, state, unlocks, true);
    }

    public static void onRatingUpdated(ServerPlayer player, int rating) {
        if (!eligible(player)) return;
        if (RatingProgression.rankFor(rating).ordinal() < RatingProgression.Rank.VETERAN.ordinal()) return;
        AchievementState state = state(player);
        List<AchievementState.Unlock> unlocks = state.unlock(AchievementCatalog.ZONE_VETERAN, System.currentTimeMillis());
        if (!unlocks.isEmpty()) commitAndNotify(player, state, unlocks, true);
    }

    public static void onArmorUpgraded(ServerPlayer player, ItemStack armor) {
        if (!eligible(player) || !ArmorProgression.isFullyUpgraded(armor)) return;
        AchievementState state = state(player);
        List<AchievementState.Unlock> unlocks = state.unlock(AchievementCatalog.BLUE_TAPE, System.currentTimeMillis());
        if (!unlocks.isEmpty()) commitAndNotify(player, state, unlocks, true);
    }

    /** Tracks the player's current rouble balance for the simultaneous 1 000 000 ₽ achievement. */
    public static void onBalanceChanged(ServerPlayer player, int balance) {
        if (!eligible(player)) return;
        AchievementState state = state(player);
        AchievementState.Entry current = state.entry(AchievementCatalog.MONEY_BAG);
        if (current.unlocked()) return;
        int clamped = Math.max(0, Math.min(balance, AchievementCatalog.MONEY_BAG_THRESHOLD));
        if (clamped == current.progress()) return;
        List<AchievementState.Unlock> unlocks = state.setProgress(
                AchievementCatalog.MONEY_BAG, clamped, System.currentTimeMillis());
        commitAndNotify(player, state, unlocks, true);
    }

    /** Called on raid death or failed raid settlement (resets consecutive streak). */
    public static void onRaidFailed(ServerPlayer player) {
        if (player == null) return;
        AchievementState state = state(player);
        state.resetStreak();
        save(player, state);
        sync(player, state);
    }

    /** Called on non-failed abort (clears transient raid flags without breaking streak). */
    public static void onRaidAborted(ServerPlayer player) {
        if (player == null) return;
        AchievementState state = state(player);
        state.clearActiveRaidFlags();
        save(player, state);
    }

    /**
     * Evaluates extraction-gated achievements before the raid loot marks are cleared.
     *
     * @param extractedLootStacks stacks marked as loot of this raid session
     */
    public static List<AchievementState.Unlock> onRaidExtracted(
            ServerPlayer player,
            List<ItemStack> extractedLootStacks,
            int completedAssignments,
            int remainingAssignments,
            long extractedValue) {
        if (player == null) return List.of();
        AchievementState state = state(player);
        if (!eligible(player)) {
            state.clearActiveRaidFlags();
            save(player, state);
            return List.of();
        }

        boolean criticalHealth = player.getMaxHealth() > 0.0F
                && player.getHealth() <= player.getMaxHealth() * AchievementCatalog.CRITICAL_HEALTH_FRACTION;
        InfectionLevels infections = PlayerInfections.get(player);
        int maxInfection = Math.max(
                Math.max(infections.bio(), infections.thermal()),
                Math.max(infections.radiation(), infections.psi()));
        boolean activeInfection = maxInfection >= AchievementCatalog.ACTIVE_INFECTION_THRESHOLD;

        boolean maxBrightness = false;
        boolean epicArtefact = false;
        if (extractedLootStacks != null) {
            for (ItemStack stack : extractedLootStacks) {
                if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof ArtefactItem)) continue;
                if (ArtefactItem.brightness(stack) >= 4) maxBrightness = true;
                if (stack.getRarity() == Rarity.EPIC) epicArtefact = true;
            }
        }

        var check = new AchievementState.ExtractionCheck(
                criticalHealth, activeInfection, maxBrightness, epicArtefact,
                completedAssignments, remainingAssignments, extractedValue);
        List<AchievementState.Unlock> unlocks = state.settleExtraction(check, System.currentTimeMillis());
        commitAndNotify(player, state, unlocks, true);
        return unlocks;
    }

    /** Administrative command helper: grants one achievement (or next tier). */
    public static List<AchievementState.Unlock> grantAdmin(ServerPlayer player, String id) {
        if (player == null) return List.of();
        AchievementState state = state(player);
        List<AchievementState.Unlock> unlocks = state.unlock(id, System.currentTimeMillis());
        if (!unlocks.isEmpty()) commitAndNotify(player, state, unlocks, true);
        return unlocks;
    }

    /** Administrative command helper: wipes all achievement progress for this character. */
    public static void resetAdmin(ServerPlayer player) {
        if (player == null) return;
        AchievementState state = state(player);
        state.resetAll();
        save(player, state);
        sync(player, state);
    }

    @SubscribeEvent
    public static void onAchievementPlayerClone(PlayerEvent.Clone event) {
        AchievementState.copy(event.getOriginal().getPersistentData(),
                event.getEntity().getPersistentData());
    }

    @SubscribeEvent
    public static void onAchievementPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            onBalanceChanged(player, ProjectYCurrency.getRoubles(player));
            sync(player);
        }
    }

    @SubscribeEvent
    public static void onAchievementPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }
}
