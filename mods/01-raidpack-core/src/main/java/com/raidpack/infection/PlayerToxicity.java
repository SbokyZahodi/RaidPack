package com.raidpack.infection;

import com.raidpack.ExampleMod;
import com.raidpack.content.artefact.ArtefactProperties;
import com.raidpack.content.artefact.ArtefactProperties.Stat;
import com.raidpack.content.artefact.ArtefactProperties.UniqueEffect;
import com.raidpack.inventory.ArtefactEquipment;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Server-authoritative toxicity accumulated from field medicine and detox pills.
 * Reduces medicine effectiveness and healing speed, drives physical debuffs and
 * sensory distress at high levels, never deals direct lethal damage, clears
 * naturally over time and can be actively purged with Enterosorbent.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PlayerToxicity {
    private static final String KEY = "project_y_toxicity";
    private static final String LAST_CLEAR_TICK = "project_y_toxicity_last_tick";
    private static final String CLEAR_REM_KEY = "project_y_toxicity_clear_rem";
    private static final String DETOX_KEY = "project_y_toxicity_detox";
    private static final String KEY_TOTAL_UNITS = "units";
    private static final String KEY_DURATION = "duration";
    private static final String KEY_ELAPSED = "elapsed";

    private PlayerToxicity() {
    }

    public static int get(Player player) {
        if (player == null) {
            return 0;
        }
        return ToxicityRules.clamp(player.getPersistentData().getInt(KEY));
    }

    public static int add(ServerPlayer player, int amount) {
        if (player == null || player.level().isClientSide || amount <= 0) {
            return get(player);
        }
        int detoxQuarters = ArtefactEquipment.effects(player).quarters(Stat.DETOXIFICATION);
        int scaled = ToxicityRules.scaleDose(amount, detoxQuarters);
        int current = get(player);
        int updated = ToxicityRules.add(current, scaled);
        if (updated != current) {
            CompoundTag data = player.getPersistentData();
            data.putInt(KEY, updated);
            if (!data.contains(LAST_CLEAR_TICK, Tag.TAG_LONG)) {
                data.putLong(LAST_CLEAR_TICK, player.level().getGameTime());
            }
            PlayerInfections.sync(player);
        }
        return updated;
    }

    /** Starts or refreshes a timed active toxicity purge course (Enterosorbent). */
    public static void startDetox(ServerPlayer player, int totalUnits, int durationTicks) {
        if (player == null || player.level().isClientSide || totalUnits <= 0 || durationTicks <= 0) {
            return;
        }
        CompoundTag course = new CompoundTag();
        course.putInt(KEY_TOTAL_UNITS, totalUnits);
        course.putInt(KEY_DURATION, durationTicks);
        course.putInt(KEY_ELAPSED, 0);
        player.getPersistentData().put(DETOX_KEY, course);
    }

    public static void clear(Player player) {
        if (player == null) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        data.remove(KEY);
        data.remove(LAST_CLEAR_TICK);
        data.remove(CLEAR_REM_KEY);
        data.remove(DETOX_KEY);
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || !player.isAlive() || player.isCreative() || player.isSpectator()) {
            return;
        }
        CompoundTag data = player.getPersistentData();
        int value = get(player);
        boolean changed = false;

        // Advance active Enterosorbent purge course even if toxicity drops to zero mid-course.
        if (data.contains(DETOX_KEY, Tag.TAG_COMPOUND)) {
            CompoundTag course = data.getCompound(DETOX_KEY);
            int totalUnits = course.getInt(KEY_TOTAL_UNITS);
            int duration = course.getInt(KEY_DURATION);
            int elapsed = course.getInt(KEY_ELAPSED) + 1;
            int stepUnits = ToxicityRules.detoxStepUnits(elapsed, totalUnits, duration);
            if (stepUnits > 0 && value > 0) {
                int reduced = ToxicityRules.reduce(value, stepUnits);
                if (reduced != value) {
                    value = reduced;
                    changed = true;
                }
            }
            if (elapsed >= duration) {
                data.remove(DETOX_KEY);
            } else {
                course.putInt(KEY_ELAPSED, elapsed);
                data.put(DETOX_KEY, course);
            }
        }

        if (value <= 0) {
            data.remove(LAST_CLEAR_TICK);
            data.remove(CLEAR_REM_KEY);
            if (changed) {
                data.putInt(KEY, 0);
                PlayerInfections.sync(player);
            }
            return;
        }

        ArtefactProperties.Effects effects = ArtefactEquipment.effects(player);
        long now = player.level().getGameTime();
        long last = data.contains(LAST_CLEAR_TICK, Tag.TAG_LONG) ? data.getLong(LAST_CLEAR_TICK) : now;
        if (now > last) {
            int baseCleared = ToxicityRules.clearanceFor((int) Math.min(Integer.MAX_VALUE, now - last), now);
            data.putLong(LAST_CLEAR_TICK, now);
            if (baseCleared > 0) {
                ToxicityRules.ClearanceStep step = ToxicityRules.scaleClearance(
                        baseCleared,
                        effects.quarters(Stat.DETOXIFICATION),
                        effects.has(UniqueEffect.KRIOGEN_THERMOSTASIS),
                        data.getInt(CLEAR_REM_KEY));
                data.putInt(CLEAR_REM_KEY, step.nextRemainder());
                if (step.cleared() > 0) {
                    int reduced = ToxicityRules.reduce(value, step.cleared());
                    if (reduced != value) {
                        value = reduced;
                        changed = true;
                    }
                }
            }
        }
        if (changed) {
            data.putInt(KEY, value);
            if (value <= 0) {
                data.remove(CLEAR_REM_KEY);
            }
            PlayerInfections.sync(player);
        }
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (event.isWasDeath()) {
            clear(event.getEntity());
            return;
        }
        CompoundTag source = event.getOriginal().getPersistentData();
        CompoundTag target = event.getEntity().getPersistentData();
        if (source.contains(KEY)) {
            target.putInt(KEY, source.getInt(KEY));
        }
        if (source.contains(LAST_CLEAR_TICK, Tag.TAG_LONG)) {
            target.putLong(LAST_CLEAR_TICK, source.getLong(LAST_CLEAR_TICK));
        }
        if (source.contains(CLEAR_REM_KEY)) {
            target.putInt(CLEAR_REM_KEY, source.getInt(CLEAR_REM_KEY));
        }
        if (source.contains(DETOX_KEY, Tag.TAG_COMPOUND)) {
            target.put(DETOX_KEY, source.getCompound(DETOX_KEY).copy());
        }
    }
}
