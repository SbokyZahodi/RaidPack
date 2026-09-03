package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * The Project Y field HUD. All panels are drawn through Modern UI's rounded
 * geometry (ExtendedGuiGraphics) so the in-game interface matches the Modern
 * UI-styled inventory screen. The vanilla bottom HUD (hotbar, hearts, food,
 * armor, air, experience bar and selected-item name) is suppressed; the
 * vitals panel and the weapon slot panel replace it.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class StalkerHud {
    /** The in-game GUI scale can be large; keep this overlay deliberately compact. */
    private static final float HUD_SCALE = 0.55F;
    /** The raid state is useful both in the field and while standing at base. */
    private static final boolean SHOW_RAID_PANEL = true;

    /** Vanilla overlays that the Project Y HUD replaces. */
    private static final ResourceLocation[] HIDDEN_VANILLA_OVERLAYS = {
            VanillaGuiOverlay.HOTBAR.id(),
            VanillaGuiOverlay.EXPERIENCE_BAR.id(),
            VanillaGuiOverlay.PLAYER_HEALTH.id(),
            VanillaGuiOverlay.FOOD_LEVEL.id(),
            VanillaGuiOverlay.ARMOR_LEVEL.id(),
            VanillaGuiOverlay.AIR_LEVEL.id(),
            VanillaGuiOverlay.ITEM_NAME.id(),
    };

    // Palette mirrors the Modern UI inventory screen so HUD and menus read
    // as one interface.
    private static final int ACCENT = 0xFFFFB347;
    private static final int ACCENT_SOFT = 0xFF8E6B3D;
    private static final int ACCENT_GLOW = 0x553D3020;
    private static final int TEXT = 0xFFF1EEE5;
    private static final int MUTED = 0xFFA7B0AC;
    private static final int DIM = 0xFF68736F;
    private static final int PANEL = 0xB4141A1D;
    private static final int CELL = 0xB421282A;
    private static final int CELL_ACTIVE = 0xB4313C3C;
    private static final int BAR_BACKGROUND = 0x6C0D1214;
    private static final int HEALTH = 0xFFB96852;
    private static final int HUNGER = 0xFFB8954E;
    private static final int ARMOR = 0xFF728C92;
    private static final int AIR = 0xFF5A8DB8;
    private static final int NOTIFICATION = 0xFFFFB347;
    private static final int NOTIFICATION_HEIGHT = 36;
    private static final int NOTIFICATION_GAP = 7;
    private static final int NOTIFICATION_BOTTOM_GAP = 7;
    private static final int RAID_ACTIVE = 0xFFFFB347;
    private static final int RAID_SAFE = 0xFF65C178;
    private static final int RAID_CHANNEL = 0xFF69D6A1;
    private static final ResourceLocation GUI_ICONS = new ResourceLocation("minecraft", "textures/gui/icons.png");

    private StalkerHud() {
    }

    @SubscribeEvent
    public static void registerOverlay(RegisterGuiOverlaysEvent event) {
        event.registerAbove(VanillaGuiOverlay.HOTBAR.id(), "project_y_stalker_hud", StalkerHud::render);
    }

    private static void render(ForgeGui forgeGui, GuiGraphics graphics, float partialTick, int width, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (player == null || minecraft.options.hideGui || minecraft.screen != null) {
            return;
        }

        Font font = minecraft.font;
        graphics.pose().pushPose();
        graphics.pose().scale(HUD_SCALE, HUD_SCALE, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            int scaledWidth = Math.round(width / HUD_SCALE);
            int scaledHeight = Math.round(height / HUD_SCALE);
            if (SHOW_RAID_PANEL) {
                drawRaidPanel(graphics, modern, font, scaledWidth);
            }
            int vitalsTop = getVitalsTop(player, scaledHeight);
            drawTaskNotifications(graphics, modern, font, scaledWidth, vitalsTop);
            int vitalsRight = drawVitalsPanel(graphics, modern, font, player, scaledHeight);
            drawWeaponPanel(graphics, modern, font, player, vitalsRight, scaledHeight);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void drawRaidPanel(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font, int screenWidth) {
        RaidHudClient.Snapshot raid = RaidHudClient.snapshot();
        int left = 8;
        int top = 8;
        int right = Math.min(left + 248, screenWidth - 8);
        int bottom = top + 58;
        int statusColor = raid.active()
                ? (raid.channelExit().isBlank() ? RAID_ACTIVE : RAID_CHANNEL)
                : RAID_SAFE;
        String status = raid.active()
                ? (raid.channelExit().isBlank() ? "IN RAID" : "EXTRACTING")
                : "SAFE ZONE";
        String time = raid.active() ? formatRaidTime(raid.remainingSeconds()) : "READY";
        String exit = raid.active()
                ? (raid.channelExit().isBlank()
                ? "NORTH / WEST"
                : raid.channelExit().toUpperCase(java.util.Locale.ROOT)
                        + " " + formatRaidTime(raid.channelRemainingSeconds()))
                : "BASE";

        drawPanel(modern, left, top, right, bottom);
        modern.setColor(statusColor);
        modern.fillRoundRect(left + 8, top + 7, left + 13, top + 12, 2.0F);
        drawText(graphics, font, "PROJECT Y // RAID", left + 18, top + 6, ACCENT);
        drawTextRight(graphics, font, "AGROPROM", right - 8, top + 6, MUTED);
        graphics.fill(left + 8, top + 16, right - 8, top + 17, ACCENT_SOFT);
        drawText(graphics, font, "STATUS", left + 8, top + 23, MUTED);
        drawText(graphics, font, status, left + 58, top + 23, statusColor);
        drawText(graphics, font, "TIME", left + 8, top + 38, MUTED);
        drawText(graphics, font, time, left + 58, top + 38, TEXT);
        drawText(graphics, font, "EXIT", left + 132, top + 38, MUTED);
        drawText(graphics, font, exit, left + 166, top + 38, statusColor);

        if (raid.active() && !raid.channelExit().isBlank()) {
            int barLeft = left + 132;
            int barRight = right - 8;
            int barTop = top + 52;
            graphics.fill(barLeft, barTop, barRight, barTop + 4, BAR_BACKGROUND);
            float ratio = raid.channelRemainingSeconds() / 8.0F;
            int filledRight = barLeft + Math.round((barRight - barLeft) * clamp(ratio));
            if (filledRight > barLeft) {
                graphics.fill(barLeft, barTop, filledRight, barTop + 4, RAID_CHANNEL);
            }
        }
    }

    /** Returns the panel's right edge so the weapon panel can sit beside it. */
    private static int drawVitalsPanel(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                       Player player, int screenHeight) {
        int left = 8;
        int bottom = screenHeight - 10;
        int right = left + 151;
        boolean showAir = player.getAirSupply() < player.getMaxAirSupply();
        int top = getVitalsTop(player, screenHeight);

        drawPanel(modern, left, top, right, bottom);

        int health = percent(player.getHealth(), player.getMaxHealth());
        int hunger = player.getFoodData().getFoodLevel() * 5;
        int armor = Math.min(100, Math.round(player.getArmorValue() * 5.0f));
        drawBar(graphics, font, health, health / 100.0f, HEALTH, 16, 0, left + 8, top + 9, right - 8);
        drawBar(graphics, font, hunger, hunger / 100.0f, HUNGER, 16, 27, left + 8, top + 23, right - 8);
        drawBar(graphics, font, armor, armor / 100.0f, ARMOR, 34, 9, left + 8, top + 37, right - 8);
        if (showAir) {
            float airRatio = player.getAirSupply() / (float) player.getMaxAirSupply();
            drawBar(graphics, font, Math.round(airRatio * 100.0f), airRatio, AIR, 16, 18,
                    left + 8, top + 51, right - 8);
        }
        return right;
    }

    private static int getVitalsTop(Player player, int screenHeight) {
        // A fourth row appears only while the player is losing air, since the
        // vanilla bubbles are suppressed with the rest of the bottom HUD.
        boolean showAir = player.getAirSupply() < player.getMaxAirSupply();
        int bottom = screenHeight - 10;
        return bottom - (showAir ? 69 : 55);
    }

    /**
     * Stalker-style task feedback, anchored immediately above the health panel.
     * New cards stay at the bottom of the stack, pushing older cards upwards.
     * It uses the same Modern UI geometry as the rest of the field HUD.
     */
    private static void drawTaskNotifications(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                               Font font, int screenWidth, int vitalsTop) {
        List<TaskNotificationClient.DisplayedNotification> notifications =
                TaskNotificationClient.notifications();
        int stackBottom = vitalsTop - NOTIFICATION_BOTTOM_GAP;
        for (int index = 0; index < notifications.size(); index++) {
            TaskNotificationClient.DisplayedNotification displayed = notifications.get(index);
            TaskNotificationClient.Notification notification = displayed.notification();
            int stackPosition = notifications.size() - index - 1;
            int bottom = stackBottom - stackPosition * (NOTIFICATION_HEIGHT + NOTIFICATION_GAP);
            drawTaskNotification(graphics, modern, font, screenWidth, notification, displayed.remainingTicks(), bottom);
        }
    }

    private static void drawTaskNotification(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                              Font font, int screenWidth,
                                              TaskNotificationClient.Notification notification,
                                              int remainingTicks, int bottom) {
        float alpha = notificationAlpha(remainingTicks);
        Component completed = notification.completedLabel();
        Component title = notification.title();
        Component reward = notification.rewardLabel();
        int contentWidth = font.width(title) + font.width(reward) + 38;
        int bannerWidth = Math.max(250, Math.max(font.width(completed) + 30, contentWidth));
        bannerWidth = Math.min(bannerWidth, screenWidth - 16);
        if (bannerWidth <= 0) {
            return;
        }

        int left = 8;
        int right = left + bannerWidth;
        int top = bottom - NOTIFICATION_HEIGHT;
        drawPanel(modern, left, top, right, bottom,
                withAlpha(PANEL, alpha), withAlpha(ACCENT_GLOW, alpha));
        modern.setColor(withAlpha(NOTIFICATION, alpha));
        modern.fillRoundRect(left + 8, top + 8, left + 12, bottom - 8, 2.0F);
        drawText(graphics, font, completed, left + 20, top + 6, withAlpha(ACCENT, alpha));
        drawText(graphics, font, title, left + 20, top + 20, withAlpha(TEXT, alpha));
        drawTextRight(graphics, font, reward, right - 10, top + 20, withAlpha(ACCENT, alpha));
    }

    private static void drawWeaponPanel(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                        Player player, int vitalsRight, int screenHeight) {
        int cell = 26;
        int gap = 5;
        int padding = 8;
        int left = vitalsRight + 8;
        int bottom = screenHeight - 10;
        int top = bottom - (cell + padding * 2);
        int right = left + padding * 2 + cell + gap + cell;

        drawPanel(modern, left, top, right, bottom);

        for (int slot = 0; slot < ProjectYWeaponLoadout.SLOT_COUNT; slot++) {
            int cellLeft = left + padding + slot * (cell + gap);
            int cellTop = top + padding;
            boolean active = WeaponHudClient.isActive(slot);

            // The accent halo behind the cell doubles as the active border.
            if (active) {
                modern.setColor(ACCENT);
                modern.fillRoundRect(cellLeft - 1, cellTop - 1, cellLeft + cell + 1, cellTop + cell + 1, 5.0F);
            }
            modern.setColor(active ? CELL_ACTIVE : CELL);
            modern.fillRoundRect(cellLeft, cellTop, cellLeft + cell, cellTop + cell, 4.0F);
            drawText(graphics, font, String.valueOf(slot + 1), cellLeft + 2, cellTop + 2,
                    active ? ACCENT : DIM);

            ItemStack weapon = WeaponHudClient.displayedWeapon(slot, player);
            if (weapon.isEmpty()) {
                int centerX = cellLeft + cell / 2;
                int centerY = cellTop + cell / 2;
                graphics.fill(centerX - 5, centerY, centerX + 5, centerY + 1, DIM);
                continue;
            }
            int iconX = cellLeft + (cell - 16) / 2;
            int iconY = cellTop + (cell - 16) / 2 + 2;
            graphics.renderItem(weapon, iconX, iconY);
            graphics.renderItemDecorations(font, weapon, iconX, iconY);
        }
    }

    private static void drawBar(GuiGraphics graphics, Font font, int value, float ratio, int color,
                                int iconU, int iconV, int left, int top, int panelRight) {
        // Use the explicit texture-size overload: it keeps the source UVs stable
        // across Forge/Minecraft GUI scale settings and makes the icons visible.
        graphics.blit(GUI_ICONS, left, top - 1, 0, (float) iconU, (float) iconV, 9, 9, 256, 256);

        String valueText = value + "%";
        int valueX = panelRight - font.width(valueText) - 2;
        int barLeft = left + 20;
        int barRight = valueX - 7;
        graphics.fill(barLeft, top + 3, barRight, top + 8, BAR_BACKGROUND);
        int filledRight = barLeft + Math.round((barRight - barLeft) * clamp(ratio));
        if (filledRight > barLeft) {
            graphics.fill(barLeft, top + 3, filledRight, top + 8, color);
        }
        drawText(graphics, font, valueText, valueX, top, TEXT);
    }

    /** Modern UI rounded panel with the inventory screen's accent strip. */
    private static void drawPanel(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        drawPanel(modern, left, top, right, bottom, PANEL, ACCENT_GLOW);
    }

    private static void drawPanel(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                                  int panelColor, int accentColor) {
        modern.setColor(panelColor);
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
        modern.setColor(accentColor);
        modern.fillRoundRect(left + 1, top + 1, right - 1, top + 3, 2.0F);
    }

    private static void drawText(GuiGraphics graphics, Font font, String text, int x, int y, int color) {
        graphics.drawString(font, Component.literal(text), x, y, color, true);
    }

    private static void drawText(GuiGraphics graphics, Font font, Component text,
                                 int x, int y, int color) {
        graphics.drawString(font, text, x, y, color, true);
    }

    private static void drawTextRight(GuiGraphics graphics, Font font, String text,
                                      int right, int y, int color) {
        drawText(graphics, font, text, right - font.width(text), y, color);
    }

    private static void drawTextRight(GuiGraphics graphics, Font font, Component text,
                                      int right, int y, int color) {
        drawText(graphics, font, text, right - font.width(text), y, color);
    }

    private static float notificationAlpha(int remainingTicks) {
        if (remainingTicks >= TaskNotificationClient.DISPLAY_TICKS - TaskNotificationClient.FADE_TICKS) {
            return clamp((TaskNotificationClient.DISPLAY_TICKS - remainingTicks)
                    / (float) TaskNotificationClient.FADE_TICKS);
        }
        if (remainingTicks <= TaskNotificationClient.FADE_TICKS) {
            return clamp(remainingTicks / (float) TaskNotificationClient.FADE_TICKS);
        }
        return 1.0F;
    }

    private static int withAlpha(int color, float alpha) {
        int colorAlpha = (color >>> 24) & 0xFF;
        int blendedAlpha = Math.round(colorAlpha * clamp(alpha));
        return (blendedAlpha << 24) | (color & 0x00FFFFFF);
    }

    private static String formatRaidTime(int totalSeconds) {
        int minutes = Math.max(0, totalSeconds) / 60;
        int seconds = Math.max(0, totalSeconds) % 60;
        return String.format(java.util.Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    private static int percent(float value, float max) {
        if (max <= 0.0f) {
            return 0;
        }
        return Math.round(100.0f * clamp(value / max));
    }

    private static float clamp(float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }

    /**
     * Cancels the vanilla bottom HUD; Project Y draws its own field panels
     * instead. Registered on the Forge bus because overlay rendering fires
     * there.
     */
    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class VanillaHudSuppressor {
        private VanillaHudSuppressor() {
        }

        @SubscribeEvent
        public static void onRenderOverlayPre(RenderGuiOverlayEvent.Pre event) {
            for (ResourceLocation overlay : HIDDEN_VANILLA_OVERLAYS) {
                if (overlay.equals(event.getOverlay().id())) {
                    event.setCanceled(true);
                    return;
                }
            }
        }
    }
}
