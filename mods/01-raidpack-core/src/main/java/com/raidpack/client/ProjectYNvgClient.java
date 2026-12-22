package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.client.hudshader.HudShaderSystem;
import com.raidpack.inventory.HeadlampProfile;
import com.raidpack.inventory.NvgProfile;
import com.raidpack.inventory.ProjectYNvgStorage;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.SyncNvgPacket;
import com.raidpack.network.ToggleNvgPacket;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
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
    private static boolean nvgLighting;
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

    /** Keeps the vanilla lightmap and shader-pack night vision uniform in step with the optics. */
    public static float filterNightVision(float strength, LivingEntity entity) {
        Minecraft mc = Minecraft.getInstance();
        return entity == mc.player && isActive() && !HudShaderSystem.canRenderNvg(mc) ? 0.0F : strength;
    }

    /** Refresh even between client ticks when a screen starts or stops showing the optics. */
    public static boolean lightmapNeedsRefresh() {
        boolean lighting = isActive() && HudShaderSystem.canRenderNvg(Minecraft.getInstance());
        boolean changed = lighting != nvgLighting;
        nvgLighting = lighting;
        return changed;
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
            warmup = 0.0F;
            warmupPrev = 0.0F;
        }
    }
}
