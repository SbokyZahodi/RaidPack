package com.example.examplemod.content.watch;

import com.example.examplemod.client.watch.WatchMount;
import com.example.examplemod.client.watch.ArmorWristMount;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.List;
import java.util.Map;

/** Offline checks of phase ownership, reversals, fixed-tick sampling and server-time formatting. */
public final class WatchInspectionTest {
    public static void main(String[] args) {
        wristAttachment();
        WatchInspectMotion motion = new WatchInspectMotion();
        require(!motion.isActive(), "Idle must leave both hands alone");
        for (int tick = 0; tick < 160; tick++) {
            var end = motion.sample(1);
            boolean looking = tick < 5 || tick >= 9 && tick < 15 || tick >= 18 && tick < 65;
            motion.tick(looking);
            near(end.amount(), motion.sample(0).amount(), "An interruption must start at the incoming pose");
            var frozen = motion.sample(.4F);
            for (int sample = 0; sample <= 100; sample++) {
                var frame = motion.sample(sample / 100F);
                require(frame.amount() >= 0 && frame.amount() <= 1, "Spring must remain bounded");
                require(frame.wrist() == 0 || frame.lowered() == 1,
                        "The native left hand must be lowered before the wrist scene becomes visible");
                require(frozen.equals(motion.sample(.4F)), "Render passes and FPS must not advance the action");
            }
            if (tick == 60) require(motion.sample(1).wrist() == 1, "Held inspect must settle into a readable pose");
        }
        require(!motion.isActive(), "Release must fully relinquish both hands");
        motion.tick(true);
        motion.reset();
        require(!motion.isActive() && motion.sample(.5F).equals(new WatchInspectMotion.Frame(0, 0, 0)),
                "Death/world change must remove both current and interpolated pose");

        int[] zero = WatchDisplay.segments(true, 0);
        int[] countdown = WatchDisplay.segments(true, 12 * 60 + 34);
        require(java.util.Arrays.equals(zero, new int[]{0x3f, 0x3f, 0x3f, 0x3f}), "Zero deadline must read 00:00");
        require(java.util.Arrays.equals(countdown, new int[]{0x06, 0x5b, 0x4f, 0x66}), "Display must read server MM:SS");
        require(java.util.Arrays.equals(WatchDisplay.segments(true, -9), zero), "No negative raid time");
        require(java.util.Arrays.equals(WatchDisplay.segments(false, 754), new int[]{0x40, 0x40, 0x40, 0x40}),
                "Outside a raid the watch must not show a stale countdown");
        require(java.util.Arrays.equals(WatchDisplay.segments(true, Integer.MAX_VALUE),
                WatchDisplay.segments(true, 99 * 60 + 59)), "Four digit display must clamp oversized durations");
        watchVitals();
        System.out.println("Watch inspection: final animated wrist attachment, compact case, phase ownership, reversals, render independence, cleanup, MM:SS, vitals strips and their glyphs passed; no game started.");
    }

    /**
     * The corner vitals panel is gone, so the strips on the watch face are the only
     * health and hunger readout: their ratios, clamps and the critical threshold must
     * stay honest without a running game.
     */
    private static void watchVitals() {
        WatchVitals full = WatchVitals.of(20F, 20F, 0F, 20);
        near(full.health(), 1F, "Full health must fill the strip");
        near(full.hunger(), 1F, "Full food must fill the strip");
        require(full.healthColor() == WatchVitals.HEALTH_COLOR, "Healthy strip must keep the pale readout color");
        require(full.absorption() == 0F, "No absorption without extra hearts");

        WatchVitals critical = WatchVitals.of(4F, 20F, 6F, 3);
        near(critical.health(), .2F, "Health must scale against the player's maximum");
        near(critical.absorption(), .3F, "Absorption must scale against the maximum health");
        near(critical.hunger(), .15F, "Food must scale against the vanilla maximum");
        require(critical.healthColor() == WatchVitals.HEALTH_CRITICAL_COLOR,
                "Quarter health and below must turn critical");
        require(WatchVitals.of(5.01F, 20F, 0F, 20).healthColor() == WatchVitals.HEALTH_COLOR,
                "The critical color must start exactly at the threshold");
        near(WatchVitals.of(5F, 20F, 0F, 20).health(), .25F,
                "A fifth of health sits exactly on the critical threshold");

        WatchVitals overfull = WatchVitals.of(30F, 20F, 40F, 25);
        near(overfull.health(), 1F, "Extra health must never overfill the strip");
        near(overfull.absorption(), 1F, "Absorption share must clamp to the strip");
        near(overfull.hunger(), 1F, "Food above the vanilla maximum must clamp");

        WatchVitals empty = WatchVitals.of(0F, 20F, 0F, 0);
        near(empty.health(), 0F, "Zero health must empty the strip");
        near(empty.hunger(), 0F, "Zero food must empty the strip");
        require(empty.healthColor() == WatchVitals.HEALTH_CRITICAL_COLOR, "Zero health is critical");

        WatchVitals degenerate = WatchVitals.of(5F, 0F, 3F, 20);
        near(degenerate.health(), 0F, "A zero maximum must not divide");
        near(degenerate.absorption(), 0F, "A zero maximum must not divide absorption");
        require(degenerate.healthColor() == WatchVitals.HEALTH_CRITICAL_COLOR,
                "A degenerate maximum must read critical rather than healthy");

        require(iconShape(WatchVitals.HEALTH_ICON, 22), "The health glyph must stay a 22-cell 6x5 heart");
        require(iconShape(WatchVitals.HUNGER_ICON, 13), "The hunger glyph must stay a 13-cell 5x5 fork");
        require(WatchVitals.HEALTH_ICON[0].length > WatchVitals.HUNGER_ICON[0].length,
                "The wider heart glyph must keep the strips aligned on one right edge");
    }

    /** Rectangular glyph with a non-empty silhouette; an empty mask would hide the strip's meaning. */
    private static boolean iconShape(boolean[][] cells, int filled) {
        if (cells.length == 0 || cells[0].length == 0) return false;
        int count = 0;
        for (boolean[] row : cells) {
            if (row.length != cells[0].length) return false;
            for (boolean cell : row) if (cell) count++;
        }
        return count == filled;
    }

    private static void wristAttachment() {
        require(.304F * WatchMount.CASE_SCALE < 4F / 16F, "Compact case must be narrower than a regular forearm");
        for (boolean slim : new boolean[]{false, true}) for (int frame = 0; frame < 360; frame++) {
            float t = frame * .07F;
            ModelPart arm = new ModelPart(List.of(), Map.of());
            arm.setPos(5 + (float) Math.sin(t) * .4F, 2 + (float) Math.cos(t) * .3F, (float) Math.sin(t) * .25F);
            arm.xRot = (float) Math.sin(t) * .3F;
            arm.yRot = (float) Math.cos(t) * .25F;
            arm.zRot = -.1F + (float) Math.sin(t * 1.3F) * .2F;
            arm.xScale = 1.05F;
            arm.yScale = 1.1F;
            arm.zScale = .95F;
            PoseStack pose = new PoseStack();
            pose.translate(-.055F, -.16F, -.72F);
            pose.mulPose(new Quaternionf().rotationZYX(-.2F, 3.14F, .07F));
            Matrix4f root = new Matrix4f(pose.last().pose());
            float centerX = (slim ? .5F : 1F) / 16F;
            Vector3f expected = new Vector3f(centerX, .5F, 0).mul(arm.xScale, arm.yScale, arm.zScale)
                    .rotate(new Quaternionf().rotationZYX(arm.zRot, arm.yRot, arm.xRot))
                    .add(arm.x / 16F, arm.y / 16F, arm.z / 16F);
            root.transformPosition(expected);
            pose.pushPose();
            WatchMount.apply(pose, arm, slim);
            Vector3f actual = pose.last().pose().transformPosition(new Vector3f());
            require(actual.distance(expected) < .000001F,
                    "Watch must follow final skin pivot/idle roll/animation/scale rather than a fixed shoulder offset");
            pose.popPose();
            ArmorWristMount armor = new ArmorWristMount(.36F, .625F, .015F, .19F, .23F);
            Vector3f armorExpected = new Vector3f(armor.x() - 5F / 16F, armor.y() - 2F / 16F, armor.z())
                    .mul(arm.xScale, arm.yScale, arm.zScale)
                    .rotate(new Quaternionf().rotationZYX(arm.zRot, arm.yRot, arm.xRot))
                    .add(arm.x / 16F, arm.y / 16F, arm.z / 16F);
            root.transformPosition(armorExpected);
            WatchMount.applyArmor(pose, arm, armor);
            require(pose.last().pose().transformPosition(new Vector3f()).distance(armorExpected) < .000001F,
                    "Third-person armor attachment must share the imported sleeve's inverse shoulder pivot");
        }
    }

    private static void near(float actual, float expected, String message) {
        require(Math.abs(actual - expected) < .000001F, message);
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
