package com.example.examplemod.ai.mutant;

import com.example.examplemod.ExampleMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Every mutant yields one harvested body part on death.
 *
 * <p>The part is a loose drop, not a loot backpack: mutants carry nothing,
 * the part is what remains of the body. Parts sell to the fence
 * ({@code ProjectYFenceCatalog}); prices grow with the difficulty of the
 * kill. Applies to simulation packs and hand-summoned beasts alike —
 * the body does not care who spawned it.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MutantParts {
    private MutantParts() {
    }

    @SubscribeEvent
    public static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof MutantEntity mutant)
                || event.getEntity().level().isClientSide
                || !(event.getEntity().level() instanceof ServerLevel level)) {
            return;
        }
        ItemStack part = new ItemStack(MutantContent.part(mutant.getType()));
        event.getDrops().add(new ItemEntity(level,
                mutant.getX(), mutant.getY() + 0.2D, mutant.getZ(), part));
    }
}
