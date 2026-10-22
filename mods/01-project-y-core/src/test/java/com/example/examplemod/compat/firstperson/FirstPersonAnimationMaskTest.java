package com.example.examplemod.compat.firstperson;

import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.AnimationStack;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.ModifierLayer;
import dev.kosmx.playerAnim.api.layered.modifier.AbstractFadeModifier;
import dev.kosmx.playerAnim.core.util.Ease;
import dev.kosmx.playerAnim.core.util.Vec3f;

import java.util.concurrent.atomic.AtomicBoolean;

/** Exercises the actual PlayerAnimator stack, including TaCZ-style animation replacement. */
public final class FirstPersonAnimationMaskTest {
    private static final class Pose implements IAnimation {
        private final Vec3f value;
        private int ticks;

        private Pose(Vec3f value) { this.value = value; }
        public boolean isActive() { return true; }
        public void setupAnim(float delta) { }
        public void tick() { ticks++; }
        public Vec3f get3DTransform(String part, TransformType type, float delta, Vec3f original) {
            return value;
        }
    }

    public static void main(String[] args) {
        AtomicBoolean bodyPass = new AtomicBoolean();
        Pose pose = new Pose(new Vec3f(2, 3, 4));
        ModifierLayer<IAnimation> layer = new ModifierLayer<>();
        layer.addModifierBefore(new FirstPersonAnimationMask(bodyPass::get));
        layer.setAnimation(pose);
        AnimationStack stack = new AnimationStack();
        stack.addAnimLayer(94, layer);
        Vec3f base = new Vec3f(0, 0, 0);

        require(stack.isActive(), "third-person animation stays active");
        require(stack.get3DTransform("body", TransformType.ROTATION, 0, base) == pose.value,
                "third-person weapon pose is preserved");
        bodyPass.set(true);
        require(!stack.isActive(), "TaCZ stack is inactive during FPM body render");
        for (String part : new String[] {"body", "torso", "leftArm", "rightArm", "leftLeg", "rightLeg"}) {
            for (TransformType type : TransformType.values()) {
                require(layer.get3DTransform(part, type, .5F, base) == base,
                        "masked layer must preserve the underlying pose for " + part + "/" + type);
            }
        }
        // FPM's rendering flag is cleared before client ticks. Tick the actual
        // stack between body passes, rather than simulating a tick inside a render.
        bodyPass.set(false);
        stack.tick();
        require(pose.ticks == 1, "animation timeline still advances between body passes");
        bodyPass.set(true);

        Pose replacement = new Pose(new Vec3f(5, 6, 7));
        layer.replaceAnimationWithFade(AbstractFadeModifier.standardFadeIn(8, Ease.INOUTSINE), replacement);
        require(!stack.isActive(), "replacement fade stays masked in FPM");
        require(layer.get3DTransform("body", TransformType.POSITION, .5F, base) == base,
                "replacement fade must not move the FPM torso");
        for (int i = 0; i < 10; i++) {
            bodyPass.set(false);
            stack.tick();
            bodyPass.set(true);
            require(!stack.isActive(), "each FPM pass stays masked while the fade advances");
        }
        require(replacement.ticks == 10, "replacement continues ticking between body passes");
        require(layer.size() == 1, "mask survives fade cleanup without accumulating modifiers");
        bodyPass.set(false);
        require(stack.isActive(), "switching out of FPM restores animation immediately");
        require(stack.get3DTransform("body", TransformType.ROTATION, 0, base) == replacement.value,
                "third-person uses the current animation, not a stale pose");
        layer.setAnimation(null);
        require(!stack.isActive(), "empty layer stays inactive");
        require(layer.get3DTransform("body", TransformType.ROTATION, 0, base) == base,
                "empty layer preserves base pose");
        System.out.println("First-person animation mask passed: body transforms suppressed, third-person poses and timelines preserved through replacement/fade; no Minecraft started.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
