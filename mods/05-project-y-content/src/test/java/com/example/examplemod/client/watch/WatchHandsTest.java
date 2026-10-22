package com.example.examplemod.client.watch;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;

/** Offline check of the watch hand ownership rule used by the first-person scene. */
public final class WatchHandsTest {
    public static void main(String[] args) {
        check(WatchHands.watchHand(HumanoidArm.RIGHT) == InteractionHand.OFF_HAND,
                "Right-handed players wear the watch on the off hand");
        check(WatchHands.watchHand(HumanoidArm.LEFT) == InteractionHand.MAIN_HAND,
                "Left-handed players wear the watch on the main hand");
        check(WatchHands.isWatchHand(InteractionHand.OFF_HAND, HumanoidArm.RIGHT),
                "Off hand is the watch hand for right-handed players");
        check(!WatchHands.isWatchHand(InteractionHand.MAIN_HAND, HumanoidArm.RIGHT),
                "Main hand stays native for right-handed players");
        check(WatchHands.isWatchHand(InteractionHand.MAIN_HAND, HumanoidArm.LEFT),
                "Main hand is the watch hand for left-handed players");
        check(!WatchHands.isWatchHand(InteractionHand.OFF_HAND, HumanoidArm.LEFT),
                "Off hand stays native for left-handed players");
        check(!WatchHands.isWatchHand(null, HumanoidArm.RIGHT), "Missing hand must not match the watch hand");
        check(WatchHands.rightHand(HumanoidArm.RIGHT) == InteractionHand.MAIN_HAND,
                "The right arm uses the main hand for right-handed players");
        check(WatchHands.rightHand(HumanoidArm.LEFT) == InteractionHand.OFF_HAND,
                "The right arm uses the off hand for left-handed players");
        check(WatchHands.lowersHand(InteractionHand.OFF_HAND, HumanoidArm.RIGHT, false, true),
                "Empty-handed scene lowers the watch hand");
        check(WatchHands.lowersHand(InteractionHand.MAIN_HAND, HumanoidArm.RIGHT, false, true),
                "An empty right hand is lowered too");
        check(!WatchHands.lowersHand(InteractionHand.MAIN_HAND, HumanoidArm.RIGHT, false, false),
                "A right hand with an item stays in its normal pose");
        check(WatchHands.lowersHand(InteractionHand.MAIN_HAND, HumanoidArm.LEFT, false, true),
                "Left-handed scene lowers the watch main hand");
        check(WatchHands.lowersHand(InteractionHand.OFF_HAND, HumanoidArm.LEFT, false, true),
                "An empty right off hand is lowered for left-handed players");
        check(!WatchHands.lowersHand(InteractionHand.OFF_HAND, HumanoidArm.LEFT, false, false),
                "A right off hand with an item stays in its normal pose");
        check(WatchHands.lowersHand(InteractionHand.MAIN_HAND, HumanoidArm.RIGHT, true, false)
                        && WatchHands.lowersHand(InteractionHand.OFF_HAND, HumanoidArm.RIGHT, true, false),
                "A TaCZ gun takes both of its hands below the view");
        check(WatchHands.lowersHand(InteractionHand.MAIN_HAND, HumanoidArm.LEFT, true, false)
                        && WatchHands.lowersHand(InteractionHand.OFF_HAND, HumanoidArm.LEFT, true, false),
                "A TaCZ gun takes both hands below the view for left-handed players too");
        check(!WatchHands.lowersHand(null, HumanoidArm.RIGHT, false, true), "Missing hand must not be lowered");
        System.out.println("Watch hand rule passed: the watch wrist is taken, a TaCZ gun goes down whole and"
                + " an empty right hand goes down too; no game started.");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
