package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.blowout.BlowoutPresentation;
import net.minecraft.world.level.Level;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Blowout trauma camera shake.
 *
 * <p>The world light and sky are graded by {@link BlowoutSkyHandler} before the HUD.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BlowoutOverlay {
    private static float trauma;
    private static float previous;
    private static float pulse;
    private static float previousPulse;

    public static void impulse(float strength) {
        pulse = Math.max(pulse, Mth.clamp(strength, 0.0F, 1.0F));
    }

    public static float pulse(double partialTick) {
        return (float) Mth.lerp(partialTick, previousPulse, pulse);
    }

    /** Pitch, yaw and roll offsets the camera pose receives this frame, in degrees. */
    public record Shudder(float pitch, float yaw, float roll) {
        static final Shudder NONE = new Shudder(0.0F, 0.0F, 0.0F);

        public boolean present() {
            return pitch != 0.0F || yaw != 0.0F || roll != 0.0F;
        }
    }

    /**
     * The exact offsets this handler adds through {@code ComputeCameraAngles}.
     * The world pose receives them, but Forge stores only yaw/pitch into the
     * camera and its up/left/look vectors stay pre-shake, so renderers that
     * rebuild the view from the camera (the stretched blowout sky) must apply
     * this shudder themselves to move with the eye instead of against it.
     */
    public static Shudder shudder(double partialTick) {
        Minecraft mc = Minecraft.getInstance();
        float amount = (float) Mth.lerp(partialTick, previous, trauma);
        float p = pulse(partialTick);
        // Keep sustained rumble weighty and readable even inside shelters (avoid squaring small values away).
        float rumble = amount > 0.0F ? (float) Math.pow(amount, 1.35D) : 0.0F;
        float jolt = p * (0.55F + 0.45F * p);
        if (mc.level == null || rumble + jolt <= 0.001F) {
            return Shudder.NONE;
        }
        double time = mc.level.getGameTime() + partialTick;
        // Low-frequency seismic sway + crisp mid-frequency impact jolt (feels heavy, never buzzy).
        float pitch = rumble * 6.8F * (float) Math.sin(time * 0.54D)
                + jolt * 2.9F * (float) Math.sin(time * 1.48D + 0.3D);
        float yaw = rumble * 4.6F * (float) Math.cos(time * 0.43D)
                + jolt * 2.1F * (float) Math.cos(time * 1.22D);
        float roll = rumble * 8.2F * (float) Math.sin(time * 0.65D + 0.7D)
                + jolt * 3.4F * (float) Math.sin(time * 1.74D + 1.1D);
        return new Shudder(pitch, yaw, roll);
    }

    private BlowoutOverlay() {
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        BlowoutClient.Snapshot snapshot = BlowoutClient.snapshot();
        if (mc.isPaused()) return;
        if (mc.level == null || mc.player == null || !mc.level.dimension().equals(Level.OVERWORLD)) {
            previous = trauma = previousPulse = pulse = 0.0F;
            return;
        }
        previousPulse = pulse;
        pulse *= snapshot.active() ? 0.87F : 0.60F;
        if (!snapshot.active()) {
            previous = trauma;
            trauma = Math.max(0.0F, trauma - 0.05F);
            return;
        }
        float target = BlowoutPresentation.trauma(snapshot.phase(), snapshot.progress(), snapshot.sheltered());
        previous = trauma;
        if (trauma < target) {
            trauma = Math.min(target, trauma + 0.015F);
        } else {
            trauma = Math.max(target, trauma - 0.05F);
        }
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Shudder shudder = shudder(event.getPartialTick());
        if (!shudder.present()) {
            return;
        }
        event.setPitch(event.getPitch() + shudder.pitch());
        event.setYaw(event.getYaw() + shudder.yaw());
        event.setRoll(event.getRoll() + shudder.roll());
    }
}
