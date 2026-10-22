package com.example.examplemod.compat.firstperson;

import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.modifier.AbstractModifier;
import dev.kosmx.playerAnim.core.util.Vec3f;

import java.util.function.BooleanSupplier;

/** Masks a body animation during one render pass while its timeline keeps ticking. */
public final class FirstPersonAnimationMask extends AbstractModifier {
    private final BooleanSupplier masked;

    public FirstPersonAnimationMask(BooleanSupplier masked) {
        this.masked = masked;
    }

    @Override
    public boolean isActive() {
        return !masked.getAsBoolean() && super.isActive();
    }

    @Override
    public Vec3f get3DTransform(String part, TransformType type, float delta, Vec3f original) {
        return masked.getAsBoolean() ? original : super.get3DTransform(part, type, delta, original);
    }
}
