package com.raidpack.inventory;

import com.raidpack.ExampleMod;
import com.raidpack.content.artefact.ArtefactContainerItem;
import com.raidpack.content.artefact.ArtefactProperties;
import com.raidpack.content.artefact.ArtefactProperties.Stat;
import com.raidpack.content.artefact.ArtefactProperties.UniqueEffect;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Player-owned equipment, retained independently of the ordinary inventory on respawn. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ArtefactEquipment extends SimpleContainer {
    private static final String DATA_KEY = "project_y_artefact_equipment";
    private static final UUID SPRINT_MODIFIER = UUID.fromString("fbd19d6b-0128-43b6-9aa4-a64a638ff339");
    private static final UUID MOVE_SPEED_MODIFIER = UUID.fromString("6a43c92e-2e57-4c31-91f2-1c98d4b27e11");
    private static final UUID MAX_HEALTH_MODIFIER = UUID.fromString("3b29f1a4-7b8e-4821-8c34-9d7c51a0f642");
    private static final UUID KNOCKBACK_MODIFIER = UUID.fromString("8f1c4b72-9d0a-4a53-b68e-2a4e73c18f90");

    private static final int SOLNCE_SURGE_TICKS = 6 * 20;
    private static final int SOLNCE_COOLDOWN_TICKS = 60 * 20;
    private static final float SOLNCE_HEAL_FRACTION = 0.25F;
    private static final int KRISTAL_COOLDOWN_TICKS = 15 * 20;
    private static final int ZERKALO_COOLDOWN_TICKS = 8 * 20;
    private static final int OSKOLOK_DURATION_TICKS = 4 * 20;
    private static final int OSKOLOK_COOLDOWN_TICKS = 15 * 20;
    private static final double OSKOLOK_SPEED_BONUS = 0.15D;

    private static final WeakIdentityCache<Player, ArtefactEquipment> CACHE = new WeakIdentityCache<>();
    private static final Map<Player, EpicRuntime> EPIC_STATE = new WeakHashMap<>();
    private final CompoundTag playerData;
    private ArtefactProperties.Effects effects = ArtefactProperties.Effects.NONE;

    private static final class EpicRuntime {
        int solnceSurgeRemaining;
        long solnceCooldownUntil;
        long kristalCooldownUntil;
        long zerkaloCooldownUntil;
        long oskolokActiveUntil;
        long oskolokCooldownUntil;
    }

    private ArtefactEquipment(Player player) {
        super(1);
        playerData = player.level().isClientSide ? null : player.getPersistentData();
        if (playerData != null && playerData.contains(DATA_KEY)) {
            setItem(0, ItemStack.of(playerData.getCompound(DATA_KEY)));
        }
    }

    public static ArtefactEquipment of(Player player) {
        return CACHE.getOrCreate(player, ArtefactEquipment::new);
    }

    public static ArtefactProperties.Effects effects(Player player) {
        return player.isAlive() && !player.isSpectator() ? of(player).effects : ArtefactProperties.Effects.NONE;
    }

    public static float scale(Player player, Stat stat, float amount) {
        return (float) (amount * effects(player).multiplier(stat));
    }

    /** Metabolism drain multiplier: positive saves hunger (down to 0.40x), negative burns faster (up to 1.60x). */
    public static double hungerDrainMultiplier(Player player) {
        int quarters = effects(player).quarters(Stat.METABOLISM);
        return Math.max(0.40D, Math.min(1.60D, 1.0D - quarters / 400.0D));
    }

    public static boolean tryConsumeKristalShell(ServerPlayer player) {
        long now = player.level().getGameTime();
        EpicRuntime state = epicState(player);
        if (now < state.kristalCooldownUntil) {
            return false;
        }
        state.kristalCooldownUntil = now + KRISTAL_COOLDOWN_TICKS;
        return true;
    }

    public static boolean tryConsumeZerkaloDischarge(ServerPlayer player) {
        long now = player.level().getGameTime();
        EpicRuntime state = epicState(player);
        if (now < state.zerkaloCooldownUntil) {
            return false;
        }
        state.zerkaloCooldownUntil = now + ZERKALO_COOLDOWN_TICKS;
        return true;
    }

    public static void triggerOskolokAdrenaline(ServerPlayer player) {
        long now = player.level().getGameTime();
        EpicRuntime state = epicState(player);
        if (now < state.oskolokCooldownUntil) {
            return;
        }
        state.oskolokActiveUntil = now + OSKOLOK_DURATION_TICKS;
        state.oskolokCooldownUntil = now + OSKOLOK_COOLDOWN_TICKS;
    }

    public static boolean isOskolokAdrenalineActive(ServerPlayer player) {
        EpicRuntime state = EPIC_STATE.get(player);
        return state != null && player.level().getGameTime() < state.oskolokActiveUntil;
    }

    private static EpicRuntime epicState(Player player) {
        return EPIC_STATE.computeIfAbsent(player, ignored -> new EpicRuntime());
    }

    @Override public int getMaxStackSize() { return 1; }

    @Override public void setItem(int slot, ItemStack stack) {
        super.setItem(slot, stack.getItem() instanceof ArtefactContainerItem ? stack : ItemStack.EMPTY);
    }

    @Override public void setChanged() {
        ItemStack stack = getItem(0);
        effects = ArtefactContainerItem.effects(stack);
        if (playerData != null) {
            if (stack.isEmpty()) playerData.remove(DATA_KEY);
            else playerData.put(DATA_KEY, stack.save(new CompoundTag()));
        }
        super.setChanged();
    }

    @SubscribeEvent
    public static void clonePlayer(PlayerEvent.Clone event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack carried = of(event.getOriginal()).getItem(0);
        ItemStack next = event.isWasDeath()
                ? ArtefactContainerItem.degradeBrightnessOnDeath(carried)
                : carried.copy();
        of(player).setItem(0, next);
        CACHE.remove(event.getOriginal());
        EPIC_STATE.remove(event.getOriginal());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        EPIC_STATE.remove(event.getEntity());
    }

    @SubscribeEvent
    public static void onFall(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide
                || player.isCreative() || player.isSpectator()) {
            return;
        }
        if (effects(player).has(UniqueEffect.GELIY_LIGHTNESS)) {
            event.setDamageMultiplier(event.getDamageMultiplier() * 0.50F);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        ArtefactProperties.Effects effects = effects(player);
        applyMoveSpeed(player, effects);
        applySprint(player, effects);
        applyMaxHealth(player, effects);
        applyKnockbackResistance(player, effects);
        applyRegen(player, effects);
        applySolnceSurge(player, effects);
        if (effects.has(UniqueEffect.KRIOGEN_THERMOSTASIS) && player.isOnFire()) {
            player.clearFire();
        }
    }

    private static void applyMoveSpeed(ServerPlayer player, ArtefactProperties.Effects effects) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        double amount = effects.quarters(Stat.MOVE_SPEED) / 400.0D;
        if (isOskolokAdrenalineActive(player)) {
            amount += OSKOLOK_SPEED_BONUS;
        }
        syncModifier(speed, MOVE_SPEED_MODIFIER, "Project Y artefact move speed",
                amount, AttributeModifier.Operation.MULTIPLY_TOTAL);
    }

    private static void applySprint(Player player, ArtefactProperties.Effects effects) {
        AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        int quarters = player.isSprinting() ? effects.quarters(Stat.SPRINT) : 0;
        double amount = quarters / 400.0D;
        syncModifier(speed, SPRINT_MODIFIER, "Project Y artefact sprint",
                amount, AttributeModifier.Operation.MULTIPLY_TOTAL);
    }

    private static void applyMaxHealth(ServerPlayer player, ArtefactProperties.Effects effects) {
        AttributeInstance maxHealth = player.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth == null) return;
        double amount = effects.quarters(Stat.MAX_HEALTH) / 400.0D;
        syncModifier(maxHealth, MAX_HEALTH_MODIFIER, "Project Y artefact max health",
                amount, AttributeModifier.Operation.MULTIPLY_TOTAL);
        if (player.isAlive() && player.getHealth() > player.getMaxHealth()) {
            player.setHealth(player.getMaxHealth());
        }
    }

    private static void applyKnockbackResistance(ServerPlayer player, ArtefactProperties.Effects effects) {
        AttributeInstance kb = player.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        if (kb == null) return;
        double amount = Math.max(0.0D, Math.min(0.80D, effects.quarters(Stat.COMBAT_STABILITY) / 400.0D));
        syncModifier(kb, KNOCKBACK_MODIFIER, "Project Y artefact stability",
                amount, AttributeModifier.Operation.ADDITION);
    }

    private static void syncModifier(AttributeInstance attribute, UUID id, String name,
                                     double amount, AttributeModifier.Operation op) {
        var existing = attribute.getModifier(id);
        if (existing != null && Double.compare(existing.getAmount(), amount) != 0) {
            attribute.removeModifier(id);
            existing = null;
        }
        if (amount != 0.0D && existing == null) {
            attribute.addTransientModifier(new AttributeModifier(id, name, amount, op));
        }
    }

    /** Quarter-percent HP per second, applied fractionally every tick. */
    private static void applyRegen(ServerPlayer player, ArtefactProperties.Effects effects) {
        if (!player.isAlive() || player.isCreative() || player.isSpectator()) return;
        int quarters = effects.quarters(Stat.REGEN);
        if (quarters <= 0 || player.getHealth() >= player.getMaxHealth()) return;
        player.heal(quarters / 8000.0F);
    }

    /** Солнце: emergency 6-second surge healing +25% max HP when health falls below 30% (60s CD). */
    private static void applySolnceSurge(ServerPlayer player, ArtefactProperties.Effects effects) {
        if (!player.isAlive() || player.isCreative() || player.isSpectator()) return;
        EpicRuntime state = EPIC_STATE.get(player);
        if (effects.has(UniqueEffect.SOLNCE_SURGE) && player.getHealth() < player.getMaxHealth() * 0.30F) {
            long now = player.level().getGameTime();
            EpicRuntime active = state != null ? state : epicState(player);
            if (active.solnceSurgeRemaining <= 0 && now >= active.solnceCooldownUntil) {
                active.solnceSurgeRemaining = SOLNCE_SURGE_TICKS;
                active.solnceCooldownUntil = now + SOLNCE_COOLDOWN_TICKS;
            }
            state = active;
        }
        if (state != null && state.solnceSurgeRemaining > 0) {
            state.solnceSurgeRemaining--;
            if (player.getHealth() < player.getMaxHealth()) {
                player.heal(player.getMaxHealth() * SOLNCE_HEAL_FRACTION / SOLNCE_SURGE_TICKS);
            }
        }
    }
}
