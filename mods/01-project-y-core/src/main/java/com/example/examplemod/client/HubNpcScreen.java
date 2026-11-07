package com.example.examplemod.client;

import com.example.examplemod.hub.FactionHubs;
import com.example.examplemod.network.HubNpcActionPacket;
import com.example.examplemod.network.HubNpcStatePacket;
import com.example.examplemod.network.ModNetworking;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Compact paid-service window for the two hub workers whose action changes
 * the player's state: the medic and the technician. Every other base worker
 * is ambient and has no dialogue screen.
 */
public final class HubNpcScreen extends Screen {
    private HubNpcStatePacket state;
    private float scale, ox, oy;
    private long pendingUntil;

    private HubNpcScreen(HubNpcStatePacket state) {
        super(Component.literal(""));
        this.state = state;
    }

    public static void accept(HubNpcStatePacket state) {
        var mc = Minecraft.getInstance();
        if (mc.screen instanceof HubNpcScreen screen && screen.state.entity() == state.entity()) {
            screen.state = state;
            screen.pendingUntil = 0;
        } else if (state.opening()) {
            mc.setScreen(new HubNpcScreen(state));
        }
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void tick() {
        var npc = minecraft.level == null ? null : minecraft.level.getEntity(state.entity());
        if (npc == null || minecraft.player == null || !npc.isAlive()
                || minecraft.player.distanceToSqr(npc) > 25) {
            onClose();
        }
    }

    @Override public void render(GuiGraphics g, int mx, int my, float partialTick) {
        var station = FactionHubs.station(state.station());
        if (station == null || !isService(station.role())) return;
        scale = Math.min(width / 960F, height / 540F);
        ox = (width - 960 * scale) / 2;
        oy = (height - 540 * scale) / 2;
        double x = (mx - ox) / scale, y = (my - oy) / scale;
        GlassTheme.drawBackdrop(g, width, height);
        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale(scale, scale, 1);
        var ui = new ExtendedGuiGraphics(g);
        GlassTheme.drawShell(ui, g, 240, 140, 720, 400);
        g.drawString(font, station.name(), 264, 164, GlassTheme.TEXT, false);
        g.drawString(font, Component.translatable("hub.examplemod.role." + station.role()),
                264, 186, GlassTheme.ACCENT, false);
        g.drawWordWrap(font, Component.translatable("hub.examplemod.service." + station.role()),
                264, 212, 420, GlassTheme.MUTED);
        g.drawString(font, Component.translatable("hub.examplemod.balance", state.roubles()),
                264, 276, GlassTheme.MUTED, false);
        if (!state.message().isEmpty()) {
            g.drawString(font, Component.translatable(state.message()), 264, 298, GlassTheme.DANGER, false);
        }
        String key = station.role().equals("medic") ? "hub.examplemod.heal" : "hub.examplemod.repair";
        button(g, ui, 264, 330, 696, 364, key, x, y);
        g.flush();
        g.pose().popPose();
    }

    private static boolean isService(String role) {
        return "medic".equals(role) || "technician".equals(role);
    }

    private void button(GuiGraphics g, ExtendedGuiGraphics ui, int left, int top, int right, int bottom,
                        String key, double mx, double my) {
        ui.setColor(mx >= left && mx < right && my >= top && my < bottom ? 0xE82C3536 : 0xC4182023);
        ui.fillRoundRect(left, top, right, bottom, 4);
        g.drawCenteredString(font, Component.translatable(key), (left + right) / 2, top + 12, GlassTheme.ACCENT);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || System.currentTimeMillis() < pendingUntil) return true;
        double x = (mx - ox) / scale, y = (my - oy) / scale;
        if (x < 264 || x >= 696 || y < 330 || y >= 364) return true;
        var s = FactionHubs.station(state.station());
        int action = s != null && s.role().equals("medic") ? 1
                : s != null && s.role().equals("technician") ? 2 : -1;
        if (action > 0) {
            pendingUntil = System.currentTimeMillis() + 5000;
            ModNetworking.sendToServer(new HubNpcActionPacket(state.entity(), action));
        }
        return true;
    }
}
