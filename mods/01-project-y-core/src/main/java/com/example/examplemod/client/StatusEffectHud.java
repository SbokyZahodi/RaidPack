package com.example.examplemod.client;

import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.client.extensions.common.IClientMobEffectExtensions;

import java.util.Comparator;
import java.util.List;

/** Shared visibility and ordering of active effects, now displayed on the physical watch. */
public final class StatusEffectHud {
    private static final Comparator<MobEffectInstance> ORDER = Comparator
            .comparingInt((MobEffectInstance instance) -> priority(instance.getEffect().getCategory()))
            .thenComparing(MobEffectInstance::getDescriptionId);

    private StatusEffectHud() {
    }

    /** Shared with the physical watch: hidden and expired effects never enter the readout. */
    public static List<MobEffectInstance> visibleEffects(Player player) {
        return player.getActiveEffects().stream()
                .filter(instance -> instance.showIcon()
                        && (instance.isInfiniteDuration() || instance.getDuration() > 0)
                        && IClientMobEffectExtensions.of(instance).isVisibleInGui(instance))
                .sorted(ORDER).toList();
    }

    private static int priority(MobEffectCategory category) {
        return switch (category) {
            case HARMFUL -> 0;
            case NEUTRAL -> 1;
            case BENEFICIAL -> 2;
        };
    }

}
