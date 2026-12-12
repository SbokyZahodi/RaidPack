package com.raidpack.client;

import com.raidpack.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** First-person physical camera feel for internal contamination and cough/groan spasms. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class ContaminationCameraClient {
    private static final ContaminationCameraModel MODEL = new ContaminationCameraModel();
    private static ClientLevel ownerLevel;
    private static LocalPlayer ownerPlayer;

    private ContaminationCameraClient() { }

    static void triggerSymptom(boolean cough, float severity) {
        MODEL.triggerSymptom(cough, severity);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != ownerLevel || mc.player != ownerPlayer) {
            MODEL.reset();
            ownerLevel = mc.level;
            ownerPlayer = mc.player;
        }
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null || !player.isAlive()
                || player.isCreative() || player.isSpectator()) {
            MODEL.reset();
            return;
        }
        if (mc.isPaused()) return;
        RaidHudClient.Snapshot snapshot = RaidHudClient.snapshot();
        MODEL.tick(snapshot.bio(), snapshot.thermal(), snapshot.radiation(),
                snapshot.psi(), snapshot.toxicity());
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null || mc.isPaused()
                || !player.isAlive() || player.isCreative() || player.isSpectator()
                || !mc.options.getCameraType().isFirstPerson()
                || !(event.getCamera().getEntity() instanceof LocalPlayer)) {
            return;
        }
        float scale = mc.options.screenEffectScale().get().floatValue();
        if (scale <= 0.001F) return;
        ContaminationCameraModel.Offsets offsets = MODEL.sample((float) event.getPartialTick());
        if (!offsets.present()) return;
        event.setPitch(event.getPitch() + offsets.pitch() * scale);
        event.setYaw(event.getYaw() + offsets.yaw() * scale);
        event.setRoll(event.getRoll() + offsets.roll() * scale);
    }

    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null || mc.isPaused()
                || !event.usedConfiguredFov()
                || !player.isAlive() || player.isCreative() || player.isSpectator()
                || !mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        float scale = mc.options.screenEffectScale().get().floatValue();
        if (scale <= 0.001F) return;
        ContaminationCameraModel.Offsets offsets = MODEL.sample((float) event.getPartialTick());
        if (Math.abs(offsets.fovDelta()) <= 0.0005F) return;
        // Scale down FOV tightening when zoomed into optics/scopes so aiming stays rock steady.
        double zoomScale = Math.max(0.15D, Math.min(1.0D, event.getFOV() / 70.0D));
        event.setFOV(event.getFOV() + offsets.fovDelta() * scale * zoomScale);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        MODEL.reset();
        ownerLevel = null;
        ownerPlayer = null;
    }
}
