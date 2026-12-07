package com.example.examplemod.inventory;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.artefact.ArtefactContainerItem;
import com.example.examplemod.content.artefact.ArtefactProperties;
import com.example.examplemod.content.artefact.ArtefactProperties.Stat;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/** Player-owned equipment, retained independently of the ordinary inventory on respawn. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ArtefactEquipment extends SimpleContainer {
    private static final String DATA_KEY = "project_y_artefact_equipment";
    private static final String REGEN_REMAINDER_KEY = "project_y_artefact_regen_remainder";
    private static final UUID SPRINT_MODIFIER = UUID.fromString("fbd19d6b-0128-43b6-9aa4-a64a638ff339");
    private static final UUID MAX_HEALTH_MODIFIER = UUID.fromString("3f0f9c1c-7a1e-4a5d-9c0e-2b1c8d7e6f21");
    private static final WeakIdentityCache<Player, ArtefactEquipment> CACHE = new WeakIdentityCache<>();
    private final CompoundTag playerData;
    private ArtefactProperties.Effects effects = ArtefactProperties.Effects.NONE;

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

    /** Called only by vanilla travel and jump exhaustion. */
    public static void addMovementExhaustion(Player player, float amount) {
        if (player instanceof ServerPlayer) amount = scale(player, Stat.MOVEMENT_HUNGER, amount);
        player.causeFoodExhaustion(amount);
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
        of(player).setItem(0, carried.copy());
        CACHE.remove(event.getOriginal());
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        ArtefactProperties.Effects effects = effects(player);
        applySprint(player, effects);
        applyMaxHealth(player, effects);
        applyRegen(player, effects);
    }

    private static void applySprint(Player player, ArtefactProperties.Effects effects) {
        var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        int quarters = player.isSprinting() ? effects.quarters(Stat.SPRINT) : 0;
        double amount = quarters / 400.0D;
        var existing = speed.getModifier(SPRINT_MODIFIER);
        if (existing != null && existing.getAmount() != amount) speed.removeModifier(SPRINT_MODIFIER);
        if (amount != 0 && (existing == null || existing.getAmount() != amount)) {
            speed.addTransientModifier(new AttributeModifier(SPRINT_MODIFIER, "Project Y artefact sprint",
                    amount, AttributeModifier.Operation.MULTIPLY_TOTAL));
        }
    }

    /** Quarter-percent values become flat hearts: 400 quarters is the 20 HP baseline. */
    private static void applyMaxHealth(Player player, ArtefactProperties.Effects effects) {
        var health = player.getAttribute(Attributes.MAX_HEALTH);
        if (health == null) return;
        double amount = effects.quarters(Stat.MAX_HEALTH) * 0.05D;
        var existing = health.getModifier(MAX_HEALTH_MODIFIER);
        if (existing != null && existing.getAmount() != amount) health.removeModifier(MAX_HEALTH_MODIFIER);
        if (amount != 0 && (existing == null || existing.getAmount() != amount)) {
            health.addTransientModifier(new AttributeModifier(MAX_HEALTH_MODIFIER, "Project Y artefact vitality",
                    amount, AttributeModifier.Operation.ADDITION));
        }
    }

    /**
     * One second of passive regeneration is quarter-percent HP. Fractions are
     * carried in player data so weak artefacts still heal over several seconds
     * without a vanilla hit every tick.
     */
    private static void applyRegen(ServerPlayer player, ArtefactProperties.Effects effects) {
        if (!player.isAlive() || player.isCreative() || player.isSpectator()) return;
        int quarters = effects.quarters(Stat.REGEN);
        if (quarters <= 0 || player.tickCount % 20 != 0) return;
        CompoundTag data = player.getPersistentData();
        if (player.getHealth() >= player.getMaxHealth()) {
            data.putFloat(REGEN_REMAINDER_KEY, 0.0F);
            return;
        }
        float pending = data.getFloat(REGEN_REMAINDER_KEY) + quarters / 400.0F;
        float whole = (float) Math.floor(pending);
        data.putFloat(REGEN_REMAINDER_KEY, pending - whole);
        if (whole > 0.0F) player.heal(whole);
    }
}
