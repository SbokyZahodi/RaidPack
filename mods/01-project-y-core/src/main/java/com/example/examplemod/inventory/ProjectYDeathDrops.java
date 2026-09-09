package com.example.examplemod.inventory;

import com.example.examplemod.ExampleMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Deletes player items on death instead of scattering them in the world.
 *
 * <p>Vanilla death moves the whole player inventory into
 * {@link LivingDropsEvent#getDrops()}. Clearing that list removes the items
 * from the world entirely: no {@code ItemEntity} is spawned and the respawned
 * player starts empty. Detached storages (armor card, weapon loadout) already
 * live in persistent data that is not copied on death, so they vanish as well
 * without extra handling.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYDeathDrops {
    private ProjectYDeathDrops() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer)) {
            return;
        }
        if (event.getEntity().level().isClientSide) {
            return;
        }
        event.getDrops().clear();
    }
}
