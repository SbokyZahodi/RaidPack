package com.example.examplemod.ai.corpse;

import com.example.examplemod.ai.RaidSquadDirector;
import com.example.examplemod.ai.NpcSupplies;
import com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.example.examplemod.ai.mutant.MutantContent;
import com.example.examplemod.ai.mutant.MutantEntity;
import com.example.examplemod.simulation.api.Faction;
import com.example.examplemod.simulation.api.FactionMembership;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Project Y's custom physical corpse path for mutants and raid NPCs.
 *
 * <p>Runs at LOWEST priority so quest/awareness handlers read the victim
 * first; afterwards the victim is discarded to skip the 20-tick vanilla fall.
 * All vanilla drops are suppressed (loot already lives inside the corpse), so
 * no loose items or separate backpacks scatter around the body.</p>
 */
@Mod.EventBusSubscriber(modid = com.example.examplemod.ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CorpseSpawnEvents {
    /** Victims already replaced by a corpse; their drops must be suppressed. */
    private static final Set<UUID> REPLACED = new HashSet<>();

    private CorpseSpawnEvents() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (event.isCanceled() || victim.level().isClientSide()
                || !(victim.level() instanceof ServerLevel level)) {
            return;
        }
        if (victim instanceof MutantEntity mutant) {
            if (spawnMutantCorpse(mutant, level, event.getSource())) {
                replaceVictim(victim);
            }
            return;
        }
        if (victim instanceof AutoGunOperator operator && isProjectYNpc(operator)) {
            if (spawnNpcCorpse(operator, level, event.getSource())) {
                replaceVictim(victim);
            }
        }
    }

    /** Suppresses every vanilla/XP-adjacent drop of a replaced victim: loot is inside the corpse. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDrops(LivingDropsEvent event) {
        if (REPLACED.remove(event.getEntity().getUUID())) {
            event.getDrops().clear();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onCorpseInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND
                || event.getLevel().isClientSide
                || !(event.getEntity() instanceof ServerPlayer player)
                || !(event.getTarget() instanceof CorpseEntity corpse)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.CONSUME);
        corpse.interact(player);
    }

    private static void replaceVictim(LivingEntity victim) {
        REPLACED.add(victim.getUUID());
        // Instant swap: no vanilla 20-tick fall, the corpse owns the frame immediately.
        victim.discard();
        if (REPLACED.size() > 256) {
            REPLACED.clear();
        }
    }

    private static boolean isProjectYNpc(AutoGunOperator operator) {
        return operator.getTags().contains(TaczSimulationAdapter.TAG)
                || RaidSquadDirector.usesCorpseLoot(operator);
    }

    private static boolean spawnMutantCorpse(MutantEntity mutant, ServerLevel level, DamageSource source) {
        MutantCorpseEntity corpse = CorpseContent.MUTANT_CORPSE.get().create(level);
        if (corpse == null) {
            return false;
        }
        Vec3 impulse = killImpulse(mutant, source, level);
        corpse.moveTo(mutant.getX(), mutant.getY(), mutant.getZ(), mutant.yBodyRot, 0.0F);
        corpse.setup(MutantContent.kind(mutant.getType()).id(), mutant.yBodyRot, impulse,
                level.random.nextInt());
        corpse.launch(impulse);
        // Russian kind name ("Кабан") instead of the internal id ("boar").
        corpse.setCustomName(Component.translatable(mutant.getType().getDescriptionId()));
        ItemStack part = new ItemStack(MutantContent.part(mutant.getType()));
        boolean insideSvalka = com.example.examplemod.pda.ContractLoot.insideSvalka(level, mutant.blockPosition());
        if (insideSvalka) {
            com.example.examplemod.pda.ContractLoot.markFound(part);
        }
        corpse.addLoot(part);
        double bonusPartChance = com.example.examplemod.world.ActiveRaidState.current().extraMutantPartChance();
        if (bonusPartChance > 0.0D && level.random.nextDouble() < bonusPartChance) {
            ItemStack bonusPart = new ItemStack(MutantContent.part(mutant.getType()));
            if (insideSvalka) {
                com.example.examplemod.pda.ContractLoot.markFound(bonusPart);
            }
            corpse.addLoot(bonusPart);
        }
        if (level.addFreshEntity(corpse)) {
            mutant.markCorpseSpawned();
            enforceCap(level);
            return true;
        }
        corpse.discard();
        return false;
    }

    private static boolean spawnNpcCorpse(AutoGunOperator operator, ServerLevel level, DamageSource source) {
        // The hit steers loss of balance, not translation. The NPC rig limits
        // inherited movement separately and never adds an upward death fling.
        NpcCorpseEntity corpse = createNpcCorpse(operator, level, operator.getDeltaMovement(),
                npcDeathKind(operator, source), npcHitDirection(operator, source));
        if (corpse == null) return false;
        if (level.addFreshEntity(corpse)) {
            enforceCap(level);
            return true;
        }
        corpse.discard();
        return false;
    }

    /** Builds the same lootable body for a death that happened before the encounter. */
    public static NpcCorpseEntity createNpcCorpse(AutoGunOperator operator, ServerLevel level) {
        return createNpcCorpse(operator, level, Vec3.ZERO, NpcDeathKind.TORSO, Vec3.ZERO);
    }

    private static NpcCorpseEntity createNpcCorpse(AutoGunOperator operator, ServerLevel level,
                                                  Vec3 movement, NpcDeathKind kind, Vec3 direction) {
        NpcCorpseEntity corpse = CorpseContent.NPC_CORPSE.get().create(level);
        if (corpse == null) return null;
        corpse.moveTo(operator.getX(), operator.getY(), operator.getZ(), operator.yBodyRot, 0.0F);
        corpse.setup(operator, movement, level.random.nextInt(), kind);
        corpse.setDeathDirection(direction);
        corpse.launch(movement);
        // The body is labelled by its faction only; personal nicknames were
        // removed, so the loot header carries just faction and rank.
        corpse.setCustomName(Component.literal(factionTitle(operator)));
        NpcSupplies.dropInto(operator, corpse, level);
        if (com.example.examplemod.pda.ContractLoot.insideSvalka(level, operator.blockPosition())) {
            for (int slot = 0; slot < corpse.getContainerSize(); slot++) {
                ItemStack stack = corpse.getItem(slot);
                if (stack.getItem() instanceof com.example.examplemod.content.TradeLootContent.LootItem) {
                    com.example.examplemod.pda.ContractLoot.markFound(stack);
                }
            }
        }
        return corpse;
    }

    /** Corpse label for a dead operator: the boss name or the faction member name. */
    private static String factionTitle(AutoGunOperator operator) {
        if (operator.getPersistentData().getBoolean(com.example.examplemod.ai.boss.BossDirector.LEADER_KEY)
                && operator.getCustomName() != null) {
            return operator.getCustomName().getString();
        }
        Faction faction = FactionMembership.of(operator);
        return faction == Faction.NONE ? "Неизвестный" : faction.memberTitle();
    }

    private static Vec3 npcHitDirection(LivingEntity victim, DamageSource source) {
        Entity direct = source.getDirectEntity();
        if (direct != null && direct != source.getEntity()
                && direct.getDeltaMovement().horizontalDistanceSqr() > 1e-6D) {
            return direct.getDeltaMovement();
        }
        Vec3 origin = source.getSourcePosition();
        if (origin != null) {
            Vec3 direction = victim.position().subtract(origin);
            if (direction.horizontalDistanceSqr() > 1e-6D) return direction;
        }
        Entity attacker = source.getEntity();
        return attacker == null ? Vec3.ZERO : victim.position().subtract(attacker.position());
    }

    /**
     * How this body collapses, inferred from the damage that killed it.
     *
     * <p>TaCZ gunfire arrives as a plain entity damage source with no hit-part
     * data, so a bullet wound is treated as a torso hit and gets the full
     * stagger. A physical projectile is its own entity and carries the impact
     * position: one that struck above the shoulders reads as a headshot, one at
     * leg height as a hit that takes the support away.</p>
     */
    private static NpcDeathKind npcDeathKind(LivingEntity victim, DamageSource source) {
        if (source.is(DamageTypeTags.IS_EXPLOSION)) return NpcDeathKind.BLAST;
        if (source.is(DamageTypeTags.IS_FALL)) return NpcDeathKind.FALL;
        Entity direct = source.getDirectEntity();
        if (direct != null && direct != source.getEntity()) {
            float height = (float) (direct.getY() - victim.getY());
            float tall = victim.getBbHeight();
            if (height > tall * .78F) return NpcDeathKind.HEADSHOT;
            if (height < tall * .40F) return NpcDeathKind.LIMB;
        }
        return source.getEntity() != null ? NpcDeathKind.TORSO : NpcDeathKind.GENERIC;
    }

    /** Death fling: inherited knockback when present, otherwise a push from the attack direction. */
    private static Vec3 killImpulse(LivingEntity victim, DamageSource source, ServerLevel level) {
        Vec3 knock = victim.getDeltaMovement();
        Vec3 direction;
        if (knock.horizontalDistanceSqr() > 0.01D) {
            direction = knock;
        } else {
            Entity attacker = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
            if (attacker != null) {
                direction = victim.position().subtract(attacker.position());
            } else if (source.getSourcePosition() != null) {
                direction = victim.position().subtract(source.getSourcePosition());
            } else {
                direction = new Vec3(level.random.nextGaussian(), 0.0D, level.random.nextGaussian());
            }
        }
        Vec3 horizontal = new Vec3(direction.x, 0.0D, direction.z);
        if (horizontal.lengthSqr() < 1.0E-4D) {
            horizontal = new Vec3(0.0D, 0.0D, 1.0D);
        }
        double strength = Math.min(horizontal.length(),
                CorpseBalance.IMPULSE_BASE + level.random.nextDouble() * 0.02D);
        strength = Math.min(strength, CorpseBalance.IMPULSE_MAX);
        return horizontal.normalize().scale(strength)
                .add(0.0D, CorpseBalance.IMPULSE_UP, 0.0D);
    }

    /** Keeps the corpse population bounded; the oldest bodies give way first. */
    public static void enforceCap(ServerLevel level) {
        List<CorpseEntity> corpses = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof CorpseEntity corpse && corpse.isAlive()) {
                corpses.add(corpse);
            }
        }
        if (corpses.size() <= CorpseBalance.MAX_CORPSES) {
            return;
        }
        corpses.sort(Comparator.comparing(CorpseEntity::hasReservedLoot).reversed()
                .thenComparingInt(corpse -> corpse.tickCount));
        for (int i = CorpseBalance.MAX_CORPSES; i < corpses.size(); i++) {
            corpses.get(i).discard();
        }
    }

    /** Discards every corpse in every loaded level; called when a raid ends. */
    public static void cleanupCorpses(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            List<CorpseEntity> corpses = new ArrayList<>();
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof CorpseEntity corpse) {
                    corpses.add(corpse);
                }
            }
            for (CorpseEntity corpse : corpses) {
                corpse.discard();
            }
        }
    }
}
