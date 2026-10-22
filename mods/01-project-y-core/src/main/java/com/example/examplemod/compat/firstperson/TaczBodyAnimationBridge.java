package com.example.examplemod.compat.firstperson;

import com.tacz.guns.compat.playeranimator.PlayerAnimatorCompat;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess;
import dev.tr7zw.firstperson.FirstPersonModelCore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Loaded only with FPM, TaCZ and PlayerAnimator; leaves TaCZ's gun renderer untouched. */
public final class TaczBodyAnimationBridge {
    private static final ResourceLocation[] BODY_LAYERS = {
            PlayerAnimatorCompat.LOWER_ANIMATION,
            PlayerAnimatorCompat.LOOP_UPPER_ANIMATION,
            PlayerAnimatorCompat.ONCE_UPPER_ANIMATION,
            PlayerAnimatorCompat.ROTATION_ANIMATION
    };
    private static final Set<ModifierLayer<?>> maskedLayers =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static boolean installed;

    private TaczBodyAnimationBridge() {
    }

    public static void install() {
        if (!installed) {
            installed = true;
            MinecraftForge.EVENT_BUS.register(TaczBodyAnimationBridge.class);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        if (!(event.getEntity() instanceof AbstractClientPlayer player)
                || player != Minecraft.getInstance().getCameraEntity()) {
            return;
        }
        // Attach before model setup, including the first frame after joining a world.
        // A modifier survives TaCZ replacing animations and adding/removing fades.
        var data = PlayerAnimationAccess.getPlayerAssociatedData(player);
        for (ResourceLocation id : BODY_LAYERS) {
            if (data.get(id) instanceof ModifierLayer<?> layer && maskedLayers.add(layer)) {
                layer.addModifierBefore(new FirstPersonAnimationMask(() ->
                        FirstPersonModelCore.isRenderingPlayer
                                && player == Minecraft.getInstance().getCameraEntity()));
            }
        }
    }
}
