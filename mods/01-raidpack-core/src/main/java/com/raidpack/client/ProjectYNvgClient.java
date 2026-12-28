package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.client.hudshader.HudShaderSystem;
import com.raidpack.compat.oculus.OculusHeadlampUniforms;
import com.raidpack.inventory.HeadlampProfile;
import com.raidpack.inventory.NvgProfile;
import com.raidpack.inventory.ProjectYNvgStorage;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.SyncNvgPacket;
import com.raidpack.network.ToggleNvgPacket;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LightLayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

/** Client mirror and keybind handler for the detached NVG equipment slot. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ProjectYNvgClient {
    public static final KeyMapping TOGGLE_KEY = new KeyMapping(
            "key.raidpack.toggle_nvg",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_H,
            "key.categories.raidpack");

    private static ItemStack nvg = ItemStack.EMPTY;
    private static boolean enabled;
    private static float nvgAmbientLift = -1.0F;
    private static float warmup;
    private static float warmupPrev;

    private ProjectYNvgClient() {
    }

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_KEY);
    }

    public static void acceptSync(SyncNvgPacket packet) {
        boolean wasActive = isActive();
        nvg = packet.nvg().copy();
        enabled = !nvg.isEmpty() && packet.enabled();
        if (!isActive()) {
            warmup = 0.0F;
            warmupPrev = 0.0F;
        } else if (!wasActive) {
            warmup = 0.12F;
            warmupPrev = 0.0F;
        }
    }

    public static ItemStack getNvg() {
        return nvg;
    }

    /** True only when night-vision goggles (not a headlamp) are equipped and turned on. */
    public static boolean isActive() {
        return ProjectYNvgStorage.isNvg(nvg) && enabled;
    }

    /** True when a wearable headlamp is equipped in the head device slot and turned on. */
    public static boolean isHeadlampActive() {
        return ProjectYNvgStorage.isHeadlamp(nvg) && enabled;
    }

    public static NvgProfile activeProfile() {
        return isActive() ? ProjectYNvgStorage.profileOf(nvg) : null;
    }

    public static HeadlampProfile activeHeadlampProfile() {
        return isHeadlampActive() ? ProjectYNvgStorage.headlampProfileOf(nvg) : null;
    }

    /**
     * Active 3D optical emitter for the head device slot: the visible beam of an
     * equipped headlamp, or the invisible wide IR illuminator while first-person
     * NVG optics are actively rendering.
     */
    public static HeadlampProfile activeHeadEmitterProfile(Minecraft mc) {
        HeadlampProfile headlamp = activeHeadlampProfile();
        if (headlamp != null) {
            return headlamp;
        }
        if (mc != null && isActive() && HudShaderSystem.canRenderNvg(mc)) {
            NvgProfile profile = activeProfile();
            return profile != null ? profile.irIlluminator() : null;
        }
        return null;
    }

    /** True when the active head emitter is an NVG IR illuminator (only visible through NVG optics). */
    public static boolean isActiveEmitterNvgIr(Minecraft mc) {
        return activeHeadlampProfile() == null && activeHeadEmitterProfile(mc) != null;
    }

    /** Caps vanilla lightmap/shader night vision to the profile's low-light ambient lift. */
    public static float filterNightVision(float strength, LivingEntity entity) {
        Minecraft mc = Minecraft.getInstance();
        if (entity != mc.player || !isActive()) {
            return strength;
        }
        if (!HudShaderSystem.canRenderNvg(mc)) {
            return 0.0F;
        }
        return Math.min(strength, resolveAmbientLift(mc));
    }

    /** Refresh even between client ticks when a screen starts or stops showing the optics. */
    public static boolean lightmapNeedsRefresh() {
        Minecraft mc = Minecraft.getInstance();
        float targetLift = (isActive() && HudShaderSystem.canRenderNvg(mc)) ? resolveAmbientLift(mc) : 0.0F;
        boolean changed = Math.abs(targetLift - nvgAmbientLift) > 0.005F;
        if (changed) {
            nvgAmbientLift = targetLift;
        }
        return changed;
    }

    private static float resolveAmbientLift(Minecraft mc) {
        NvgProfile profile = activeProfile();
        if (profile == null) {
            return 0.0F;
        }
        float baseLift = Mth.clamp(profile.ambientLift(), 0.0F, 1.0F);
        // Native Oculus shaderpacks apply per-pixel open-sky starlight amplification, so keep
        // the global nightVision floor low there; without shaders, lift outdoor night sky locally.
        if (OculusHeadlampUniforms.isNativeShaderConsuming() || mc.level == null || mc.player == null) {
            return baseLift;
        }
        BlockPos eyePos = BlockPos.containing(mc.player.getEyePosition());
        if (mc.level.isOutsideBuildHeight(eyePos) || !mc.level.hasChunkAt(eyePos)) {
            return baseLift;
        }
        float sky = mc.level.getBrightness(LightLayer.SKY, eyePos) / 15.0F;
        float night = Mth.clamp((mc.level.getSkyDarken() - 3.0F) / 7.0F, 0.0F, 1.0F);
        float outdoorNight = Mth.clamp((sky - 0.15F) / 0.70F, 0.0F, 1.0F) * night;
        return Mth.lerp(outdoorNight, baseLift, Math.max(baseLift, 0.42F));
    }

    public static float warmup(float partialTick) {
        return Mth.lerp(Mth.clamp(partialTick, 0.0F, 1.0F), warmupPrev, warmup);
    }

    public static String toggleKeyLabel() {
        String label = TOGGLE_KEY.getTranslatedKeyMessage().getString();
        return label == null || label.isBlank() ? "H" : label.toUpperCase(Locale.ROOT);
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
    public static final class Input {
        private Input() {
        }

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null) {
                reset();
                return;
            }
            if (!mc.isPaused()) {
                warmupPrev = warmup;
                if (isActive()) {
                    warmup = Math.min(1.0F, warmup + 0.18F);
                } else {
                    warmup = 0.0F;
                }
            }
            while (TOGGLE_KEY.consumeClick()) {
                if (mc.screen == null && !nvg.isEmpty()) {
                    ModNetworking.sendToServer(new ToggleNvgPacket());
                }
            }
        }

        @SubscribeEvent
        public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
            reset();
        }

        @SubscribeEvent
        public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
            reset();
        }

        private static void reset() {
            nvg = ItemStack.EMPTY;
            enabled = false;
            nvgAmbientLift = -1.0F;
            warmup = 0.0F;
            warmupPrev = 0.0F;
        }
    }
}
