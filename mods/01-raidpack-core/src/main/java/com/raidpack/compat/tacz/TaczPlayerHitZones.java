package com.raidpack.compat.tacz;

import com.raidpack.ExampleMod;
import com.raidpack.combat.PlayerHitZone;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.util.HitboxHelper;
import com.tacz.guns.util.TacHitResult;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Exact TaCZ contact captured before Pre; shared by both AP damage parts, scoped to bullet/victim/tick. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class TaczPlayerHitZones {
    private static final String KEY = "project_y_player_hit";
    private record LastHit(long tick, PlayerHitZone zone, ResourceLocation gunId) { }
    private static final Map<UUID, LastHit> LAST_HIT = new ConcurrentHashMap<>();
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
        long tick = player.level().getGameTime();
        ResourceLocation gunId = bullet instanceof EntityKineticBullet kb ? kb.getGunId() : null;
        CompoundTag data = new CompoundTag();
        data.putUUID("victim", player.getUUID());
        data.putLong("tick", tick);
        data.putInt("zone", zone.ordinal());
        if (gunId != null) {
            data.putString("gun", gunId.toString());
        }
        bullet.getPersistentData().put(KEY, data);
        LAST_HIT.put(player.getUUID(), new LastHit(tick, zone, gunId));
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
        long tick = player.level().getGameTime();
        ResourceLocation gunId = event.getGunId();
        if (gunId == null && event.getBullet() instanceof EntityKineticBullet kb) {
            gunId = kb.getGunId();
        }
        CompoundTag data = event.getBullet().getPersistentData().getCompound(KEY);
        data.putUUID("victim", player.getUUID());
        data.putLong("tick", tick);
        data.putInt("zone", zone.ordinal());
        if (gunId != null) {
            data.putString("gun", gunId.toString());
        }
        event.getBullet().getPersistentData().put(KEY, data);
        LAST_HIT.put(player.getUUID(), new LastHit(tick, zone, gunId));
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LAST_HIT.remove(player.getUUID());
        }
    }

    public static PlayerHitZone zone(DamageSource source, ServerPlayer player) {
        PlayerHitZone tracked = trackedZone(source, player);
        return tracked != null ? tracked : PlayerHitZone.BODY;
    }

    /** Returns the recorded TaCZ hit zone for this lethal/damage tick, or null if none was captured. */
    public static PlayerHitZone trackedZone(DamageSource source, ServerPlayer player) {
        if (source == null || player == null || source.is(DamageTypeTags.IS_EXPLOSION)) return null;
        PlayerHitZone fromBullet = trackedZone(source.getDirectEntity(), player);
        if (fromBullet != null) return fromBullet;
        LastHit last = LAST_HIT.get(player.getUUID());
        if (last != null && last.tick() == player.level().getGameTime()) {
            return last.zone();
        }
        return null;
    }

    /** Returns the recorded TaCZ gun id for this hit tick, or null if unavailable. */
    public static ResourceLocation trackedGunId(DamageSource source, ServerPlayer player) {
        if (source == null || player == null || source.is(DamageTypeTags.IS_EXPLOSION)) return null;
        Entity bullet = source.getDirectEntity();
        if (bullet != null) {
            CompoundTag data = bullet.getPersistentData().getCompound(KEY);
            if (data.hasUUID("victim") && player.getUUID().equals(data.getUUID("victim"))
                    && data.getLong("tick") == player.level().getGameTime()
                    && data.contains("gun")) {
                ResourceLocation parsed = ResourceLocation.tryParse(data.getString("gun"));
                if (parsed != null) return parsed;
            }
            if (bullet instanceof EntityKineticBullet kb && kb.getGunId() != null) {
                return kb.getGunId();
            }
        }
        LastHit last = LAST_HIT.get(player.getUUID());
        if (last != null && last.tick() == player.level().getGameTime()) {
            return last.gunId();
        }
        return null;
    }

    private static PlayerHitZone zone(Entity bullet, ServerPlayer player) {
        PlayerHitZone tracked = trackedZone(bullet, player);
        return tracked != null ? tracked : PlayerHitZone.BODY;
    }

    private static PlayerHitZone trackedZone(Entity bullet, ServerPlayer player) {
        if (bullet == null) return null;
        CompoundTag data = bullet.getPersistentData().getCompound(KEY);
        if (!data.hasUUID("victim") || !player.getUUID().equals(data.getUUID("victim"))
                || data.getLong("tick") != player.level().getGameTime()) return null;
        return PlayerHitZone.fromOrdinal(data.getInt("zone"));
    }
}
