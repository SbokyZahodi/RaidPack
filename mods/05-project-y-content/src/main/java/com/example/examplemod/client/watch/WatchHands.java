package com.example.examplemod.client.watch;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;

/** Which first-person hands belong to the inspection scene and get lowered below view. */
public final class WatchHands {
    private WatchHands() { }

    /** The watch is always on the left wrist, so a right-handed player takes the off hand. */
    public static InteractionHand watchHand(HumanoidArm mainArm) {
        return mainArm == HumanoidArm.LEFT ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
    }

    public static boolean isWatchHand(InteractionHand hand, HumanoidArm mainArm) {
        return hand != null && hand == watchHand(mainArm);
    }

    /** The hand of the right arm, which is the one not wearing the watch. */
    public static InteractionHand rightHand(HumanoidArm mainArm) {
        return mainArm == HumanoidArm.RIGHT ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
    }

    /**
     * True when the scene lowers this hand below the view.
     *
     * <p>The watch hand always goes down. A gun rendered by TaCZ carries both of its hands as
     * part of the weapon model, so the whole weapon is lowered instead: the support left hand
     * must not be torn off the gun and replaced by a second, separately animated arm. An empty
     * right hand also goes down, so only the raised arm with the watch stays in the frame.</p>
     */
    public static boolean lowersHand(InteractionHand hand, HumanoidArm mainArm, boolean gunHeld, boolean rightHandEmpty) {
        if (hand == null) return false;
        if (gunHeld) return true;
        return isWatchHand(hand, mainArm) || (rightHandEmpty && hand == rightHand(mainArm));
    }
}
