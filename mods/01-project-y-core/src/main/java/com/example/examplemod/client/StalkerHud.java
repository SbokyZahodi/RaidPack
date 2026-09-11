package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import com.example.examplemod.network.SyncPdaReputationPacket;
import com.example.examplemod.pda.ProjectYPdaCatalog;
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
 * vitals panel and the active-slot bar replace it.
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
    // as one interface. GLASS: dark stalker glass via GlassTheme, amber kept.
    private static final int ACCENT = GlassTheme.ACCENT_HUD;
    private static final int ACCENT_SOFT = GlassTheme.ACCENT_SOFT_HUD;
    private static final int ACCENT_GLOW = GlassTheme.ACCENT_GLOW_HUD;
    private static final int TEXT = GlassTheme.TEXT_HUD;
    private static final int MUTED = GlassTheme.MUTED_HUD;
    private static final int DIM = GlassTheme.DIM_HUD;
    private static final int PANEL = GlassTheme.HUD_PANEL;
    private static final int CELL = GlassTheme.HUD_CELL;
    private static final int CELL_ACTIVE = GlassTheme.HUD_CELL_ACTIVE;
    private static final int BAR_BACKGROUND = GlassTheme.HUD_BAR_BACKGROUND;
    private static final int HEALTH = 0xFFB96852;
    private static final int HUNGER = 0xFFB8954E;
    private static final int ARMOR = 0xFF728C92;
    private static final int AIR = 0xFF5A8DB8;
    private static final int NOTIFICATION = 0xFFFFB347;
    private static final int NOTIFY_MESSAGE = 0xFF7FD0BE;
    private static final int NOTIFY_TASK_RAIL = 0x66B87928;
    private static final int NOTIFY_MESSAGE_RAIL = 0x663E6A5E;
    private static final int NOTIFICATION_HEIGHT = 44;
    private static final int NOTIFICATION_GAP = 7;
    private static final int NOTIFICATION_BOTTOM_GAP = 7;
    private static final int RAID_ACTIVE = 0xFFFFB347;
    private static final int RAID_SAFE = 0xFF65C178;
    private static final int RAID_CHANNEL = 0xFF69D6A1;
    private static final int BIO = 0xFF65C178;
    private static final int THERMAL = 0xFFFF7A45;
    private static final int RADIATION = 0xFFD89F3F;
    private static final int PSI = 0xFFB388FF;
    private static final int INFECTION_ROW_HEIGHT = 24;
    private static final int INFECTION_HEADER_HEIGHT = 22;
    private static final int INFECTION_PANEL_WIDTH = 248;
    /** Values at or above this level pulse to signal critical contamination. */
    private static final int INFECTION_CRITICAL = 70;
    private static final int INFECTION_CRITICAL_COLOR = 0xFFFF5030;
    private static final ResourceLocation GUI_ICONS = new ResourceLocation("minecraft", "textures/gui/icons.png");
    private static final ResourceLocation[] INFECTION_ICONS = {
            new ResourceLocation(ExampleMod.MODID, "textures/gui/infection/bio.png"),
            new ResourceLocation(ExampleMod.MODID, "textures/gui/infection/thermal.png"),
            new ResourceLocation(ExampleMod.MODID, "textures/gui/infection/radiation.png"),
            new ResourceLocation(ExampleMod.MODID, "textures/gui/infection/psi.png")
    };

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
            int infectionTop = 16;
            if (SHOW_RAID_PANEL) {
                infectionTop = drawRaidPanel(graphics, modern, font, scaledWidth) + 8;
            }
            drawInfectionPanel(graphics, modern, font, RaidHudClient.snapshot(), 8, infectionTop, scaledWidth);
            int vitalsTop = getVitalsTop(player, scaledHeight);
            drawTaskNotifications(graphics, modern, font, scaledWidth, vitalsTop);
            int vitalsRight = drawVitalsPanel(graphics, modern, font, player, scaledHeight);
            drawWeaponPanel(graphics, modern, font, player, vitalsRight, scaledHeight);
            drawQuestCheckPanel(graphics, modern, font, player, scaledWidth, scaledHeight);
        } finally {
            graphics.pose().popPose();
        }
    }

    /** Draws the raid panel and returns its bottom edge for panels anchored below it. */
    private static int drawRaidPanel(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font, int screenWidth) {
        RaidHudClient.Snapshot raid = RaidHudClient.snapshot();
        int left = 8;
        int top = 8;
        int right = Math.min(left + 248, screenWidth - 8);
        boolean extracting = raid.active() && !raid.channelExit().isBlank();
        int bottom = top + (extracting ? 66 : 54);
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

        if (extracting) {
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
        return bottom;
    }

    /**
     * Separate contamination panel below the raid panel. Nothing is drawn when
     * the organism is clean; every active channel gets its own row with an
     * icon, a label, a percentage and a severity bar.
     */
    private static void drawInfectionPanel(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                           RaidHudClient.Snapshot raid, int left, int top, int screenWidth) {
        int[] values = {raid.bio(), raid.thermal(), raid.radiation(), raid.psi()};
        String[] labels = {"BIO", "THERM", "RAD", "PSI"};
        int[] colors = {BIO, THERMAL, RADIATION, PSI};

        int activeCount = 0;
        for (int value : values) {
            if (value > 0) {
                activeCount++;
            }
        }
        if (activeCount == 0) {
            return;
        }

        int right = Math.min(left + INFECTION_PANEL_WIDTH, screenWidth - 8);
        if (right - left < 120) {
            return;
        }
        int bottom = top + INFECTION_HEADER_HEIGHT + activeCount * INFECTION_ROW_HEIGHT + 6;
        drawPanel(modern, left, top, right, bottom);

        boolean criticalPulse = (System.currentTimeMillis() / 500L) % 2L == 0L;
        drawText(graphics, font, "CONTAMINATION", left + 18, top + 6, ACCENT);
        drawTextRight(graphics, font, activeCount + " ACTIVE", right - 8, top + 6, MUTED);
        modern.setColor(ACCENT_SOFT);
        modern.fillRoundRect(left + 8, top + 7, left + 13, top + 12, 2.0F);
        graphics.fill(left + 8, top + 16, right - 8, top + 17, ACCENT_SOFT);

        int rowIndex = 0;
        for (int index = 0; index < values.length; index++) {
            int value = values[index];
            if (value <= 0) {
                continue;
            }
            int rowTop = top + INFECTION_HEADER_HEIGHT + rowIndex * INFECTION_ROW_HEIGHT;
            drawInfectionRow(graphics, font, labels[index], value, colors[index],
                    INFECTION_ICONS[index], value >= INFECTION_CRITICAL, criticalPulse,
                    left, rowTop, right);
            rowIndex++;
        }
    }

    /**
     * A single contamination readout in the Zone detector manner: a flat
     * monochrome icon, the channel name, a thin segmented severity bar and a
     * right-aligned percentage. Critical levels blink like a Geiger alarm.
     */
    private static void drawInfectionRow(GuiGraphics graphics, Font font,
                                         String label, int value, int color, ResourceLocation icon,
                                         boolean critical, boolean pulse, int left, int rowTop, int right) {
        int iconLeft = left + 8;
        int iconTop = rowTop + 3;
        int alarmColor = critical && pulse ? 0xFFFF3B30 : color;

        // The source textures are 32x32; reading the full canvas into a 16x16
        // quad keeps the icons uncropped at any GUI scale.
        graphics.setColor(
                ((alarmColor >> 16) & 0xFF) / 255.0F,
                ((alarmColor >> 8) & 0xFF) / 255.0F,
                (alarmColor & 0xFF) / 255.0F,
                1.0F);
        graphics.blit(icon, iconLeft, iconTop, 16, 16,
                0.0F, 0.0F, 32, 32, 32, 32);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);

        int textLeft = iconLeft + 22;
        String valueText = value + "%";
        int valueX = right - 8 - font.width(valueText);
        drawText(graphics, font, label, textLeft, rowTop + 1, critical ? alarmColor : MUTED);
        drawText(graphics, font, valueText, valueX, rowTop + 1, critical ? alarmColor : TEXT);

        int barLeft = textLeft;
        int barRight = right - 8;
        int barTop = rowTop + 13;
        int barBottom = barTop + 5;
        graphics.fill(barLeft, barTop, barRight, barBottom, BAR_BACKGROUND);
        int filledRight = barLeft + Math.round((barRight - barLeft) * clamp(value / 100.0F));
        if (filledRight > barLeft) {
            graphics.fill(barLeft, barTop, filledRight, barBottom, alarmColor);
            graphics.fill(barLeft, barTop, filledRight, barTop + 1, 0x59FFFFFF);
        }
        // Segment ticks every quarter, like the detector's analog scale.
        for (int tick = 1; tick < 4; tick++) {
            int tickX = barLeft + Math.round((barRight - barLeft) * tick / 4.0F);
            graphics.fill(tickX, barTop, tickX + 1, barBottom, 0x66000000);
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
     * Each card: drop shadow, kind-tinted top rail and side bar, category
     * header, title with a right-aligned reward and a thin lifetime bar.
     * Fresh cards slide in from the left edge.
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
        if (alpha <= 0.0F) {
            return;
        }
        boolean isTask = notification.kind() == TaskNotificationClient.Kind.TASK;
        int kindColor = isTask ? NOTIFICATION : NOTIFY_MESSAGE;
        int railColor = isTask ? NOTIFY_TASK_RAIL : NOTIFY_MESSAGE_RAIL;

        // Slide-in: fresh cards ease in from the left, then sit still.
        int age = TaskNotificationClient.DISPLAY_TICKS - remainingTicks;
        float slide = age < TaskNotificationClient.FADE_TICKS
                ? 1.0F - age / (float) TaskNotificationClient.FADE_TICKS : 0.0F;
        int slideX = Math.round(22 * slide * slide);

        Component label = notification.completedLabel();
        Component title = notification.title();
        boolean hasReward = notification.hasReward();
        Component reward = notification.rewardLabel();
        int contentWidth = font.width(title) + (hasReward ? font.width(reward) + 14 : 0) + 40;
        int bannerWidth = Math.max(250, Math.max(font.width(label) + 34, contentWidth));
        bannerWidth = Math.min(bannerWidth, Math.min(330, screenWidth - 16));
        if (bannerWidth <= 0) {
            return;
        }

        int left = 8 + slideX;
        int right = left + bannerWidth;
        int top = bottom - NOTIFICATION_HEIGHT;

        // Drop shadow separates the card from the busy world background.
        modern.setColor(withAlpha(0x55000000, alpha));
        modern.fillRoundRect(left + 2, top + 4, right + 3, bottom + 5, 7.0F);
        // Glass body: a touch darker and denser than regular HUD panels.
        modern.setColor(withAlpha(0xE6141C20, alpha));
        modern.fillRoundRect(left, top, right, bottom, 6.0F);
        // Top gloss plus a kind-tinted rail under it.
        modern.setColor(withAlpha(GlassTheme.HUD_GLOSS, alpha));
        modern.fillRoundRect(left + 2, top + 2, right - 2, top + 4, 2.0F);
        modern.setColor(withAlpha(railColor, alpha));
        modern.fillRoundRect(left + 1, top + 1, right - 1, top + 3, 2.0F);
        // Vertical kind bar: amber for task results, teal for messages.
        modern.setColor(withAlpha(kindColor, alpha));
        modern.fillRoundRect(left + 7, top + 9, left + 10, bottom - 9, 1.5F);

        int textLeft = left + 19;
        int textRight = right - 10;
        drawText(graphics, font, label, textLeft, top + 6, withAlpha(kindColor, alpha));

        int rewardWidth = hasReward ? font.width(reward) : 0;
        int maxTitleWidth = textRight - textLeft - (hasReward ? rewardWidth + 12 : 0);
        String titleText = title.getString();
        if (font.width(titleText) > maxTitleWidth) {
            titleText = font.plainSubstrByWidth(titleText, Math.max(0, maxTitleWidth - font.width("..."))) + "...";
        }
        int titleY = top + 21;
        drawText(graphics, font, titleText, textLeft, titleY, withAlpha(TEXT, alpha));
        if (hasReward) {
            drawTextRight(graphics, font, reward, textRight, titleY, withAlpha(NOTIFICATION, alpha));
        }

        // Lifetime bar: quietly drains until the card fades out.
        int barTop = bottom - 5;
        graphics.fill(textLeft, barTop, textRight, barTop + 1, withAlpha(0x2EFFFFFF, alpha));
        float fraction = clamp(remainingTicks / (float) TaskNotificationClient.DISPLAY_TICKS);
        int filledRight = textLeft + Math.round((textRight - textLeft) * fraction);
        if (filledRight > textLeft) {
            graphics.fill(textLeft, barTop, filledRight, barTop + 1, withAlpha(kindColor, alpha * 0.7F));
        }
    }

    /**
     * The active-slot bar: two weapon cells followed by the quick slots.
     * It replaces the hidden vanilla hotbar and follows the same draw keys.
     */
    private static void drawWeaponPanel(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                        Player player, int vitalsRight, int screenHeight) {
        int cell = 24;
        int gap = 4;
        int padding = 8;
        int slotCount = ProjectYWeaponLoadout.SLOT_COUNT;
        int left = vitalsRight + 8;
        int bottom = screenHeight - 10;
        int top = bottom - (cell + padding * 2);
        int right = left + padding * 2 + slotCount * cell + (slotCount - 1) * gap;

        drawPanel(modern, left, top, right, bottom);

        for (int slot = 0; slot < slotCount; slot++) {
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

            ItemStack weapon = WeaponHudClient.displayedItem(slot, player);
            if (weapon.isEmpty()) {
                // Only the dedicated weapon cards get the dash placeholder;
                // empty quick slots stay quiet so the bar reads as a hotbar.
                if (ProjectYWeaponLoadout.isWeaponSlot(slot)) {
                    int centerX = cellLeft + cell / 2;
                    int centerY = cellTop + cell / 2;
                    graphics.fill(centerX - 5, centerY, centerX + 5, centerY + 1, DIM);
                }
                continue;
            }
            int iconX = cellLeft + (cell - 16) / 2;
            int iconY = cellTop + (cell - 16) / 2 + 2;
            graphics.renderItem(weapon, iconX, iconY);
            graphics.renderItemDecorations(font, weapon, iconX, iconY);
        }
    }

    /**
     * Territory-check feedback: while the player stands inside the quest
     * point, a compact progress panel above the slot bar shows the remaining
     * hold time. It replaces the per-second chat notifications the prototype
     * used before, in the same style as the medical-apply panel.
     */
    private static void drawQuestCheckPanel(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                            Player player, int screenWidth, int screenHeight) {
        SyncPdaReputationPacket.TaskSnapshot check = null;
        for (SyncPdaReputationPacket.TaskSnapshot task : PdaClient.activeTasks()) {
            ProjectYPdaCatalog.Task catalog = ProjectYPdaCatalog.task(task.taskId());
            if (catalog != null && catalog.type() == ProjectYPdaCatalog.Type.TERRITORY_CHECK
                    && task.required() > 0) {
                check = task;
                break;
            }
        }
        if (check == null) {
            return;
        }
        // Same proximity test the server uses to tick the check, so the panel
        // appears exactly when progress starts to accumulate.
        long dx = (long) player.blockPosition().getX() - check.targetX();
        long dz = (long) player.blockPosition().getZ() - check.targetZ();
        long dy = (long) player.blockPosition().getY() - check.targetY();
        int radius = Math.max(1, check.targetRadius());
        boolean horizontal = dx * dx + dz * dz <= (long) radius * radius;
        boolean inside = horizontal && Math.abs(dy) <= Math.max(3, radius);
        if (!inside) {
            return;
        }

        int progress = Math.min(Math.max(0, check.progress()), check.required());
        int panelWidth = 280;
        int panelHeight = 40;
        int left = screenWidth / 2 - panelWidth / 2;
        // Mirrors the medical-apply panel anchor: just above the slot bar.
        int bottom = screenHeight - 62;
        int top = bottom - panelHeight;
        int right = left + panelWidth;

        drawPanel(modern, left, top, right, bottom);
        drawText(graphics, font, "ПРОВЕРКА ТОЧКИ", left + 10, top + 7, ACCENT);
        String seconds = (progress / 20) + "/" + Math.max(1, check.required() / 20) + " сек.";
        drawTextRight(graphics, font, seconds, right - 10, top + 7, MUTED);

        int barLeft = left + 10;
        int barRight = right - 10;
        int barTop = top + 24;
        graphics.fill(barLeft, barTop, barRight, barTop + 6, BAR_BACKGROUND);
        int filledRight = barLeft + Math.round((barRight - barLeft) * clamp(progress / (float) check.required()));
        if (filledRight > barLeft) {
            graphics.fill(barLeft, barTop, filledRight, barTop + 6, BIO);
            graphics.fill(barLeft, barTop, filledRight, barTop + 1, 0x59FFFFFF);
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
        // GuiGraphics is only needed for 1px edge shading; panels drawn from
        // StalkerHud pass graphics separately where available, otherwise the
        // glass body + gloss + accent rail below is enough.
        modern.setColor(panelColor);
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
        modern.setColor(GlassTheme.HUD_GLOSS);
        modern.fillRoundRect(left + 2, top + 2, right - 2, top + 4, 2.0F);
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
