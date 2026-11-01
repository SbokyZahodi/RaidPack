package com.example.examplemod.compat.tacz;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.combat.PlayerHitZone;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.util.HitboxHelper;
import com.tacz.guns.util.TacHitResult;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

/** Exact TaCZ contact captured before Pre; shared by both AP damage parts, scoped to bullet/victim/tick. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class TaczPlayerHitZones {
    private static final String KEY = "project_y_player_hit";
    private TaczPlayerHitZones() {}

    /** Called at the entry of TaCZ onHitEntity by the narrowly scoped coremod. */
    public static void capture(Entity bullet, EntityHitResult hit) {
        bullet.getPersistentData().remove(KEY);
        if (!(hit.getEntity() instanceof ServerPlayer player)) return;
        AABB box = HitboxHelper.getFixedBoundingBox(player, bullet instanceof net.minecraft.world.entity.projectile.Projectile p
                ? p.getOwner() : null);
        Vec3 point = hit.getLocation();
        double yaw = Math.toRadians(player.yBodyRot);
        double lateral = ((point.x - (box.minX + box.maxX) * 0.5) * Math.cos(yaw)
                + (point.z - (box.minZ + box.maxZ) * 0.5) * Math.sin(yaw)) / player.getBbWidth();
        boolean upright = player.getPose() == Pose.STANDING || player.getPose() == Pose.CROUCHING;
        PlayerHitZone zone = PlayerHitZone.classify(hit instanceof TacHitResult t && t.isHeadshot(), upright,
                (point.y - box.minY) / box.getYsize(), lateral);
        CompoundTag data = new CompoundTag();
        data.putUUID("victim", player.getUUID());
        data.putLong("tick", player.level().getGameTime());
        data.putInt("zone", zone.ordinal());
        bullet.getPersistentData().put(KEY, data);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforeDamage(EntityHurtByGunEvent.Pre event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || event.isCanceled()
                || event.getBullet() == null || !(event.getHurtEntity() instanceof ServerPlayer player)) return;
        PlayerHitZone zone = zone(event.getBullet(), player);
        // Even if a contact hook is unavailable, preserve TaCZ's authoritative head flag.
        if (event.isHeadShot()) zone = PlayerHitZone.HEAD;
        if (zone == PlayerHitZone.HEAD) {
            event.setHeadshot(true);
            event.setHeadshotMultiplier(zone.multiplier());
        } else {
            event.setBaseAmount(event.getBaseAmount() * zone.multiplier());
        }
        CompoundTag data = event.getBullet().getPersistentData().getCompound(KEY);
        data.putUUID("victim", player.getUUID());
        data.putLong("tick", player.level().getGameTime());
        data.putInt("zone", zone.ordinal());
        event.getBullet().getPersistentData().put(KEY, data);
    }

    public static PlayerHitZone zone(DamageSource source, ServerPlayer player) {
        // A grenade blast from a bullet must not inherit its direct head/limb contact.
        if (source.is(DamageTypeTags.IS_EXPLOSION)) return PlayerHitZone.BODY;
        return zone(source.getDirectEntity(), player);
    }

    private static PlayerHitZone zone(Entity bullet, ServerPlayer player) {
        if (bullet == null) return PlayerHitZone.BODY;
        CompoundTag data = bullet.getPersistentData().getCompound(KEY);
        if (!data.hasUUID("victim") || !player.getUUID().equals(data.getUUID("victim"))
                || data.getLong("tick") != player.level().getGameTime()) return PlayerHitZone.BODY;
        return PlayerHitZone.fromOrdinal(data.getInt("zone"));
    }
}
