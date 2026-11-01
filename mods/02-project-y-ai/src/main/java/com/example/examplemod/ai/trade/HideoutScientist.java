package com.example.examplemod.ai.trade;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.hideout.HideoutLayout;
import com.example.examplemod.hideout.HideoutService;
import com.example.examplemod.hideout.HideoutSessions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** A stationary laboratory worker, independent of the base merchant roster. */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class HideoutScientist {
    public static final String ID = "hideout_scientist";
    private static boolean spawning;
    private HideoutScientist() { }
    public static boolean isScientist(TraderEntity entity) { return ID.equals(entity.getTraderId()); }
    public static void open(ServerPlayer player, TraderEntity scientist) {
        if (!isScientist(scientist) || !scientist.isAlive()
                || player.distanceToSqr(scientist) > 36 || !HideoutService.owns(player)
                || !scientist.getPersistentData().hasUUID("HideoutOwner")
                || !scientist.getPersistentData().getUUID("HideoutOwner").equals(player.getUUID())) return;
        HideoutSessions.open(player, "laboratory", HideoutLayout.site("laboratory").anchor());
    }
    public static boolean ensure(ServerPlayer player) {
        var level = player.serverLevel();
        var space = HideoutLayout.occupants("laboratory").get(0);
        // Only recreate beside a player after the surrounding entity chunks have loaded.
        if (player.distanceToSqr((space.minX + space.maxX) / 2, space.minY, (space.minZ + space.maxZ) / 2) > 4096) return true;
        var workers = level.getEntitiesOfClass(TraderEntity.class, space.inflate(8), HideoutScientist::isScientist);
        if (!workers.isEmpty()) {
            var worker = workers.get(0);
            worker.getPersistentData().putUUID("HideoutOwner", player.getUUID());
            workers.stream().skip(1).forEach(net.minecraft.world.entity.Entity::discard);
            return true;
        }
        if (!level.noCollision(space) || !level.getEntities(null, space).isEmpty()) return false;
        TraderEntity worker = ExampleMod.TRADER.get().create(level);
        if (worker == null) return false;
        worker.setTraderId(ID);
        worker.getPersistentData().putUUID("HideoutOwner", player.getUUID());
        worker.moveTo((space.minX + space.maxX) / 2, space.minY, (space.minZ + space.maxZ) / 2, 90, 0);
        worker.setPersistenceRequired(); worker.setInvulnerable(true);
        worker.applyTraderName(Component.literal("Учёный · Лаборатория"));
        spawning = true;
        try { return level.addFreshEntity(worker); } finally { spawning = false; }
    }
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void join(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (spawning || !(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof TraderEntity worker) || !isScientist(worker)) return;
        var root = com.example.examplemod.hideout.HideoutData.get(level).world();
        String owner = root.getString("Owner");
        if (owner.isBlank() || !root.getCompound("Players").getCompound(owner).getBoolean("laboratory")
                || !worker.getPersistentData().hasUUID("HideoutOwner")
                || !worker.getPersistentData().getUUID("HideoutOwner").toString().equals(owner)) event.setCanceled(true);
    }
    public static void resetCopy(ServerLevel level) {
        level.getEntitiesOfClass(TraderEntity.class, HideoutLayout.site("laboratory").bounds().inflate(8),
                HideoutScientist::isScientist).forEach(net.minecraft.world.entity.Entity::discard);
    }
}
