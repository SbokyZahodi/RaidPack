package com.example.examplemod.client.watch;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.util.Mth;

/**
 * Poses the raised left arm that carries the watch during inspection.
 *
 * <p>The vignette is built on the pose stack that Forge hands to {@code RenderHandEvent}, and that
 * stack already carries the vanilla first-person layers applied by
 * {@code GameRenderer.renderItemInHand}: the damage tilt of {@code bobHurt}, the walking sway of
 * {@code bobView}, and then the camera turn lag of {@code ItemInHandRenderer.renderHandsWithItems}.
 * Every one of them is a view-space transform, so their visible effect grows as geometry comes
 * closer to the eye. The raised arm sits about .72 blocks away and swayed with every step and every
 * hit while the player was reading the watch, while the world behind it barely moved. The raised arm
 * is therefore rebuilt on a camera-anchored base: no inherited layer can reach it, and the raised
 * scene reads like a hand held still in front of the face. Body movement still reaches the arm
 * through its own lift and settle.</p>
 *
 * <p>The settled hold deliberately has no breathing or other idle offset. The display is thin,
 * emissive, high-contrast geometry; even a subpixel sway makes its anti-aliased borders crawl as
 * the temporal resolve re-converges every frame. A fixed pose keeps every stroke on the same pixels
 * until the player releases the watch.</p>
 *
 * <p>The lowered native hand is deliberately not touched here: it keeps the inherited stack, so the
 * vanilla/TaCZ timeline of the real hand and its item stays exactly as the game draws it.</p>
 */
public final class WatchArmScene {
    private WatchArmScene() { }

    /**
     * Anchors the pose to the camera and raises the arm along the scene's lift curve, leaving the
     * result on the stack for the forearm renderer.
     *
     * @param lift  raised arm amount, 0 at the lowered start and 1 in the readable hold
     * @param slim  slim player model, whose forearm pivot is half a pixel narrower
     */
    public static void apply(PoseStack pose, float lift, boolean slim) {
        // Drop the inherited damage tilt, view bob and turn lag; the arm is read, not carried.
        pose.last().pose().identity();
        pose.last().normal().identity();
        // Raise the forearm from below and settle the wrist; the same numbers run in reverse on release.
        pose.translate(Mth.lerp(lift, -.38F, -.055F), Mth.lerp(lift, -1.12F, -.16F),
                Mth.lerp(lift, -.85F, -.72F));
        pose.mulPose(Axis.ZP.rotationDegrees(Mth.lerp(lift, -32F, -12F)));
        pose.mulPose(Axis.YP.rotationDegrees(Mth.lerp(lift, 110F, 180F)));
        pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(lift, -20F, 4F)));
        float pivot = (slim ? 5.5F : 6F) / 16F;
        pose.translate(-pivot, -10F / 16F, 0);
    }
}
