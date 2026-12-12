package com.raidpack.content.watch;

import com.raidpack.client.watch.WatchArmScene;
import com.raidpack.client.watch.WatchMount;
import com.raidpack.client.watch.ArmorWristMount;
import com.raidpack.compat.firstperson.FirstPersonItemUseBridge;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.List;
import java.util.Map;

/** Offline checks of phase ownership, reversals, fixed-tick sampling, wrist attachment and the camera-anchored raised arm. */
public final class WatchInspectionTest {
    private static void npcRenderScope() {
        require(!com.raidpack.client.NpcRenderContext.active(), "NPC scope leaked into player render");
        try (var outer = com.raidpack.client.NpcRenderContext.enter()) {
            try (var inner = com.raidpack.client.NpcRenderContext.enter()) {
                require(com.raidpack.client.NpcRenderContext.active(), "Nested NPC scope missing");
                inner.close();
            }
            require(com.raidpack.client.NpcRenderContext.active(), "Nested close cleared outer NPC scope");
        }
        try (var scope = com.raidpack.client.NpcRenderContext.enter()) {
            throw new IllegalStateException("render failure probe");
        } catch (IllegalStateException expected) { }
        require(!com.raidpack.client.NpcRenderContext.active(), "Failed NPC render hid the player's watch");
    }

    public static void main(String[] args) {
        npcRenderScope();
        watchEffects();
        wristAttachment();
        raisedArmIsCameraAnchored();
        firstPersonModelPolicy();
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
        System.out.println("Watch inspection: final animated wrist attachment, camera-anchored raised arm, compact case, phase ownership, reversals, render independence, cleanup, MM:SS, vitals strips, effect placement and overflow pages passed; no game started.");
    }

    /** No effect may overlap the food strip, the blood pH readout, or become unreachable on overflow pages. */
    private static void watchEffects() {
        float phRight = WatchEffectLayout.LEFT - WatchEffectLayout.CELL_WIDTH;
        float phBottom = WatchEffectLayout.TOP - WatchEffectLayout.ROW_HEIGHT;
        for (int slot = 0; slot < WatchEffectLayout.CAPACITY; slot++) {
            float left = WatchEffectLayout.left(slot);
            float right = left - WatchEffectLayout.CELL_WIDTH;
            float top = WatchEffectLayout.top(slot);
            require(left <= .135F && right >= -.135F, "Effects cross the watch glass edge");
            require(top <= -.059F, "Effects overlap the hunger strip or icon");
            require(left <= phRight + .0001F || top <= phBottom + .0001F,
                    "Effects overlap the left-aligned blood pH readout");
            require(top - WatchEffectLayout.ICON_SIZE > WatchEffectLayout.DISPLAY_BOTTOM,
                    "Effects cross the bottom watch edge");
            require(WatchEffectLayout.TEXT_SCALE * 9 < WatchEffectLayout.ROW_HEIGHT,
                    "Effect countdowns overlap the next row");
        }
        require(WatchEffectLayout.PAGE_INDICATOR_Y < WatchEffectLayout.top(WatchEffectLayout.CAPACITY - 1) - WatchEffectLayout.ICON_SIZE,
                "Page indicator overlaps the bottom effect row");
        require(WatchEffectLayout.PAGE_INDICATOR_Y - 8 * .0008F > WatchEffectLayout.DISPLAY_BOTTOM,
                "Page indicator crosses the bottom watch edge");
        for (int count = 0; count <= 64; count++) {
            int pages = WatchEffectLayout.pages(count);
            boolean[] seen = new boolean[count];
            for (int page = 0; page < pages; page++) {
                int first = WatchEffectLayout.first(count, (long) page * WatchEffectLayout.PAGE_TICKS);
                require(count == 0 || first < count, "An overflow page is empty");
                for (int index = first; index < Math.min(first + WatchEffectLayout.CAPACITY, count); index++) {
                    require(!seen[index], "Effect repeated on multiple pages");
                    seen[index] = true;
                }
                require(WatchEffectLayout.first(count, (long) (page + 1) * WatchEffectLayout.PAGE_TICKS - 1) == first,
                        "Effect page changes before its full reading interval");
            }
            for (boolean visible : seen) require(visible, "An active effect never reaches the display");
            require(WatchEffectLayout.first(count, (long) pages * WatchEffectLayout.PAGE_TICKS) == 0,
                    "Overflow display does not return to the first page");
        }
    }

    /** The watch strips are the only health and hunger readout; keep the ratios and thresholds honest. */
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

        WatchVitals clean = WatchVitals.of(20F, 20F, 0F, 20, 0);
        near(clean.toxicity(), 0F, "Zero toxicity must read zero");
        require(clean.bloodPhHundredths() == 740 && clean.bloodPhText().equals("7.40"),
                "Zero toxicity must read normal blood pH 7.40");
        require(clean.toxicityColor() == WatchVitals.TOXICITY_EMPTY_COLOR
                && clean.phValueColor() == WatchVitals.PH_NORMAL_VALUE_COLOR,
                "Zero toxicity must use the muted clean colours");
        WatchVitals safeTox = WatchVitals.of(20F, 20F, 0F, 20, 199);
        near(safeTox.toxicity(), .199F, "Toxicity must scale against the 0..1000 range");
        require(safeTox.bloodPhHundredths() == 729 && safeTox.bloodPhText().equals("7.29"),
                "Toxicity just below 200 must stay above pH 7.28");
        require(safeTox.toxicityColor() == WatchVitals.TOXICITY_SAFE_COLOR,
                "Toxicity below 200 must stay green");
        WatchVitals warnTox = WatchVitals.of(20F, 20F, 0F, 20, 200);
        require(warnTox.bloodPhHundredths() == 728 && warnTox.bloodPhText().equals("7.28"),
                "Toxicity at 200 must read exactly pH 7.28");
        require(warnTox.toxicityColor() == WatchVitals.TOXICITY_WARNING_COLOR,
                "Toxicity at 200 must switch to the healing-slowdown warning colour");
        WatchVitals preDamageTox = WatchVitals.of(20F, 20F, 0F, 20, 499);
        require(preDamageTox.bloodPhHundredths() == 711 && preDamageTox.bloodPhText().equals("7.11"),
                "Toxicity just under 500 must stay above pH 7.10");
        require(preDamageTox.toxicityColor() == WatchVitals.TOXICITY_WARNING_COLOR,
                "Toxicity just under 500 must stay in the warning zone");
        WatchVitals dangerTox = WatchVitals.of(20F, 20F, 0F, 20, 500);
        near(dangerTox.toxicity(), .5F, "Damage threshold sits halfway across the scale");
        require(dangerTox.bloodPhHundredths() == 710 && dangerTox.bloodPhText().equals("7.10"),
                "Toxicity at 500 must read exactly pH 7.10");
        require(dangerTox.toxicityColor() == WatchVitals.TOXICITY_CRITICAL_COLOR,
                "Toxicity at 500 must turn critical red");
        WatchVitals clampedTox = WatchVitals.of(20F, 20F, 0F, 20, 1500);
        near(clampedTox.toxicity(), 1F, "Excess toxicity must clamp to max");
        require(clampedTox.bloodPhHundredths() == 680 && clampedTox.bloodPhText().equals("6.80"),
                "Max toxicity must clamp at pH 6.80");
        require(clampedTox.toxicityColor() == WatchVitals.TOXICITY_CRITICAL_COLOR,
                "Max toxicity must remain critical");
        WatchVitals negTox = WatchVitals.of(20F, 20F, 0F, 20, -40);
        near(negTox.toxicity(), 0F, "Negative toxicity must clamp to zero");
        require(negTox.bloodPhHundredths() == 740 && negTox.bloodPhText().equals("7.40"),
                "Negative toxicity must clamp to pH 7.40");
        require(negTox.toxicityColor() == WatchVitals.TOXICITY_EMPTY_COLOR,
                "Negative toxicity must read clean");

        smoothIcon("health");
        smoothIcon("hunger");
        smoothIcon("toxicity");
    }

    /** The shipped mask must retain smooth alpha and padding for filtered world rendering. */
    private static void smoothIcon(String name) {
        String path = "/assets/raidpack/textures/gui/vitals/" + name + ".png";
        try (var stream = WatchInspectionTest.class.getResourceAsStream(path)) {
            require(stream != null, "Missing watch icon: " + path);
            var image = javax.imageio.ImageIO.read(stream);
            require(image != null && image.getWidth() == 128 && image.getHeight() == 128,
                    "Watch icons must ship at 128x128");
            int opaque = 0;
            int smooth = 0;
            for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) {
                int alpha = image.getRGB(x, y) >>> 24;
                if (alpha == 255) opaque++;
                if (alpha > 0 && alpha < 255) smooth++;
                if (x == 0 || y == 0 || x == 127 || y == 127)
                    require(alpha == 0, "Filtered icon needs a transparent margin");
            }
            require(opaque > 1000 && smooth > 100, "Icon must have a visible silhouette and antialiased edges");
            try (var metadata = WatchInspectionTest.class.getResourceAsStream(path + ".mcmeta")) {
                require(metadata != null, "Icon needs filtering metadata");
                var json = com.google.gson.JsonParser.parseString(new String(metadata.readAllBytes(),
                        java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("texture");
                require(json.get("blur").getAsBoolean() && json.get("clamp").getAsBoolean(),
                        "World icon must use linear filtering and clamped edges");
            }
        } catch (java.io.IOException exception) {
            throw new AssertionError("Cannot read watch icon " + path, exception);
        }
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

    /**
     * The raised arm is drawn from the stack that {@code GameRenderer.renderItemInHand} has already
     * loaded with its damage tilt and walking sway, and {@code ItemInHandRenderer} then adds the
     * camera turn lag on top. All of those are view-space transforms, so on an arm about .72 blocks
     * from the eye they moved it visibly while the world behind it barely shifted: the watch face
     * swam while the player tried to read it. The raised arm must therefore reach the renderer on a
     * camera-anchored base, while the lowered native hand keeps the inherited stack untouched.
     */
    private static void raisedArmIsCameraAnchored() {
        Matrix4f[] inherited = {
                new Matrix4f(),
                new Matrix4f().translate(.05F, -.1F, 0).rotateZ(.052F).rotateX(.087F),
                new Matrix4f().rotateZ(14F * (float) Math.PI / 180F).rotateY(.08F),
                new Matrix4f().rotateX(.01F).rotateY(-.02F)
        };
        for (int index = 1; index < inherited.length; index++) {
            require(!inherited[index].equals(inherited[0], .001F),
                    "An inherited first-person layer must really move the hand, or this check proves nothing");
        }
        for (float lift : new float[]{0, .25F, .5F, .75F, 1}) {
            for (boolean slim : new boolean[]{false, true}) {
                // Same lift and model: only the inherited first-person layer may differ,
                // so the two stacks must come out bit-for-bit identical.
                Matrix4f anchored = vignette(inherited[0], lift, slim);
                for (int index = 1; index < inherited.length; index++) {
                    require(vignette(inherited[index], lift, slim).equals(anchored),
                            "Walking sway, damage tilt and camera turn lag must not move the raised watch arm");
                }
            }
        }
        // The settled hold is a pure function of the lift: it has no time-dependent offset.
        // Any idle sway would move the thin emissive strokes by a fraction of a pixel and
        // make their anti-aliased borders crawl.
        Matrix4f steady = vignette(inherited[0], 1, false);
        // Hand-computed settle: roll -12, yaw 180, pitch 4 degrees applied as Rz*Ry*Rx to the arm's axes.
        require(steady.transformDirection(new Vector3f(1, 0, 0)).equals(new Vector3f(-.978148F, .207912F, 0), .0002F)
                        && steady.transformDirection(new Vector3f(0, 1, 0)).equals(new Vector3f(.207405F, .975765F, -.069757F), .0002F)
                        && steady.transformDirection(new Vector3f(0, 0, 1)).equals(new Vector3f(-.014503F, -.068232F, -.997564F), .0002F),
                "A settled inspect must hold the watch arm at its readable -12/180/4 wrist pose");
    }

    /**
     * First-person Model draws the whole player body and only hides its duplicated arms while a
     * scene registers hand ownership, so the watch scene must claim the hands through that seam.
     * Without it the player model's bare left arm appeared beside the raised watch arm.
     */
    private static void firstPersonModelPolicy() {
        require(!FirstPersonItemUseBridge.sceneOwnsHands(null),
                "No scene may claim the first-person hands before client setup registers one");
        FirstPersonItemUseBridge.registerScene(entity -> true);
        require(FirstPersonItemUseBridge.sceneOwnsHands(null),
                "A registered scene must hide the first-person model's duplicate arms and held items");
        FirstPersonItemUseBridge.registerScene(entity -> false);
        require(FirstPersonItemUseBridge.sceneOwnsHands(null),
                "One claiming scene must be enough even when another registered scene declines");
    }

    /** Run the raised vignette over one first-person hand stack that already carries an inherited layer. */
    private static Matrix4f vignette(Matrix4f inherited, float lift, boolean slim) {
        PoseStack pose = new PoseStack();
        pose.last().pose().set(inherited);
        pose.last().normal().rotateX(.3F);
        WatchArmScene.apply(pose, lift, slim);
        Matrix4f composed = new Matrix4f(pose.last().pose());
        for (Vector3f axis : List.of(new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, 1))) {
            require(axis.mul(pose.last().normal(), new Vector3f()).equals(composed.transformDirection(new Vector3f(axis)), .0000001F),
                    "The raised arm's normals must follow its own pose instead of the inherited sway");
        }
        return composed;
    }

    private static void near(float actual, float expected, String message) {
        require(Math.abs(actual - expected) < .000001F, message);
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
