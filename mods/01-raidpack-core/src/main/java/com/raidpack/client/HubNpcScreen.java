package com.raidpack.client;

import com.raidpack.hub.FactionHubs;
import com.raidpack.network.HubNpcActionPacket;
import com.raidpack.network.HubNpcStatePacket;
import com.raidpack.network.ModNetworking;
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

    public int entityId() { return state.entity(); }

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
        FieldInventoryTheme.drawBackdrop(g, width, height);
        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale(scale, scale, 1);
        var ui = new ExtendedGuiGraphics(g);
        FieldInventoryTheme.panel(g, ui, 240, 140, 720, 400);
        g.drawString(font, station.name(), 264, 164, FieldInventoryTheme.TEXT, false);
        g.drawString(font, Component.translatable("hub.raidpack.role." + station.role()),
                264, 186, FieldInventoryTheme.ACCENT, false);
        g.drawWordWrap(font, Component.translatable("hub.raidpack.service." + station.role()),
                264, 212, 420, FieldInventoryTheme.MUTED);
        g.drawString(font, Component.translatable("hub.raidpack.balance",
                NotificationPresentation.groupedNumber(state.roubles())),
                264, 276, FieldInventoryTheme.MUTED, false);
        if (!state.message().isEmpty()) {
            g.drawWordWrap(font, Component.translatable(state.message()), 264, 298, 432, GlassTheme.DANGER);
        }
        Component label = actionLabel(station.role());
        button(g, ui, 264, 330, 696, 364, label, state.canAct(), x, y);
        g.flush();
        g.pose().popPose();
    }

    private Component actionLabel(String role) {
        if ("medic".equals(role)) {
            return Component.translatable("hub.raidpack.heal");
        }
        if (state.serviceCost() > 0) {
            return Component.translatable("hub.raidpack.repair_cost",
                    NotificationPresentation.groupedNumber(state.serviceCost()));
        }
        return Component.translatable("hub.raidpack.repair_no_armor");
    }

    private static boolean isService(String role) {
        return "medic".equals(role) || "technician".equals(role);
    }

    private void button(GuiGraphics g, ExtendedGuiGraphics ui, int left, int top, int right, int bottom,
                        Component label, boolean enabled, double mx, double my) {
        boolean hovered = enabled && mx >= left && mx < right && my >= top && my < bottom;
        FieldInventoryTheme.control(ui, left, top, right, bottom, false, hovered, enabled);
        int textColor = !enabled ? FieldInventoryTheme.DIM
                : hovered ? FieldInventoryTheme.ACCENT_BRIGHT : FieldInventoryTheme.ACCENT;
        g.drawString(font, label, (left + right - font.width(label)) / 2, top + 12, textColor, false);
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0 || System.currentTimeMillis() < pendingUntil || !state.canAct()) return true;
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
