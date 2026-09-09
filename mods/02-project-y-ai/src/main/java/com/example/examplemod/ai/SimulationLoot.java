package com.example.examplemod.ai;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.example.examplemod.extraction.AgropromRaid;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Replaces loose item drops of simulation mobs with a loot backpack.
 *
 * <p>Simulation NPCs (tag {@code project_y_simulation}) must never scatter
 * items around the corpse: on death every vanilla drop is collected into a
 * {@link LootBackpackEntity}. Equipped gear is never transferred — the
 * backpack receives only the {@link NpcLootTable} rolls (cash, ammo,
 * medicine, a rare PDA).</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SimulationLoot {
    private static final String KEY_LOOT_SPAWNED = "project_y_sim_loot_spawned";

    /** Death entity -&gt; backpack entity, consumed by the drops handler. */
    private static final Map<UUID, UUID> PENDING = new HashMap<>();

    private SimulationLoot() {
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob member)
                || !member.getTags().contains(TaczSimulationAdapter.TAG)
                || member instanceof MutantEntity
                || !(member.level() instanceof ServerLevel level)) {
            return;
        }
        dropStaleLinks(level);
        spawnBackpack(member, level);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Mob member)
                || !member.getTags().contains(TaczSimulationAdapter.TAG)
                || member instanceof MutantEntity
                || event.getEntity().level().isClientSide
                || !(event.getEntity().level() instanceof ServerLevel level)) {
            return;
        }
        if (event.getDrops().isEmpty()) {
            PENDING.remove(member.getUUID());
            return;
        }

        LootBackpackEntity backpack = findBackpack(member, level);
        if (backpack == null) {
            backpack = spawnBackpack(member, level);
        }
        if (backpack == null) {
            return;
        }

        for (ItemEntity drop : event.getDrops()) {
            ItemStack remainder = addStack(backpack, drop.getItem());
            drop.setItem(remainder);
        }
        event.getDrops().removeIf(drop -> drop.getItem().isEmpty());
        PENDING.remove(member.getUUID());
    }

    private static LootBackpackEntity findBackpack(Mob member, ServerLevel level) {
        UUID backpackId = PENDING.get(member.getUUID());
        if (backpackId != null && level.getEntity(backpackId) instanceof LootBackpackEntity found) {
            return found;
        }
        LootBackpackEntity nearest = null;
        double nearestDistance = 9.0D;
        for (LootBackpackEntity candidate
                : level.getEntities(ExampleMod.LOOT_BACKPACK.get(), nearby -> true)) {
            double distance = candidate.distanceToSqr(member);
            if (distance < nearestDistance) {
                nearest = candidate;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    private static LootBackpackEntity spawnBackpack(Mob member, ServerLevel level) {
        if (member.getPersistentData().getBoolean(KEY_LOOT_SPAWNED)) {
            UUID existing = PENDING.get(member.getUUID());
            if (existing != null && level.getEntity(existing) instanceof LootBackpackEntity found) {
                return found;
            }
            return null;
        }
        member.getPersistentData().putBoolean(KEY_LOOT_SPAWNED, true);

        LootBackpackEntity backpack = ExampleMod.LOOT_BACKPACK.get().create(level);
        if (backpack == null) {
            return null;
        }
        backpack.setPos(member.getX(), member.getY() + 0.1D, member.getZ());
        backpack.setCustomName(Component.literal("РЮКЗАК // ЗОНА"));
        backpack.setRaidId(AgropromRaid.RAID_ID);

        // Equipped gear never drops: the corpse yields only the loot table.
        NpcLootTable.fill(backpack, member, level);

        if (level.addFreshEntity(backpack)) {
            PENDING.put(member.getUUID(), backpack.getUUID());
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF,
                    member.getX(), member.getY() + 0.6D, member.getZ(),
                    12, 0.25D, 0.2D, 0.25D, 0.02D);
            return backpack;
        }
        return null;
    }

    /**
     * Puts the stack into the backpack, merging with matching stacks first.
     *
     * @return the remainder that did not fit.
     */
    private static ItemStack addStack(LootBackpackEntity backpack, ItemStack stack) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack remainder = stack.copy();
        for (int slot = 0; slot < backpack.getContainerSize() && !remainder.isEmpty(); slot++) {
            ItemStack existing = backpack.getItem(slot);
            if (existing.isEmpty() || !ItemStack.isSameItemSameTags(existing, remainder)) {
                continue;
            }
            int space = Math.min(existing.getMaxStackSize(), backpack.getMaxStackSize()) - existing.getCount();
            if (space <= 0) {
                continue;
            }
            int moved = Math.min(space, remainder.getCount());
            existing.grow(moved);
            remainder.shrink(moved);
            backpack.setChanged();
        }
        for (int slot = 0; slot < backpack.getContainerSize() && !remainder.isEmpty(); slot++) {
            if (!backpack.getItem(slot).isEmpty()) {
                continue;
            }
            int place = Math.min(remainder.getCount(),
                    Math.min(remainder.getMaxStackSize(), backpack.getMaxStackSize()));
            ItemStack placed = remainder.copy();
            placed.setCount(place);
            backpack.setItem(slot, placed);
            remainder.shrink(place);
        }
        return remainder;
    }

    private static void dropStaleLinks(ServerLevel level) {
        PENDING.entrySet().removeIf(entry -> level.getEntity(entry.getValue()) == null);
    }
}
