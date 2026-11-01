package com.example.examplemod.ai.compat.tacznpcs.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.trade.FenceEntity;
import com.example.examplemod.ai.trade.InformantEntity;
import com.example.examplemod.ai.trade.TraderEntity;
import mod.cdv.tnpc.client.FakePlayer;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderNameTagEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Hide NPC labels in both peaceful and TaCZ fake-player combat renders. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class NpcNameTags {
    private NpcNameTags() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void renderName(RenderNameTagEvent event) {
        var entity = event.getEntity();
        // The raid boss is the one operator whose name must stay readable.
        if (entity instanceof AutoGunOperator operator
                && operator.getPersistentData().getBoolean(com.example.examplemod.ai.boss.BossDirector.LEADER_KEY)) {
            return;
        }
        if (entity instanceof AutoGunOperator || entity instanceof FakePlayer
                || entity instanceof TraderEntity || entity instanceof FenceEntity
                || entity instanceof InformantEntity) {
            event.setResult(Event.Result.DENY);
        }
    }
}
