package com.example.examplemod.ai.awareness;

import com.example.examplemod.ai.mutant.MutantEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.Comparator;
import java.util.function.Predicate;
import java.util.function.BiPredicate;

/** Multiple real sight lines, without detecting enemies through solid cover. */
public final class CombatPerception {
    private CombatPerception() {}

    public static boolean visible(Mob observer, LivingEntity target) {
        if (target == null || target.level() != observer.level() || observer.distanceToSqr(target) > 128 * 128)
            return false;
        Vec3 chest = target.position().add(0, target.getBbHeight() * .55, 0);
        return visible(observer.getEyePosition(), target.getEyePosition(), chest,
                (from, to) -> clear(observer, from, to));
    }

    /** The fire goal aims at the eyes: an exposed torso must not authorize a hidden aim point. */
    public static boolean canFire(Mob observer, LivingEntity target) {
        return target != null && target.level() == observer.level()
                && observer.distanceToSqr(target) <= 128 * 128
                && clear(observer, observer.getEyePosition(), target.getEyePosition());
    }

    private static boolean clear(Mob observer, Vec3 from, Vec3 to) {
        return observer.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, observer)).getType() == HitResult.Type.MISS
                // Mutants retain their existing perception; grass concealment is for armed NPCs.
                && (observer instanceof MutantEntity || VegetationSight.clear(observer.level(), from, to));
    }

    static boolean visible(Vec3 source, Vec3 eyes, Vec3 chest, BiPredicate<Vec3, Vec3> clear) {
        return clear.test(source, eyes) || clear.test(source, chest);
    }

    public static ThreatSelectionRules.Contact contact(Mob observer, LivingEntity target, boolean valid) {
        return !valid ? ThreatSelectionRules.Contact.NONE : new ThreatSelectionRules.Contact(true,
                visible(observer, target), !(target instanceof MutantEntity mutant)
                        || !(observer instanceof MutantEntity) || mutant.getTarget() == observer,
                observer.distanceToSqr(target));
    }

    public static LivingEntity nearby(Mob observer, double range, Predicate<LivingEntity> valid) {
        return observer.level().getEntitiesOfClass(LivingEntity.class, observer.getBoundingBox().inflate(range, 16, range),
                other -> observer.distanceToSqr(other) <= range * range && valid.test(other) && visible(observer, other))
                .stream().min(Comparator.<LivingEntity>comparingInt(other ->
                        observer instanceof MutantEntity && !(other instanceof MutantEntity)
                                && observer.distanceToSqr(other) <= 64 ? 0 : 1)
                        .thenComparingDouble(observer::distanceToSqr)).orElse(null);
    }
}
