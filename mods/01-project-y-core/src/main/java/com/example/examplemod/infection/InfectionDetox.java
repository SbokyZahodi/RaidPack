package com.example.examplemod.infection;

import com.example.examplemod.ExampleMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Timed per-channel contamination clearance courses (e.g. 300 units over 15 seconds).
 * Reapplying the same channel refreshes its timer instead of doubling the rate.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class InfectionDetox {
    private static final String ROOT_KEY = "project_y_detox";
    private static final String KEY_TOTAL_UNITS = "units";
    private static final String KEY_DURATION = "duration";
    private static final String KEY_ELAPSED = "elapsed";

    private InfectionDetox() {
    }

    public static void start(ServerPlayer player, InfectionType type, int totalUnits, int durationTicks) {
        if (player == null || player.level().isClientSide || type == null
                || totalUnits <= 0 || durationTicks <= 0) {
            return;
        }
        CompoundTag root = player.getPersistentData().getCompound(ROOT_KEY);
        CompoundTag entry = new CompoundTag();
        entry.putInt(KEY_TOTAL_UNITS, totalUnits);
        entry.putInt(KEY_DURATION, durationTicks);
        entry.putInt(KEY_ELAPSED, 0);
        root.put(type.id(), entry);
        player.getPersistentData().put(ROOT_KEY, root);
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || !player.isAlive() || player.isSpectator()) {
            return;
        }
        CompoundTag playerData = player.getPersistentData();
        if (!playerData.contains(ROOT_KEY, Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag root = playerData.getCompound(ROOT_KEY);
        if (root.isEmpty()) {
            playerData.remove(ROOT_KEY);
            return;
        }
        InfectionLevels before = PlayerInfections.get(player);
        InfectionLevels updated = before;
        boolean dirty = false;
        for (InfectionType type : InfectionType.values()) {
            if (!root.contains(type.id(), Tag.TAG_COMPOUND)) {
                continue;
            }
            CompoundTag entry = root.getCompound(type.id());
            int totalUnits = entry.getInt(KEY_TOTAL_UNITS);
            int duration = entry.getInt(KEY_DURATION);
            int elapsed = entry.getInt(KEY_ELAPSED) + 1;
            int stepUnits = ToxicityRules.detoxStepUnits(elapsed, totalUnits, duration);
            if (stepUnits > 0) {
                updated = updated.reduce(type, stepUnits);
            }
            if (elapsed >= duration) {
                root.remove(type.id());
            } else {
                entry.putInt(KEY_ELAPSED, elapsed);
                root.put(type.id(), entry);
            }
            dirty = true;
        }
        if (root.isEmpty()) {
            playerData.remove(ROOT_KEY);
        } else if (dirty) {
            playerData.put(ROOT_KEY, root);
        }
        if (!updated.equals(before)) {
            PlayerInfections.setLevels(player, updated);
        }
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (event.isWasDeath()) {
            event.getEntity().getPersistentData().remove(ROOT_KEY);
            return;
        }
        CompoundTag source = event.getOriginal().getPersistentData();
        if (source.contains(ROOT_KEY, Tag.TAG_COMPOUND)) {
            event.getEntity().getPersistentData().put(ROOT_KEY, source.getCompound(ROOT_KEY).copy());
        }
    }
}
