package com.raidpack.ai.awareness;

import com.raidpack.ai.compat.tacznpcs.NpcFactions;
import com.raidpack.ai.mutant.BloodsuckerRules;
import com.raidpack.ai.mutant.MutantEntity;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.BiPredicate;

/** Multiple real sight lines, lighting/weather sensing, suppression lanes and friendly-fire checks. */
public final class CombatPerception {
    public record Visibility(boolean eyes, boolean chest) {
        public static final Visibility NONE = new Visibility(false, false);
        public boolean any() { return eyes || chest; }
        public boolean full() { return eyes && chest; }
    }

    private CombatPerception() {}

    public static Visibility visibilityParts(Mob observer, LivingEntity target) {
        if (target == null || target.level() != observer.level() || observer.distanceToSqr(target) > 128 * 128)
            return Visibility.NONE;
        Vec3 source = observer.getEyePosition();
        Vec3 eyes = target.getEyePosition();
        Vec3 chest = target.position().add(0, target.getBbHeight() * .55, 0);
        boolean seeEyes = clearRay(observer, source, eyes);
        boolean seeChest = clearRay(observer, source, chest);
        return new Visibility(seeEyes, seeChest);
    }

    public static boolean visible(Mob observer, LivingEntity target) {
        if (target == null || target.level() != observer.level() || observer.distanceToSqr(target) > 128 * 128)
            return false;
        if (!(observer instanceof MutantEntity) && target instanceof MutantEntity mutant && mutant.isBloodsucker()
                && !BloodsuckerRules.npcCanTrackVisually(mutant.serverCloakStrength())) {
            return false;
        }
        Vec3 chest = target.position().add(0, target.getBbHeight() * .55, 0);
        return visible(observer.getEyePosition(), target.getEyePosition(), chest,
                (from, to) -> clearRay(observer, from, to));
    }

    /** Visual detection multiplier [0..1] for optically camouflaged bloodsuckers. */
    public static double cloakVisibilityScale(LivingEntity target, double distance) {
        if (target instanceof MutantEntity mutant && mutant.isBloodsucker()) {
            float cloak = mutant.serverCloakStrength();
            if (cloak > 0.15F) {
                Vec3 vel = mutant.getDeltaMovement();
                boolean fastMoving = mutant.isRunning() || vel.x * vel.x + vel.z * vel.z > 0.025D;
                return BloodsuckerRules.npcVisibilityScale(cloak, distance, fastMoving);
            }
        }
        return 1.0D;
    }

    private static boolean clearRay(Mob observer, Vec3 from, Vec3 to) {
        return observer.level().clip(new ClipContext(from, to,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, observer)).getType() == HitResult.Type.MISS;
    }

    static boolean visible(Vec3 source, Vec3 eyes, Vec3 chest, BiPredicate<Vec3, Vec3> clear) {
        return clear.test(source, eyes) || clear.test(source, chest);
    }

    public static DetectionRules.Environment environmentAt(ServerLevel level, LivingEntity target) {
        BlockPos pos = BlockPos.containing(target.getX(), target.getY() + 0.5, target.getZ());
        int blockLight = level.getBrightness(LightLayer.BLOCK, pos);
        double daylight = Math.max(0.0, Math.min(1.0, (11.0 - level.getSkyDarken()) / 11.0));
        // Inside an unlit building/cave at noon, sky light at the target is low.
        double skyExposure = level.getBrightness(LightLayer.SKY, pos) / 15.0;
        double effectiveDaylight = daylight * (0.25 + 0.75 * skyExposure);
        return new DetectionRules.Environment(effectiveDaylight, blockLight, level.isRaining(), level.isThundering());
    }

    public static DetectionRules.Posture postureOf(LivingEntity target) {
        if (target.getBbHeight() < 1.1F) return DetectionRules.Posture.PRONE;
        if (target.isCrouching()) return DetectionRules.Posture.CROUCHING;
        return DetectionRules.Posture.STANDING;
    }

    /** True if an allied operator stands directly along the line of fire from shooter to aimPoint. */
    public static boolean hasFriendlyOnLine(Mob shooter, Vec3 aimPoint) {
        Vec3 start = shooter.getEyePosition();
        Vec3 delta = aimPoint.subtract(start);
        double lenSqr = delta.lengthSqr();
        if (lenSqr < 1.0) return false;
        AABB box = new AABB(start, aimPoint).inflate(1.2);
        List<AutoGunOperator> allies = shooter.level().getEntitiesOfClass(AutoGunOperator.class, box,
                other -> other != shooter && other.isAlive() && !NpcFactions.attacks(shooter, other));
        for (AutoGunOperator ally : allies) {
            Vec3 center = ally.position().add(0, ally.getBbHeight() * 0.55, 0);
            double t = center.subtract(start).dot(delta) / lenSqr;
            if (t <= 0.04 || t >= 0.96) continue;
            Vec3 closest = start.add(delta.scale(t));
            if (closest.distanceToSqr(center) <= 0.95 * 0.95) return true;
        }
        return false;
    }

    /**
     * Picks a safe aiming point for suppressive fire near the enemy's last known cover:
     * prefers a clear line or cover edge near the enemy and refuses to fire into a wall
     * right in front of the shooter's own muzzle.
     */
    public static Vec3 findSuppressionPoint(Mob shooter, ThreatPosition.Point known) {
        if (known == null) return null;
        Vec3 start = shooter.getEyePosition();
        Vec3 base = new Vec3(known.x(), known.y() + 1.35, known.z());
        double dist = start.distanceTo(base);
        if (dist < 3.0 || dist > 90.0) return null;
        Vec3 toTarget = base.subtract(start).normalize();
        Vec3 right = new Vec3(-toTarget.z, 0, toTarget.x);
        double rightLen = right.length();
        right = rightLen > 1.0e-4 ? right.scale(1.0 / rightLen) : new Vec3(1, 0, 0);

        Vec3[] candidates = {
                base,
                base.add(0, 0.65, 0),
                base.add(0, 1.25, 0),
                base.add(right.scale(1.2)),
                base.add(right.scale(-1.2)),
                base.add(right.scale(1.8)),
                base.add(right.scale(-1.8)),
                base.add(right.scale(1.2)).add(0, 0.65, 0),
                base.add(right.scale(-1.2)).add(0, 0.65, 0)
        };
        Vec3 fallbackCoverHit = null;
        for (Vec3 candidate : candidates) {
            HitResult hit = shooter.level().clip(new ClipContext(start, candidate,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shooter));
            if (hit.getType() == HitResult.Type.MISS) {
                return candidate;
            }
            double hitDistFromShooter = hit.getLocation().distanceTo(start);
            // Allow shooting into the enemy's cover wall/crest, never into a wall right in front of the shooter.
            if (fallbackCoverHit == null && hitDistFromShooter >= Math.max(4.0, dist * 0.50)) {
                fallbackCoverHit = candidate;
            }
        }
        return fallbackCoverHit;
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
