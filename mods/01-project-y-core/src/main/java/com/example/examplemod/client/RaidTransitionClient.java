package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.world.RaidModifier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Client-side state machine for the raid entry cinematics.
 *
 * <p>Flow driven by the server: {@code FADE_OUT} fades the screen to full
 * black and holds it (the server teleports while the screen is dark),
 * {@code ARRIVED} fades back to the world and shows the map title for a few
 * seconds, {@code CANCEL} fades back immediately without any title.</p>
 *
 * <p>All transitions ease in/out so the fade reads as cinematic rather than
 * a hard cut. Black alpha and title alpha are sampled by
 * {@link RaidTransitionOverlay} every frame.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class RaidTransitionClient {
    /** Fade to full black takeoff; the server teleports only after the client acks it via {@code RaidFadeCompletePacket}. */
    public static final int FADE_OUT_TICKS = 40;
    private static final int FADE_IN_TICKS = 40;
    private static final int ARRIVAL_CUE_TICK = 8;
    private static final ResourceLocation ARRIVAL_CUE = new ResourceLocation(ExampleMod.MODID, "raid_arrival");
    private static final int TITLE_HOLD_TICKS = 110;
    private static final int TITLE_FADE_TICKS = 25;
    private static final int CANCEL_TICKS = 20;

    private enum Stage {
        IDLE,
        FADING_OUT,
        BLACK,
        FADING_IN,
        TITLE_HOLD,
        TITLE_FADE,
        CANCELLING
    }

    private static volatile Stage stage = Stage.IDLE;
    private static volatile int stageTick;
    private static volatile float transitionFrom;
    private static volatile String titleKey = "";
    private static volatile String subtitleKey = "";
    private static volatile RaidModifier raidModifier = RaidModifier.NONE;
    private static SoundInstance arrivalCue;

    private RaidTransitionClient() {
    }

    /** Server started the deploy sequence: fade to black and hold. */
    public static void onFadeOut() {
        stopArrivalCue();
        titleKey = "";
        subtitleKey = "";
        raidModifier = RaidModifier.NONE;
        transitionFrom = 0.0F;
        stage = Stage.FADING_OUT;
        stageTick = 0;
    }

    /**
     * Server teleported the player into the raid: fade back to the world and
     * show the map title. Also works standalone (e.g. packets reordered) by
     * fading in from whatever darkness is currently shown.
     */
    public static void onArrived(String title, String subtitle, String modifierId) {
        titleKey = title == null ? "" : title;
        subtitleKey = subtitle == null ? "" : subtitle;
        raidModifier = RaidModifier.fromId(modifierId);
        transitionFrom = blackAlpha();
        stage = Stage.FADING_IN;
        stageTick = 0;
    }

    /** Pending fade aborted (raid start rejected/aborted): back to world, no title. */
    public static void onCancel() {
        if (stage == Stage.IDLE) {
            return;
        }
        stopArrivalCue();
        titleKey = "";
        subtitleKey = "";
        raidModifier = RaidModifier.NONE;
        transitionFrom = blackAlpha();
        stage = Stage.CANCELLING;
        stageTick = 0;
    }

    /** 0..1 darkness of the fullscreen black veil. */
    public static float blackAlpha() {
        return switch (stage) {
            case FADING_OUT -> ease(progress(stageTick, FADE_OUT_TICKS));
            case BLACK -> 1.0F;
            case FADING_IN -> transitionFrom * (1.0F - ease(progress(stageTick, FADE_IN_TICKS)));
            case CANCELLING -> transitionFrom * (1.0F - progress(stageTick, CANCEL_TICKS));
            default -> 0.0F;
        };
    }

    /** 0..1 visibility of the map title card. */
    public static float titleAlpha() {
        return switch (stage) {
            case FADING_IN -> ease(progress(stageTick, FADE_IN_TICKS));
            case TITLE_HOLD -> 1.0F;
            case TITLE_FADE -> 1.0F - progress(stageTick, TITLE_FADE_TICKS);
            default -> 0.0F;
        };
    }

    public static boolean hasTitle() {
        return titleKey != null && !titleKey.isBlank();
    }

    public static Component title() {
        return Component.translatable(titleKey);
    }

    public static Component subtitle() {
        return subtitleKey == null || subtitleKey.isBlank()
                ? Component.empty()
                : Component.translatable(subtitleKey);
    }

    public static RaidModifier modifier() {
        return raidModifier;
    }

    public static boolean isTransitionActive() {
        return stage != Stage.IDLE;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || stage == Stage.IDLE) {
            return;
        }
        stageTick++;
        switch (stage) {
            case FADING_OUT -> {
                if (stageTick >= FADE_OUT_TICKS) {
                    stage = Stage.BLACK;
                    stageTick = 0;
                    // Tell the server the screen is fully dark: it may now
                    // teleport the player without the cut being visible.
                    com.example.examplemod.network.ModNetworking.sendToServer(
                            new com.example.examplemod.extraction.RaidFadeCompletePacket());
                }
            }
            case FADING_IN -> {
                if (stageTick == ARRIVAL_CUE_TICK) {
                    playArrivalCue();
                }
                if (stageTick >= FADE_IN_TICKS) {
                    stage = Stage.TITLE_HOLD;
                    stageTick = 0;
                }
            }
            case TITLE_HOLD -> {
                if (stageTick >= TITLE_HOLD_TICKS) {
                    stage = Stage.TITLE_FADE;
                    stageTick = 0;
                }
            }
            case TITLE_FADE -> {
                if (stageTick >= TITLE_FADE_TICKS) {
                    reset();
                }
            }
            case CANCELLING -> {
                if (stageTick >= CANCEL_TICKS) {
                    reset();
                }
            }
            default -> {
            }
        }
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        reset();
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    private static void playArrivalCue() {
        Minecraft minecraft = Minecraft.getInstance();
        if (arrivalCue != null || minecraft.player == null || minecraft.isPaused()) {
            return;
        }
        arrivalCue = new SimpleSoundInstance(ARRIVAL_CUE, SoundSource.MUSIC, 0.68F, 1.0F,
                SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE,
                0.0D, 0.0D, 0.0D, true);
        minecraft.getSoundManager().play(arrivalCue);
    }

    private static void stopArrivalCue() {
        if (arrivalCue != null) {
            Minecraft.getInstance().getSoundManager().stop(arrivalCue);
            arrivalCue = null;
        }
    }

    private static void reset() {
        stopArrivalCue();
        stage = Stage.IDLE;
        stageTick = 0;
        transitionFrom = 0.0F;
        titleKey = "";
        subtitleKey = "";
        raidModifier = RaidModifier.NONE;
    }

    private static float progress(int tick, int duration) {
        if (duration <= 0) {
            return 1.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, tick / (float) duration));
    }

    /** Smoothstep easing so fades accelerate gently instead of cutting linearly. */
    private static float ease(float value) {
        float clamped = Math.max(0.0F, Math.min(1.0F, value));
        return clamped * clamped * (3.0F - 2.0F * clamped);
    }
}
