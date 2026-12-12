package com.raidpack.client;

import com.raidpack.anomalies.AnomalyType;
import com.raidpack.anomalies.AnomalyWandItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * Quick number-key picker for the single-anomaly wand type.
 *
 * <p>Opened by Shift+LeftClick with the probe in hand. Picking a row runs the
 * existing {@code /raidpack anomaly set} command, so the server stays
 * authoritative and no extra packets are needed.</p>
 */
public final class AnomalyWandScreen extends Screen {
    private static final int BUTTON_WIDTH = 220;
    private static final int BUTTON_HEIGHT = 20;
    private static final int ROW_GAP = 4;
    private static final int TOP_MARGIN = 52;

    private final String currentId;

    public AnomalyWandScreen() {
        super(Component.translatable("g6.anomaly.wand_picker_title"));
        this.currentId = readCurrentId();
    }

    @Override
    protected void init() {
        AnomalyType[] values = AnomalyType.values();
        int left = (width - BUTTON_WIDTH) / 2;
        for (int index = 0; index < values.length; index++) {
            AnomalyType type = values[index];
            int top = TOP_MARGIN + index * (BUTTON_HEIGHT + ROW_GAP);
            addRenderableWidget(Button.builder(label(index, type), button -> choose(type))
                    .bounds(left, top, BUTTON_WIDTH, BUTTON_HEIGHT)
                    .build());
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 20, 0xFFFFB347);
        graphics.drawCenteredString(font, Component.translatable("g6.anomaly.wand_picker_hint"),
                width / 2, 34, 0xFF9EABB0);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        int index = numberIndex(keyCode);
        if (index >= 0 && index < AnomalyType.values().length) {
            choose(AnomalyType.values()[index]);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void choose(AnomalyType type) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.player.connection != null) {
            minecraft.player.connection.sendCommand("raidpack anomaly set " + type.id());
        }
        minecraft.setScreen(null);
    }

    private Component label(int index, AnomalyType type) {
        String marker = type.id().equals(currentId) ? " ▶" : "";
        return Component.translatable("g6.anomaly.wand_picker_row",
                index + 1, type.titleComponent(), trim(type.damage()), marker);
    }

    private static int numberIndex(int keyCode) {
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_7) {
            return keyCode - GLFW.GLFW_KEY_1;
        }
        if (keyCode >= GLFW.GLFW_KEY_KP_1 && keyCode <= GLFW.GLFW_KEY_KP_7) {
            return keyCode - GLFW.GLFW_KEY_KP_1;
        }
        return -1;
    }

    private static String readCurrentId() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return "";
        }
        ItemStack held = minecraft.player.getMainHandItem();
        if (!(held.getItem() instanceof AnomalyWandItem)) {
            held = minecraft.player.getOffhandItem();
        }
        if (!(held.getItem() instanceof AnomalyWandItem)) {
            return "";
        }
        return AnomalyWandItem.getType(held).id();
    }

    private static String trim(float value) {
        return value == Math.floor(value) ? String.valueOf((int) value) : String.valueOf(value);
    }
}
