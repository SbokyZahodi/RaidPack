package com.raidpack.client.anim;

import dev.tr7zw.firstperson.FirstPersonModelCore;
import dev.tr7zw.firstperson.LogicHandler;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;

/**
 * Optional isolation layer for First-Person Model (FPM) so our 22-bone articulated
 * character & DQS armor render natively in the first-person body pass without
 * ever referencing FPM types if the mod is absent.
 */
public final class FirstPersonArticulatedBridge {
    private static final boolean LOADED = ModList.get().isLoaded("firstperson");

    private FirstPersonArticulatedBridge() {
    }

    public static boolean isFpmBodyPass() {
        return LOADED && Impl.isRenderingPlayer();
    }

    public static Vec3 fpmOffset() {
        return LOADED ? Impl.offset() : Vec3.ZERO;
    }

    public static boolean shouldHideArms(LivingEntity entity) {
        return LOADED && Impl.shouldHideArms(entity);
    }

    private static final class Impl {
        static boolean isRenderingPlayer() {
            return FirstPersonModelCore.isRenderingPlayer;
        }

        static Vec3 offset() {
            FirstPersonModelCore core = FirstPersonModelCore.instance;
            if (core == null) {
                return Vec3.ZERO;
            }
            LogicHandler logic = core.getLogicHandler();
            if (logic == null) {
                return Vec3.ZERO;
            }
            Vec3 off = logic.getOffset();
            return off != null ? off : Vec3.ZERO;
        }

        static boolean shouldHideArms(LivingEntity entity) {
            FirstPersonModelCore core = FirstPersonModelCore.instance;
            if (core == null) {
                return true;
            }
            LogicHandler logic = core.getLogicHandler();
            if (logic == null) {
                return true;
            }
            // Use hideArmsAndItems() directly (not showVanillaHands()): in FPM dynamicMode + vanillaHandsMode=ALL,
            // showVanillaHands() stays true even when looking down, whereas hideArmsAndItems() turns false when
            // looking down >30° so our 22-bone shoulder-attached body arms appear right on cue (and our coremod
            // already ORs FirstPersonItemUseBridge.ownsHands into hideArmsAndItems).
            return logic.hideArmsAndItems(entity);
        }
    }
}
