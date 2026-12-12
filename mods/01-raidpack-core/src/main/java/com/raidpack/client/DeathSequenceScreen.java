package com.raidpack.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Silent, text-free death screen that replaces the old "YOU DIED" card for
 * non-hardcore deaths. Keeps Minecraft's standard respawn flow, suppresses
 * HUD/minimap clutter, and automatically requests respawn once the death
 * animation reaches full blackout.
 */
public final class DeathSequenceScreen extends DeathScreen {
    private boolean respawnRequested;

    public DeathSequenceScreen(Component cause) {
        super(cause, false);
    }

    @Override
    protected void init() {
        // Do not add any vanilla respawn/title buttons or interactive widgets.
        clearWidgets();
        PlayerDeathClient.ensureStarted();
        if (minecraft != null) {
            GLFW.glfwSetInputMode(minecraft.getWindow().getWindow(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_HIDDEN);
        }
    }

    @Override
    public void removed() {
        super.removed();
        if (minecraft != null) {
            GLFW.glfwSetInputMode(minecraft.getWindow().getWindow(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
        }
    }

    @Override
    public void tick() {
        if (!respawnRequested && PlayerDeathClient.shouldRequestRespawn()) {
            respawnRequested = true;
            PlayerDeathClient.markRespawnRequested();
            if (minecraft != null && minecraft.player != null) {
                minecraft.player.respawn();
            }
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Leave the live 3D death scene untouched; DeathSequenceOverlay draws
        // the scarlet/toxic vignette, closing eyelids, and blackout above everything.
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public void onClose() {
        // Dismissed automatically when the server completes respawn.
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
