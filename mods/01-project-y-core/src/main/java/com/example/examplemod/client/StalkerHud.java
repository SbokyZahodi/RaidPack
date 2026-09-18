package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.infection.InfectionLevels;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import com.example.examplemod.network.SyncPdaReputationPacket;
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
    /** Hold duration per territory-check point; mirrors the server constant. */
    private static final long TERRITORY_HOLD_TICKS = 10L * 20L;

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
    private static final int NOTIFICATION_HEIGHT = 34;
    private static final int NOTIFICATION_GAP = 7;
    /** Leaves room for the card shadow above the persistent vitals panel. */
    private static final int NOTIFICATION_BOTTOM_GAP = 16;
    private static final int RAID_ACTIVE = 0xFFFFB347;
    private static final int RAID_SAFE = 0xFF65C178;
    private static final int RAID_CHANNEL = 0xFF69D6A1;
    private static final int BIO = 0xFF65C178;
    private static final int THERMAL = 0xFFFF7A45;
    private static final int RADIATION = 0xFFD89F3F;
    private static final int PSI = 0xFFB388FF;
    private static final int INFECTION_CHIP_WIDTH = 151;
    private static final int INFECTION_CHIP_HEIGHT = 30;
    private static final int INFECTION_CHIP_GAP = 6;
    private static final int INFECTION_BLOCK_GAP = 7;
    /** JourneyMap's lower edge is above this compact state badge in the top-right HUD. */
    private static final int SHELTER_MAP_TOP = 710;
    private static final int SHELTER_MAP_RIGHT_MARGIN = 292;
    private static final int SHELTER_BADGE_SIZE = 42;
    private static final int SHELTER_ICON_SIZE = 34;
    /** Values at or above this level pulse to signal critical contamination. */
    private static final int INFECTION_CRITICAL = InfectionLevels.MAX_VALUE * 3 / 4;
    private static final int INFECTION_CRITICAL_COLOR = 0xFFFF5030;
    private static final ResourceLocation GUI_ICONS = new ResourceLocation("minecraft", "textures/gui/icons.png");
    private static final ResourceLocation SHELTER_GREEN_ICON =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/blowout/shelter_green.png");
    private static final ResourceLocation SHELTER_RED_ICON =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/blowout/shelter_red.png");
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
            drawRaidTimerText(graphics, font, scaledWidth);
            int vitalsTop = getVitalsTop(player, scaledHeight);
            int stackAnchorTop = drawInfectionChips(graphics, modern, font,
                    RaidHudClient.snapshot(), 8, vitalsTop);
            drawTaskNotifications(graphics, modern, font, scaledWidth, stackAnchorTop);
            int vitalsRight = drawVitalsPanel(graphics, modern, font, player, scaledHeight);
            drawWeaponPanel(graphics, modern, font, player, vitalsRight, scaledHeight);
            drawQuestCheckPanel(graphics, modern, font, player, scaledWidth, scaledHeight);
            drawShelterMapIndicator(graphics, modern, scaledWidth);
        } finally {
            graphics.pose().popPose();
        }
    }

    /**
     * Raid timer without any plaque: bare text in the top-left corner.
     * Nothing is drawn outside of an active raid to keep the safe zone clean.
     */
    private static int drawRaidTimerText(GuiGraphics graphics, Font font, int screenWidth) {
        RaidHudClient.Snapshot raid = RaidHudClient.snapshot();
        int x = 8;
        int y = 8;
        if (!raid.active()) {
            return 16;
        }
        boolean extracting = !raid.channelExit().isBlank();
        int color = extracting ? RAID_CHANNEL : TEXT;
        String time = formatRaidTime(raid.remainingSeconds());
        drawText(graphics, font, time, x, y, color);
        int bottom = y + 11;
        if (extracting) {
            String exit = raid.channelExit().toUpperCase(java.util.Locale.ROOT)
                    + " " + formatRaidTime(raid.channelRemainingSeconds());
            drawText(graphics, font, exit, x, bottom, RAID_CHANNEL);
            bottom += 11;
            int barRight = x + Math.max(font.width(time), font.width(exit));
            if (barRight > x && barRight <= screenWidth - 8) {
                graphics.fill(x, bottom, barRight, bottom + 2, BAR_BACKGROUND);
                float ratio = raid.channelRemainingSeconds() / 8.0F;
                int filledRight = x + Math.round((barRight - x) * clamp(ratio));
                if (filledRight > x) {
                    graphics.fill(x, bottom, filledRight, bottom + 2, RAID_CHANNEL);
                }
                bottom += 5;
            }
        }
        return bottom;
    }

    /**
     * Separate contamination chips above the vitals panel, aligned to its
     * width. Nothing is drawn when the organism is clean; every active
     * channel gets its own small glass plaque with an icon, a unit count
     * and a thin severity bar. Returns the top of the block (or vitalsTop
     * when clean) so task notifications can stack above it.
     */
    private static int drawInfectionChips(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                          RaidHudClient.Snapshot raid, int left, int vitalsTop) {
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
            return vitalsTop;
        }

        int right = left + INFECTION_CHIP_WIDTH;
        int blockHeight = activeCount * INFECTION_CHIP_HEIGHT + (activeCount - 1) * INFECTION_CHIP_GAP;
        int blockBottom = vitalsTop - INFECTION_BLOCK_GAP;
        int blockTop = blockBottom - blockHeight;

        boolean criticalPulse = (System.currentTimeMillis() / 500L) % 2L == 0L;
        int chipIndex = 0;
        for (int index = 0; index < values.length; index++) {
            int value = values[index];
            if (value <= 0) {
                continue;
            }
            int chipTop = blockTop + chipIndex * (INFECTION_CHIP_HEIGHT + INFECTION_CHIP_GAP);
            drawInfectionChip(graphics, modern, font, labels[index], value, colors[index],
                    INFECTION_ICONS[index], value >= INFECTION_CRITICAL, criticalPulse,
                    left, chipTop, right);
            chipIndex++;
        }
        return blockTop;
    }

    /**
     * A single contamination plaque in the Zone detector manner: glass body
     * with the channel color as the top rail, a flat monochrome icon, the
     * channel name, a right-aligned unit count and a thin segmented bar.
     * Critical levels blink like a Geiger alarm.
     */
    private static void drawInfectionChip(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                          String label, int value, int color, ResourceLocation icon,
                                          boolean critical, boolean pulse, int left, int top, int right) {
        int bottom = top + INFECTION_CHIP_HEIGHT;
        int alarmColor = critical && pulse ? 0xFFFF3B30 : color;
        drawPanel(modern, left, top, right, bottom, PANEL);

        int iconSize = 14;
        int iconLeft = left + 8;
        int iconTop = top + 7;
        int alarmAlpha = critical && pulse ? 0xFFFF3B30 : color;

        // The source textures are 32x32; reading the full canvas into a small
        // quad keeps the icons uncropped at any GUI scale.
        graphics.setColor(
                ((alarmAlpha >> 16) & 0xFF) / 255.0F,
                ((alarmAlpha >> 8) & 0xFF) / 255.0F,
                (alarmAlpha & 0xFF) / 255.0F,
                1.0F);
        graphics.blit(icon, iconLeft, iconTop, iconSize, iconSize,
                0.0F, 0.0F, 32, 32, 32, 32);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);

        int textLeft = iconLeft + iconSize + 6;
        String valueText = value + "/" + InfectionLevels.MAX_VALUE;
        int valueX = right - 8 - font.width(valueText);
        drawText(graphics, font, label, textLeft, top + 5, critical ? alarmColor : MUTED);
        drawText(graphics, font, valueText, valueX, top + 5, critical ? alarmColor : TEXT);

        int barLeft = textLeft;
        int barRight = right - 8;
        int barTop = top + 18;
        int barBottom = barTop + 4;
        graphics.fill(barLeft, barTop, barRight, barBottom, BAR_BACKGROUND);
        int filledRight = barLeft + Math.round((barRight - barLeft)
                * clamp(value / (float) InfectionLevels.MAX_VALUE));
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
        int metricsHeight = showAir ? 69 : 55;
        return bottom - metricsHeight;
    }

    private static boolean showShelterIndicator() {
        return BlowoutClient.snapshot().active();
    }

    /**
     * Blowout shelter state, placed below JourneyMap so the bottom-left vitals
     * panel stays clean. The badge exists only for an active blowout: green is
     * safe under a roof, red means the player is exposed.
     */
    private static void drawShelterMapIndicator(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                                int screenWidth) {
        if (!showShelterIndicator()) {
            return;
        }

        BlowoutClient.Snapshot blowout = BlowoutClient.snapshot();
        boolean sheltered = blowout.sheltered();
        int badgeRight = screenWidth - SHELTER_MAP_RIGHT_MARGIN;
        int badgeLeft = badgeRight - SHELTER_BADGE_SIZE;
        int badgeTop = SHELTER_MAP_TOP;
        int badgeBottom = badgeTop + SHELTER_BADGE_SIZE;
        int badgeColor = sheltered ? 0xD914241B : 0xD929191A;
        int accentColor = sheltered ? 0x9965C178 : 0x99E05A55;

        drawPanel(modern, badgeLeft, badgeTop, badgeRight, badgeBottom, badgeColor);
        modern.setColor(accentColor);
        modern.fillRoundRect(badgeLeft + 3, badgeTop + 3,
                badgeRight - 3, badgeTop + 6, 2.0F);

        ResourceLocation icon = sheltered ? SHELTER_GREEN_ICON : SHELTER_RED_ICON;
        int iconLeft = badgeLeft + (SHELTER_BADGE_SIZE - SHELTER_ICON_SIZE) / 2;
        int iconTop = badgeTop + (SHELTER_BADGE_SIZE - SHELTER_ICON_SIZE) / 2 + 2;
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        graphics.blit(icon, iconLeft, iconTop, SHELTER_ICON_SIZE, SHELTER_ICON_SIZE,
                0.0F, 0.0F, 1254, 1254, 1254, 1254);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * Stalker-style task feedback, anchored immediately above the health panel.
     * New cards stay at the bottom of the stack, pushing older cards upwards.
     * Each card: drop shadow, shared glass body, kind-tinted icon and the
     * event title with an optional right-aligned reward. The card fades out
     * on its own without a progress bar or extra caption.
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

        Component title = notification.title();
        boolean hasReward = notification.hasReward();
        Component reward = notification.rewardLabel();
        int contentWidth = font.width(title) + (hasReward ? font.width(reward) + 12 : 0) + 62;
        int bannerWidth = Math.max(250, contentWidth);
        bannerWidth = Math.min(bannerWidth, Math.min(330, screenWidth - 16));
        if (bannerWidth <= 0) {
            return;
        }

        int left = 8 + slideX;
        int right = left + bannerWidth;
        int top = bottom - NOTIFICATION_HEIGHT;

        // Use the shared HUD glass material. The card intentionally has no
        // second offset shadow: it should read as one dark frame, not two.
        GlassTheme.drawHudPanel(modern, graphics, left, top, right, bottom,
                withAlpha(GlassTheme.HUD_PANEL, alpha));

        int iconLeft = left + 16;
        int iconTop = top + 4;
        drawNotificationIcon(graphics, modern, iconLeft, iconTop, kindColor, railColor, isTask, alpha);

        int textLeft = iconLeft + 34;
        int textRight = right - 10;

        int rewardWidth = hasReward ? font.width(reward) : 0;
        int maxTitleWidth = textRight - textLeft - (hasReward ? rewardWidth + 12 : 0);
        String titleText = title.getString();
        if (font.width(titleText) > maxTitleWidth) {
            titleText = font.plainSubstrByWidth(titleText, Math.max(0, maxTitleWidth - font.width("..."))) + "...";
        }
        int titleY = top + 11;
        drawText(graphics, font, titleText, textLeft, titleY, withAlpha(TEXT, alpha));
        if (hasReward) {
            drawTextRight(graphics, font, reward, textRight, titleY, withAlpha(NOTIFICATION, alpha));
        }
    }

    /** Small resolution-independent radio/check glyph inside the notification card. */
    private static void drawNotificationIcon(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                             int left, int top, int color, int railColor,
                                             boolean task, float alpha) {
        int right = left + 26;
        int bottom = top + 26;
        modern.setColor(withAlpha(railColor, alpha));
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
        modern.setColor(withAlpha(0x24FFFFFF, alpha));
        modern.fillRoundRect(left + 2, top + 2, right - 2, top + 4, 2.0F);

        int iconColor = withAlpha(color, alpha);
        if (task) {
            // Stepped check mark stays crisp at the HUD's deliberately small scale.
            graphics.fill(left + 7, top + 12, left + 10, top + 15, iconColor);
            graphics.fill(left + 9, top + 14, left + 12, top + 17, iconColor);
            graphics.fill(left + 11, top + 12, left + 14, top + 15, iconColor);
            graphics.fill(left + 13, top + 9, left + 16, top + 13, iconColor);
        } else {
            // A tiny radio pulse marks operator messages without adding another texture.
            graphics.fill(left + 11, top + 11, left + 15, top + 15, iconColor);
            graphics.fill(left + 12, top + 7, left + 14, top + 11, iconColor);
            graphics.fill(left + 8, top + 8, left + 10, top + 10, iconColor);
            graphics.fill(left + 16, top + 8, left + 18, top + 10, iconColor);
            graphics.fill(left + 6, top + 6, left + 8, top + 8, iconColor);
            graphics.fill(left + 18, top + 6, left + 20, top + 8, iconColor);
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
        SyncPdaReputationPacket.PointView point = null;
        for (SyncPdaReputationPacket.TaskSnapshot task : PdaClient.activeTasks()) {
            if (!"TERRITORY_CHECK".equals(task.type()) || task.required() <= 0
                    || task.points().isEmpty()) {
                continue;
            }
            check = task;
            // Pick the nearest check point: the panel shows the point the
            // player is standing in, not an arbitrary stored one.
            int radius = Math.max(1, task.targetRadius());
            for (SyncPdaReputationPacket.PointView candidate : task.points()) {
                long dx = (long) player.blockPosition().getX() - candidate.x();
                long dz = (long) player.blockPosition().getZ() - candidate.z();
                long dy = (long) player.blockPosition().getY() - candidate.y();
                boolean inside = dx * dx + dz * dz <= (long) radius * radius
                        && Math.abs(dy) <= Math.max(3, radius);
                if (inside && (point == null || corners(player, candidate)
                        < corners(player, point))) {
                    point = candidate;
                }
            }
            break;
        }
        if (check == null || point == null) {
            return;
        }

        int progress = Math.round(Math.min(Math.max(0, check.pointTicks()),
                TERRITORY_HOLD_TICKS));
        int panelWidth = 280;
        int panelHeight = 40;
        int left = screenWidth / 2 - panelWidth / 2;
        // Mirrors the medical-apply panel anchor: just above the slot bar.
        int bottom = screenHeight - 62;
        int top = bottom - panelHeight;
        int right = left + panelWidth;

        drawPanel(modern, left, top, right, bottom);
        drawText(graphics, font, "ПРОВЕРКА ТОЧКИ", left + 10, top + 7, ACCENT);
        String seconds = (progress / 20) + "/" + Math.max(1, (int) (TERRITORY_HOLD_TICKS / 20)) + " сек.";
        drawTextRight(graphics, font, seconds, right - 10, top + 7, MUTED);

        int barLeft = left + 10;
        int barRight = right - 10;
        int barTop = top + 24;
        graphics.fill(barLeft, barTop, barRight, barTop + 6, BAR_BACKGROUND);
        int filledRight = barLeft + Math.round((barRight - barLeft) * clamp(progress / (float) TERRITORY_HOLD_TICKS));
        if (filledRight > barLeft) {
            graphics.fill(barLeft, barTop, filledRight, barTop + 6, BIO);
            graphics.fill(barLeft, barTop, filledRight, barTop + 1, 0x59FFFFFF);
        }
    }

    /** Squared distance to a check point, for nearest-point tie breaking. */
    private static long corners(Player player, SyncPdaReputationPacket.PointView point) {
        long dx = (long) player.blockPosition().getX() - point.x();
        long dz = (long) player.blockPosition().getZ() - point.z();
        return dx * dx + dz * dz;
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

    /** Modern UI rounded HUD panel without the decorative top strip. */
    private static void drawPanel(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        drawPanel(modern, left, top, right, bottom, PANEL);
    }

    private static void drawPanel(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                                   int panelColor) {
        modern.setColor(panelColor);
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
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
