package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.Input;
import net.minecraft.util.Mth;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/** Movement while reading the PDA, without enabling general GUI input passthrough. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class PdaMovementInput {
    // GLFW cannot poll by scan code. Remember its keyboard key from ordinary
    // callbacks, then poll that key's current physical state (never a latch).
    private static final Map<Integer, Integer> SCAN_KEYS = new HashMap<>();

    private PdaMovementInput() { }

    @SubscribeEvent
    public static void rememberKey(InputEvent.Key event) {
        if (event.getKey() >= 0 && event.getScanCode() >= 0) {
            SCAN_KEYS.put(event.getScanCode(), event.getKey());
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void updateMovement(MovementInputUpdateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof ProjectYPdaScreen || mc.screen instanceof QuickRadialScreen)
                || mc.player == null || event.getEntity() != mc.player) return;
        Input input = event.getInput();
        boolean active = mc.isWindowActive() && mc.getOverlay() == null
                && !mc.isPaused() && mc.player.isAlive() && !mc.player.isSpectator();
        long window = mc.getWindow().getWindow();
        Options keys = mc.options;
        input.up = active && pressed(keys.keyUp, window);
        input.down = active && pressed(keys.keyDown, window);
        input.left = active && pressed(keys.keyLeft, window);
        input.right = active && pressed(keys.keyRight, window);
        input.jumping = active && pressed(keys.keyJump, window);
        input.shiftKeyDown = active && pressed(keys.keyShift, window);
        input.forwardImpulse = impulse(input.up, input.down);
        input.leftImpulse = impulse(input.left, input.right);
        // Same slowdown as LocalPlayer/KeyboardInput, including Swift Sneak.
        // Later vanilla/mod movement processing still applies normally.
        if (mc.player.isMovingSlowly()) {
            float speed = Mth.clamp(.3F + EnchantmentHelper.getSneakingSpeedBonus(mc.player), 0, 1);
            input.forwardImpulse *= speed;
            input.leftImpulse *= speed;
        }
    }

    static boolean matchesMovementKey(Options keys, int keyCode, int scanCode) {
        return matches(keys.keyUp, keyCode, scanCode) || matches(keys.keyDown, keyCode, scanCode)
                || matches(keys.keyLeft, keyCode, scanCode) || matches(keys.keyRight, keyCode, scanCode)
                || matches(keys.keyJump, keyCode, scanCode) || matches(keys.keyShift, keyCode, scanCode);
    }

    private static boolean matches(KeyMapping mapping, int keyCode, int scanCode) {
        return mapping.getKeyModifier().isActive(KeyConflictContext.IN_GAME)
                && mapping.matches(keyCode, scanCode);
    }

    private static boolean pressed(KeyMapping mapping, long window) {
        if (mapping.isUnbound()
                || !mapping.getKeyModifier().isActive(KeyConflictContext.IN_GAME)) return false;
        InputConstants.Key key = mapping.getKey();
        // Mouse clicks belong to the PDA. They must not also jump/crouch/walk.
        int code = key.getType() == InputConstants.Type.KEYSYM ? key.getValue()
                : key.getType() == InputConstants.Type.SCANCODE
                ? SCAN_KEYS.getOrDefault(key.getValue(), -1) : -1;
        return code >= 0 && InputConstants.isKeyDown(window, code);
    }

    private static float impulse(boolean positive, boolean negative) {
        return positive == negative ? 0 : positive ? 1 : -1;
    }
}
