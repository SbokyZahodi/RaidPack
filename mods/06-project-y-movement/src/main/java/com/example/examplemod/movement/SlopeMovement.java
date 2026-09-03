package com.example.examplemod.movement;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * Gives players enough step height to walk up natural one-block slopes.
 *
 * <p>The modifier is transient on purpose: it is recreated for a player on
 * every tick and is therefore not written into the player's saved attributes.
 * The same setup runs on the logical client so local movement prediction uses
 * the same step height as the authoritative server.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class SlopeMovement {
    private static final UUID STEP_HEIGHT_MODIFIER_ID = UUID.fromString(
            "6b8e2b75-5f67-4e99-8d8d-8a47b2f9d24c");
    private static final double EXTRA_STEP_HEIGHT = 0.4D;
    private static final AttributeModifier STEP_HEIGHT_MODIFIER = new AttributeModifier(
            STEP_HEIGHT_MODIFIER_ID,
            "Project Y slope climbing",
            EXTRA_STEP_HEIGHT,
            AttributeModifier.Operation.ADDITION);

    private SlopeMovement() {
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }

        ensureStepHeight(event.player);
    }

    private static void ensureStepHeight(Player player) {
        AttributeInstance stepHeight = player.getAttribute(ForgeMod.STEP_HEIGHT_ADDITION.get());
        if (stepHeight != null && stepHeight.getModifier(STEP_HEIGHT_MODIFIER_ID) == null) {
            stepHeight.addTransientModifier(STEP_HEIGHT_MODIFIER);
        }
    }
}
