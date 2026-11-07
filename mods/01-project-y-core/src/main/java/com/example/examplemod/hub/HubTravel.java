package com.example.examplemod.hub;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.HubStatePacket;
import com.example.examplemod.network.ModNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Server-owned visits in the authored overworld; the original anchor survives logout. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class HubTravel {
    private HubTravel() { }
    public static String current(ServerPlayer player) {
        return player.getPersistentData().getCompound(HubVisitData.KEY).getString("Hub");
    }
    public static boolean atHub(ServerPlayer player) {
        return player.level().dimension().equals(Level.OVERWORLD) && FactionHubs.ALL.stream()
                .anyMatch(h -> h.bounds().contains(player.getX(), player.getY(), player.getZ()));
    }
    public static String unavailable(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.isPassenger()
                || player.isSleeping()) return "hub.examplemod.busy";
        var check = new HubTravelCheckEvent(player);
        MinecraftForge.EVENT_BUS.post(check);
        return check.error;
    }
    public static void sync(ServerPlayer player, String message, boolean travelled) {
        ModNetworking.sendToPlayer(player, new HubStatePacket(current(player), unavailable(player), message, travelled));
    }
    public static void request(ServerPlayer player, int faction) {
        if (faction == -2) { sync(player, "", false); return; }
        if (faction >= 0 && !HubTravelRules.VISITS_ENABLED) { sync(player, "", false); return; }
        String error = unavailable(player);
        if (!error.isEmpty()) { sync(player, error, false); return; }
        long now = player.serverLevel().getGameTime();
        if (now < player.getPersistentData().getLong("project_y_hub_next_travel")) {
            sync(player, "hub.examplemod.wait", false); return;
        }
        if (faction == -1) { returnHome(player); return; }
        var hub = FactionHubs.forFaction(faction);
        if (hub == null || hub.id().equals(current(player))) { sync(player, "", false); return; }
        if (!HubVisitData.active(player.getPersistentData())
                && !safe(player.serverLevel(), player.getX(), player.getY(), player.getZ())) {
            sync(player, "hub.examplemod.busy", false); return;
        }
        ServerLevel level = player.server.getLevel(Level.OVERWORLD);
        var p = hub.arrival();
        if (level == null || !safe(level, p.x(), p.y(), p.z())) {
            sync(player, "hub.examplemod.blocked", false); return;
        }
        HubVisitData.begin(player.getPersistentData(), hub.id(), player.level().dimension().location().toString(),
                player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
        move(player, level, p.x(), p.y(), p.z(), p.yaw(), 0);
    }
    public static boolean safe(ServerLevel level, double x, double y, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return false;
        BlockPos feet = BlockPos.containing(x, y, z);
        if (!level.getWorldBorder().isWithinBounds(feet) || y < level.getMinBuildHeight() + 1
                || y > level.getMaxBuildHeight() - 2) return false;
        level.getChunkAt(feet);
        AABB body = new AABB(x - .3, y, z - .3, x + .3, y + 1.8, z + .3);
        return level.getBlockCollisions(null, body.move(0, -.05, 0)).iterator().hasNext()
                && level.getFluidState(feet).isEmpty() && level.noCollision(body);
    }
    private static void returnHome(ServerPlayer player) {
        if (!HubVisitData.active(player.getPersistentData())) { sync(player, "", false); return; }
        CompoundTag visit = player.getPersistentData().getCompound(HubVisitData.KEY);
        ResourceLocation dimension = ResourceLocation.tryParse(visit.getString("Dimension"));
        ServerLevel level = dimension == null ? null : player.server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        double x = visit.getDouble("X"), y = visit.getDouble("Y"), z = visit.getDouble("Z");
        if (level == null || !safe(level, x, y, z)) {
            sync(player, "hub.examplemod.return_blocked", false); return;
        }
        float yaw = visit.getFloat("Yaw"), pitch = visit.getFloat("Pitch");
        HubVisitData.clear(player.getPersistentData());
        move(player, level, x, y, z, yaw, pitch);
    }
    private static void move(ServerPlayer player, ServerLevel level, double x, double y, double z, float yaw, float pitch) {
        player.closeContainer();
        player.stopRiding();
        player.teleportTo(level, x, y, z, yaw, pitch);
        player.setDeltaMovement(0, 0, 0);
        player.fallDistance = 0;
        player.getPersistentData().putLong("project_y_hub_next_travel", level.getGameTime() + 40);
        sync(player, "", true);
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player, "", false);
    }
    @SubscribeEvent public static void clone(PlayerEvent.Clone event) {
        // A death must not leave an old return anchor attached to a newly spawned character.
        if (!event.isWasDeath() && HubVisitData.active(event.getOriginal().getPersistentData()))
            event.getEntity().getPersistentData().put(HubVisitData.KEY,
                    event.getOriginal().getPersistentData().getCompound(HubVisitData.KEY).copy());
    }
    @SubscribeEvent public static void protection(LivingAttackEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && !current(player).isEmpty() && atHub(player)
                && unavailable(player).isEmpty() && !event.getSource().is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY))
            event.setCanceled(true);
    }
}
