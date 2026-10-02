package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.combat.CombatImpact;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * One-shot directional camera punch for combat hits. This is an impulse, not
 * the lingering rumble used by blowouts and anomalies.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class CombatShakeClient {
    private static final float DECAY = 0.68F;
    private static float yaw;
    private static float pitch;
    private static float roll;
    private static float fov;
    private static float prevYaw;
    private static float prevPitch;
    private static float prevRoll;
    private static float prevFov;

    private CombatShakeClient() {
    }

    public static void addPunch(CombatImpact.Punch punch) {
        if (punch == null || punch.trauma() <= 0.0F) {
            return;
        }
        yaw = CombatImpact.addPunch(yaw, punch.yaw());
        pitch = CombatImpact.addPunch(pitch, punch.pitch());
        roll = CombatImpact.addPunch(roll, punch.roll());
        fov = CombatImpact.addPunch(fov, punch.trauma());
        CombatOverlay.addHit(punch.trauma());
    }

    public static void reset() {
        yaw = 0.0F;
        pitch = 0.0F;
        roll = 0.0F;
        fov = 0.0F;
        prevYaw = 0.0F;
        prevPitch = 0.0F;
        prevRoll = 0.0F;
        prevFov = 0.0F;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.isPaused()) {
            reset();
            return;
        }
        prevYaw = yaw;
        prevPitch = pitch;
        prevRoll = roll;
        prevFov = fov;
        yaw *= DECAY;
        pitch *= DECAY;
        roll *= DECAY;
        fov *= DECAY;
        if (Math.abs(yaw) < 0.002F) {
            yaw = 0.0F;
        }
        if (Math.abs(pitch) < 0.002F) {
            pitch = 0.0F;
        }
        if (Math.abs(roll) < 0.002F) {
            roll = 0.0F;
        }
        if (fov < 0.002F) {
            fov = 0.0F;
        }
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        float frameYaw = (float) Mth.lerp(event.getPartialTick(), prevYaw, yaw);
        float framePitch = (float) Mth.lerp(event.getPartialTick(), prevPitch, pitch);
        float frameRoll = (float) Mth.lerp(event.getPartialTick(), prevRoll, roll);
        if (Math.abs(frameYaw) + Math.abs(framePitch) + Math.abs(frameRoll) < 0.001F) {
            return;
        }
        event.setYaw(event.getYaw() + frameYaw * CombatImpact.YAW_KICK);
        event.setPitch(event.getPitch() + framePitch * CombatImpact.PITCH_KICK);
        event.setRoll(event.getRoll() + frameRoll * CombatImpact.ROLL_KICK);
    }

    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        float frameFov = (float) Mth.lerp(event.getPartialTick(), prevFov, fov);
        if (frameFov <= 0.001F) {
            return;
        }
        event.setFOV(event.getFOV() + frameFov * CombatImpact.FOV_KICK);
    }
}
