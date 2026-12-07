package com.example.examplemod.ai.trade;

import com.example.examplemod.ExampleMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;

/** Legacy scientist cleanup: the hideout laboratory upgrade has been retired. */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class HideoutScientist {
    public static final String ID = "hideout_scientist";
    private static final AABB RETIRED_AREA = new AABB(-5363, 75, 2719, -5356, 78, 2724).inflate(8);

    private HideoutScientist() { }

    public static boolean isScientist(TraderEntity entity) { return ID.equals(entity.getTraderId()); }

    public static void open(ServerPlayer player, TraderEntity scientist) {
        if (isScientist(scientist)) scientist.discard();
    }

    public static boolean ensure(ServerPlayer player) { return false; }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void join(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel) || !(event.getEntity() instanceof TraderEntity worker)) return;
        if (isScientist(worker)) event.setCanceled(true);
    }

    public static int resetCopy(ServerLevel level) {
        var workers = level.getEntitiesOfClass(TraderEntity.class, RETIRED_AREA, HideoutScientist::isScientist);
        workers.forEach(net.minecraft.world.entity.Entity::discard);
        return workers.size();
    }
}
