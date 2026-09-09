package com.example.examplemod.ai.corpse;

import com.example.examplemod.ai.corpse.compat.TaczCorpseAdapter;
import com.example.examplemod.ai.mutant.MutantContent;
import com.example.examplemod.ai.mutant.MutantEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.ArrayList;
import java.util.List;

/**
 * Spawns a ragdoll corpse for every mutant and raid-operator death.
 *
 * <p>Runs at LOWEST priority so gameplay death handlers (quest progress,
 * awareness, loot) finish first; a canceled death never spawns a corpse.
 * The corpse replaces the body presentation only: mutant parts and NPC loot
 * backpacks keep spawning through their own handlers.</p>
 */
@Mod.EventBusSubscriber(modid = com.example.examplemod.ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CorpseSpawnEvents {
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
            spawnMutantCorpse(mutant, level, event.getSource());
        } else {
            TaczCorpseAdapter.capture(victim).ifPresent(
                    capture -> spawnNpcCorpse(victim, capture, level, event.getSource()));
        }
    }

    private static void spawnMutantCorpse(MutantEntity mutant, ServerLevel level, DamageSource source) {
        MutantCorpseEntity corpse = CorpseContent.MUTANT_CORPSE.get().create(level);
        if (corpse == null) {
            return;
        }
        corpse.moveTo(mutant.getX(), mutant.getY(), mutant.getZ(), mutant.yBodyRot, 0.0F);
        corpse.setup(MutantContent.kind(mutant.getType()).id(), mutant.yBodyRot,
                killImpulse(mutant, source, level), level.random.nextInt());
        if (level.addFreshEntity(corpse)) {
            mutant.markCorpseSpawned();
            enforceCap(level);
        }
    }

    private static void spawnNpcCorpse(LivingEntity victim, TaczCorpseAdapter.Capture capture,
                                       ServerLevel level, DamageSource source) {
        NpcCorpseEntity corpse = CorpseContent.NPC_CORPSE.get().create(level);
        if (corpse == null) {
            return;
        }
        corpse.moveTo(victim.getX(), victim.getY(), victim.getZ(), victim.yBodyRot, 0.0F);
        corpse.setup(capture.skin(), capture.slim(), level.random.nextInt(),
                capture.parentId(), killImpulse(victim, source, level));
        for (int slot = 0; slot < NpcCorpseEntity.SLOTS.length; slot++) {
            corpse.setItemSlot(NpcCorpseEntity.SLOTS[slot], capture.equipment()[slot]);
        }
        if (level.addFreshEntity(corpse)) {
            enforceCap(level);
        }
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
                CorpseBalance.IMPULSE_BASE + level.random.nextDouble() * 0.1D);
        strength = Math.min(strength, CorpseBalance.IMPULSE_MAX);
        return horizontal.normalize().scale(strength)
                .add(0.0D, CorpseBalance.IMPULSE_UP, 0.0D);
    }

    /** Keeps the corpse population bounded; the oldest bodies give way first. */
    private static void enforceCap(ServerLevel level) {
        List<CorpseEntity> corpses = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof CorpseEntity corpse && corpse.isAlive()) {
                corpses.add(corpse);
            }
        }
        if (corpses.size() <= CorpseBalance.MAX_CORPSES) {
            return;
        }
        corpses.sort((a, b) -> Integer.compare(b.tickCount, a.tickCount));
        for (int i = CorpseBalance.MAX_CORPSES; i < corpses.size(); i++) {
            corpses.get(i).discard();
        }
    }
}
