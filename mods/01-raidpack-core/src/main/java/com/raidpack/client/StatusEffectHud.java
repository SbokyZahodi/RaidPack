package com.raidpack.client;

import com.raidpack.ExampleMod;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.client.extensions.common.IClientMobEffectExtensions;

import java.util.Comparator;
import java.util.List;

/** Shared visibility and ordering of active effects, now displayed on the physical watch. */
public final class StatusEffectHud {
    private static final String MOD_EFFECT_PREFIX = "effect." + ExampleMod.MODID + ".";
    private static final Comparator<MobEffectInstance> ORDER = Comparator
            .comparingInt((MobEffectInstance instance) -> priority(instance.getEffect().getCategory()))
            .thenComparing(MobEffectInstance::getDescriptionId);

    private StatusEffectHud() {
    }

    /**
     * Shared with the physical watch: shows only RaidPack mod effects (healing,
     * hideout meals, raid mutagens) and stimulant speed, keeping vanilla status
     * effects like haste, mining fatigue, weakness, slowness and nausea off the face.
     */
    public static List<MobEffectInstance> visibleEffects(Player player) {
        return player.getActiveEffects().stream()
                .filter(instance -> instance.showIcon()
                        && (instance.isInfiniteDuration() || instance.getDuration() > 0)
                        && isWatchEffect(instance.getEffect())
                        && IClientMobEffectExtensions.of(instance).isVisibleInGui(instance))
                .sorted(ORDER).toList();
    }

    public static boolean isWatchEffect(MobEffect effect) {
        if (effect == null) {
            return false;
        }
        return effect == MobEffects.MOVEMENT_SPEED || isWatchEffectId(effect.getDescriptionId());
    }

    static boolean isWatchEffectId(String descriptionId) {
        if (descriptionId == null) {
            return false;
        }
        return descriptionId.equals("effect.minecraft.speed")
                || descriptionId.startsWith(MOD_EFFECT_PREFIX);
    }

    private static int priority(MobEffectCategory category) {
        return switch (category) {
            case HARMFUL -> 0;
            case NEUTRAL -> 1;
            case BENEFICIAL -> 2;
        };
    }

}
