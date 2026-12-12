package com.raidpack.ai;

import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.api.FactionMembership;
import com.raidpack.simulation.api.SimulationTypes.LootTransfer;
import com.raidpack.inventory.LootContainerSlot;
import com.raidpack.inventory.LootGridLayout;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;

/** One pre-rolled, finite inventory per identity. SNBT is an opaque versioned adapter payload. */
public final class NpcSupplies {
    public static final String KEY = "project_y_supplies";
    public static final int SLOTS = LootGridLayout.DEFAULT_CAPACITY;
    private NpcSupplies() {}
    public static CompoundTag prepare(Mob mob, String template, Faction faction, ServerLevel level) {
        SimpleContainer loot = new SimpleContainer(SLOTS);
        NpcLootTable.fill(loot, mob, SquadRank.forTemplate(template), faction, level);
        return prepare(mob, template, faction, loot);
    }

    /** Data-driven reward path: the caller owns the finite loot plan. */
    public static CompoundTag prepare(Mob mob, String template, Faction faction, Container loot) {
        CompoundTag state = new CompoundTag();
        state.putInt("Version", 1); state.putString("Template", template); state.putString("Faction", faction.id());
        writeLoot(state, loot); captureEquipment(state, mob);
        return state;
    }
    public static CompoundTag decode(String payload) {
        try {
            CompoundTag tag = TagParser.parseTag(payload);
            if (tag.getInt("Version") != 1) throw new IllegalArgumentException("Unsupported NPC supplies version");
            return tag;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException error) {
            throw new IllegalArgumentException("Invalid NPC supplies", error);
        }
    }
    public static void captureEquipment(CompoundTag state, Mob mob) {
        CompoundTag gear = new CompoundTag();
        for (EquipmentSlot slot : EquipmentSlot.values()) gear.put(slot.getName(), mob.getItemBySlot(slot).save(new CompoundTag()));
        state.put("Equipment", gear);
    }
    public static void restoreEquipment(CompoundTag state, Mob mob) {
        CompoundTag gear = state.getCompound("Equipment");
        for (EquipmentSlot slot : EquipmentSlot.values()) mob.setItemSlot(slot, ItemStack.of(gear.getCompound(slot.getName())));
    }
    public static SimpleContainer readLoot(CompoundTag state) {
        NonNullList<ItemStack> items = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(state.getCompound("Loot"), items);
        SimpleContainer container = new SimpleContainer(SLOTS);
        for (int i = 0; i < SLOTS; i++) container.setItem(i, items.get(i));
        return container;
    }
    public static void writeLoot(CompoundTag state, Container container) {
        NonNullList<ItemStack> items = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
        for (int i = 0; i < Math.min(SLOTS, container.getContainerSize()); i++) items.set(i, container.getItem(i).copy());
        CompoundTag loot = new CompoundTag(); ContainerHelper.saveAllItems(loot, items); state.put("Loot", loot);
    }
    public static LootTransfer transfer(String recipient, String body) {
        CompoundTag first = decode(recipient), second = decode(body);
        SimpleContainer inventory = readLoot(first), remains = readLoot(second);
        take(inventory, remains); writeLoot(first, inventory); writeLoot(second, remains);
        return new LootTransfer(first.toString(), second.toString());
    }
    public static boolean canTake(Mob npc, Container body) {
        if (!npc.getPersistentData().contains(KEY)) return false;
        SimpleContainer inventory = readLoot(npc.getPersistentData().getCompound(KEY));
        for (int i = 0; i < body.getContainerSize(); i++) if (canTake(inventory, body.getItem(i))) return true;
        return false;
    }
    public static void take(Mob npc, Container body) {
        CompoundTag state = npc.getPersistentData().getCompound(KEY);
        SimpleContainer inventory = readLoot(state);
        take(inventory, body); writeLoot(state, inventory);
    }
    static boolean canTake(SimpleContainer inventory, ItemStack stack) {
        if (stack.isEmpty()) return false;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack existing = inventory.getItem(slot);
            if (!existing.isEmpty() && ItemStack.isSameItemSameTags(existing, stack)
                    && existing.getCount() < Math.min(existing.getMaxStackSize(), inventory.getMaxStackSize())) return true;
            if (existing.isEmpty() && new LootContainerSlot(inventory, slot).mayPlace(stack)) return true;
        }
        return false;
    }

    static void take(SimpleContainer inventory, Container body) {
        for (int i = 0; i < body.getContainerSize(); i++) {
            ItemStack stack = body.getItem(i);
            if (stack.isEmpty()) continue;
            ItemStack remainder = stack.copy();
            // Merge first; new stacks must fit the same 30-cell grid as the corpse UI.
            for (int slot = 0; slot < inventory.getContainerSize() && !remainder.isEmpty(); slot++) {
                ItemStack existing = inventory.getItem(slot);
                if (existing.isEmpty() || !ItemStack.isSameItemSameTags(existing, remainder)) continue;
                int amount = Math.min(remainder.getCount(),
                        Math.min(existing.getMaxStackSize(), inventory.getMaxStackSize()) - existing.getCount());
                if (amount <= 0) continue;
                existing.grow(amount);
                remainder.shrink(amount);
                inventory.setChanged();
            }
            for (int slot = 0; slot < inventory.getContainerSize() && !remainder.isEmpty(); slot++) {
                if (!inventory.getItem(slot).isEmpty()
                        || !new LootContainerSlot(inventory, slot).mayPlace(remainder)) continue;
                int amount = Math.min(remainder.getCount(),
                        Math.min(remainder.getMaxStackSize(), inventory.getMaxStackSize()));
                inventory.setItem(slot, remainder.split(amount));
            }
            body.setItem(i, remainder);
        }
    }
    /** Returns the strongest medkit currently carried in this NPC's finite supplies, without consuming it. */
    public static com.raidpack.ai.tactics.NpcFieldHealing.HealKind availableMedkit(Mob npc) {
        if (npc == null || !npc.getPersistentData().contains(KEY)) {
            return com.raidpack.ai.tactics.NpcFieldHealing.HealKind.NONE;
        }
        SimpleContainer inventory = readLoot(npc.getPersistentData().getCompound(KEY));
        var best = com.raidpack.ai.tactics.NpcFieldHealing.HealKind.NONE;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var kind = medkitKind(inventory.getItem(i));
            if (kind.healFraction() > best.healFraction()) best = kind;
        }
        return best;
    }

    /** Consumes one medkit from this NPC's finite supplies and persists the updated backpack. */
    public static com.raidpack.ai.tactics.NpcFieldHealing.HealKind consumeMedkit(Mob npc) {
        if (npc == null || !npc.getPersistentData().contains(KEY)) {
            return com.raidpack.ai.tactics.NpcFieldHealing.HealKind.NONE;
        }
        CompoundTag state = npc.getPersistentData().getCompound(KEY);
        SimpleContainer inventory = readLoot(state);
        int bestSlot = -1;
        var best = com.raidpack.ai.tactics.NpcFieldHealing.HealKind.NONE;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var kind = medkitKind(inventory.getItem(i));
            if (kind.healFraction() > best.healFraction()) {
                best = kind;
                bestSlot = i;
            }
        }
        if (bestSlot < 0) return com.raidpack.ai.tactics.NpcFieldHealing.HealKind.NONE;
        ItemStack stack = inventory.getItem(bestSlot);
        stack.shrink(1);
        if (stack.isEmpty()) inventory.setItem(bestSlot, ItemStack.EMPTY);
        writeLoot(state, inventory);
        npc.getPersistentData().put(KEY, state);
        return best;
    }

    private static com.raidpack.ai.tactics.NpcFieldHealing.HealKind medkitKind(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return com.raidpack.ai.tactics.NpcFieldHealing.HealKind.NONE;
        if (stack.is(com.raidpack.medical.MedicalContent.SCI_MEDKIT.get()))
            return com.raidpack.ai.tactics.NpcFieldHealing.HealKind.SCI_MEDKIT;
        if (stack.is(com.raidpack.medical.MedicalContent.ARMY_MEDKIT.get()))
            return com.raidpack.ai.tactics.NpcFieldHealing.HealKind.ARMY_MEDKIT;
        if (stack.is(com.raidpack.medical.MedicalContent.MEDKIT.get()))
            return com.raidpack.ai.tactics.NpcFieldHealing.HealKind.MEDKIT;
        return com.raidpack.ai.tactics.NpcFieldHealing.HealKind.NONE;
    }

    /** Moves the existing inventory to a body; never rerolls on death. */
    public static void dropInto(Mob npc, Container body, ServerLevel level) {
        CompoundTag state = npc.getPersistentData().getCompound(KEY);
        if (state.isEmpty()) {
            state = prepare(npc, "project_y_raid", FactionMembership.of(npc), level);
            npc.getPersistentData().put(KEY, state);
        }
        SimpleContainer inventory = readLoot(state);
        for (int i = 0; i < Math.min(body.getContainerSize(), SLOTS); i++) {
            ItemStack stack = inventory.getItem(i).copy();
            // Supplies were prepared before raid activation. Bind PDA intel only once it becomes lootable;
            // the discovery handler preserves already bound/read metadata and never rerolls the items.
            com.raidpack.discovery.api.RaidIntelEvent.annotateNpc(level, stack, npc.blockPosition(), npc.getUUID());
            body.setItem(i, stack);
        }
    }
}
