package com.raidpack.armor;

import com.raidpack.ExampleMod;
import net.minecraft.client.resources.language.I18n;
import com.raidpack.infection.PlayerInfections;
import com.raidpack.inventory.ProjectYArmorStorage;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Runtime bridge for item-owned armor upgrades. Project suits use ArmorProgression;
 * the four legacy module IDs remain readable for old saves and unsupported armor.
 * Player defenses and utility effects come from the same tree; NPCs retain stock stats.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ArmorModifications {
    /** Legacy and current NBT key: existing saves keep their installed module. */
    public static final String KEY = "project_y_armor_module";
    /** Fixed selection order; the workshop and hover card render it as-is. */
    public static final List<String> IDS = List.of("lightweight", "plates", "life_support", "ion");
    /** Bullet protection fraction added by reinforced plates. */
    public static final float PLATE_BONUS = 0.05F;
    /** Movement speed multiplier while lightweight materials are fitted. */
    public static final float SPEED_BONUS = 0.05F;
    /** Health restored per second by the life-support module. */
    public static final float REGEN_PER_SECOND = 0.2F;
    /** Contamination units removed from every channel per second by the ion module. */
    public static final int ION_UNITS_PER_SECOND = 2;

    private static final UUID SPEED = UUID.fromString("c8596bda-16d3-4944-9015-7a42e48de421");
    private static final String REGEN_ACC = "project_y_armor_regen_acc";
    private static final String ION_TICKS = "project_y_armor_ion_ticks";
    private static final int ION_INTERVAL_TICKS = 20 / ION_UNITS_PER_SECOND;
    private static final float REGEN_PER_TICK = REGEN_PER_SECOND / 20.0F;

    private ArmorModifications() {
    }

    /** True only for the four current ids; legacy ids are migrated by {@link #canonical(String)}. */
    public static boolean valid(String id) {
        return id != null && IDS.contains(id);
    }

    /** Maps a stored or legacy id to a current one; unknown and missing values become {@code ""}. */
    public static String canonical(String raw) {
        if (raw == null) {
            return "";
        }
        return switch (raw) {
            case "mobility" -> "lightweight";
            case "regeneration" -> "life_support";
            case "lightweight", "plates", "life_support", "ion" -> raw;
            default -> "";
        };
    }

    /** Installed module id, or {@code ""} when the stack carries none. */
    public static String module(ItemStack armor) {
        if (armor == null || armor.isEmpty() || !armor.hasTag()) {
            return "";
        }
        CompoundTag tag = armor.getTag();
        return tag == null ? "" : canonical(tag.getString(KEY));
    }

    public static String title(String id) {
        return switch (canonical(id)) {
            case "lightweight" -> I18n.get("g5.armor.mod.lightweight");
            case "plates" -> I18n.get("g5.armor.mod.plates");
            case "life_support" -> I18n.get("g5.armor.mod.life_support");
            case "ion" -> I18n.get("g5.armor.mod.ion");
            default -> I18n.get("g5.armor.mod.none");
        };
    }

    public static String description(String id) {
        return switch (canonical(id)) {
            case "lightweight" -> I18n.get("g5.armor.mod.lightweight_desc");
            case "plates" -> I18n.get("g5.armor.mod.plates_desc");
            case "life_support" -> I18n.get("g5.armor.mod.life_support_desc");
            case "ion" -> I18n.get("g5.armor.mod.ion_desc");
            default -> I18n.get("g5.armor.mod.none_desc");
        };
    }

    /** Copy of the selection order so callers cannot reshape the pool. */
    public static List<String> pool() {
        return List.copyOf(IDS);
    }

    /**
     * Uniform pick from the module pool, excluding a valid {@code current} so
     * the workshop cannot offer a replacement that changes nothing.
     */
    public static String randomId(String current, RandomSource random) {
        RandomSource source = random != null ? random : RandomSource.create();
        String previous = canonical(current);
        List<String> candidates = new ArrayList<>(IDS.size());
        for (String id : IDS) {
            if (!id.equals(previous)) {
                candidates.add(id);
            }
        }
        return candidates.get(source.nextInt(candidates.size()));
    }

    /** Copies every original tag and durability; installation never repairs or replaces the suit. */
    public static ItemStack install(ItemStack armor, String id) {
        if (!valid(id) || armor == null || !ProjectYArmorStorage.isChestArmor(armor)
                || armor.getCount() != 1) {
            throw new IllegalArgumentException("Unsupported armor/module");
        }
        ItemStack result = armor.copy();
        result.getOrCreateTag().putString(KEY, id);
        return result;
    }

    /**
     * Suit numbers with the module bonus applied. Plates add
     * {@link #PLATE_BONUS} bullet protection but never pass
     * {@link ArmorStats#MAX_PROTECTION}; other modules leave the suit untouched.
     */
    public static ArmorStats adjusted(String id, ArmorStats base) {
        if (base == null) {
            return null;
        }
        if (!"plates".equals(canonical(id))) {
            return base;
        }
        return new ArmorStats(base.durability(),
                Math.min(ArmorStats.MAX_PROTECTION, base.bullet() + PLATE_BONUS),
                base.mutant(), base.bio(), base.thermal(), base.radiation(), base.psi());
    }

    /** Worn suit stats plus the fitted module; the damage handler uses this, not raw stats. */
    public static ArmorStats effectiveStats(LivingEntity entity) {
        try {
            if (entity == null) {
                return null;
            }
            return entity instanceof Player ? ArmorProgression.effective(wornArmor(entity)) : ArmorStats.wornStats(entity);
        } catch (Exception ignored) {
            // Registry/NBT not bootstrapped (unit tests): treat as no armor.
            return null;
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) {
            return;
        }
        boolean active = player.isAlive() && !player.isSpectator();
        ItemStack armor = ProjectYArmorStorage.loadFor(player).getArmor();
        ArmorProfile profile = ArmorProgression.profile(armor);
        if (profile != null) {
            boolean intact = active && ArmorDurability.protectionFactor(armor) > 0.0F;
            var state = ArmorProgression.state(armor);
            float speed = active ? ArmorProgression.netSpeedModifier(profile, state, intact) : 0;
            updateSpeed(player, speed);
            regenRate(player, ArmorProgression.regenPerSecond(profile, state, intact));
            player.getPersistentData().remove(ION_TICKS);
        } else {
            String id = active ? module(armor) : "";
            updateSpeed(player, "lightweight".equals(id) ? SPEED_BONUS : 0);
            regen(player, id);
            ionScrub(player, id);
        }
    }

    /** Mirrors {@link ArmorStats#wornSuitId} so the module is read from the suit it belongs to. */
    private static ItemStack wornArmor(LivingEntity entity) {
        if (entity instanceof Player player) {
            ItemStack detached = ProjectYArmorStorage.loadFor(player).getArmor();
            if (!detached.isEmpty()) {
                return detached;
            }
        }
        return entity.getItemBySlot(EquipmentSlot.CHEST);
    }

    private static void updateSpeed(ServerPlayer player, float bonus) {
        var attribute = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute == null) return;
        var current = attribute.getModifier(SPEED);
        if (current != null && Math.abs(current.getAmount() - bonus) < 1e-6) return;
        attribute.removeModifier(SPEED);
        if (Math.abs(bonus) > 1e-6) attribute.addTransientModifier(new AttributeModifier(SPEED,
                "project_y_armor_mobility", bonus, AttributeModifier.Operation.MULTIPLY_TOTAL));
    }

    private static void regen(ServerPlayer player, String id) {
        regenRate(player, "life_support".equals(id) ? REGEN_PER_SECOND : 0.0F);
    }

    private static void regenRate(ServerPlayer player, float perSecond) {
        CompoundTag state = player.getPersistentData();
        if (perSecond <= 0.0F || player.getHealth() >= player.getMaxHealth()) {
            // No active regeneration or already full: forget the partial HP instead of banking it.
            state.remove(REGEN_ACC);
            return;
        }
        float acc = state.getFloat(REGEN_ACC) + perSecond / 20.0F;
        int whole = (int) acc;
        if (whole > 0) {
            acc -= whole;
            player.heal(whole);
        }
        state.putFloat(REGEN_ACC, acc);
    }

    private static void ionScrub(ServerPlayer player, String id) {
        CompoundTag state = player.getPersistentData();
        if (!"ion".equals(id) || player.isCreative()) {
            // The counter must not keep running while the module is off the suit.
            state.remove(ION_TICKS);
            return;
        }
        int ticks = state.getInt(ION_TICKS) + 1;
        if (ticks >= ION_INTERVAL_TICKS) {
            ticks = 0;
            // One unit per channel every ten ticks: 2 units/s = 0.2% of the 0..1000 scale.
            PlayerInfections.drainAll(player, 1);
        }
        state.putInt(ION_TICKS, ticks);
    }
}
