package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.pda.RaidSummary;
import com.mojang.math.Axis;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Tilted translucent visor phosphor projection backed by bloom-baked RGBA textures,
 * showing one active notification at a time with a queue counter and quick Alt skip.
 */
final class NotificationHud {
    static final int WIDTH = 236;
    private static final int MESSAGE_WIDTH = 248;
    private static final int MIN_WIDTH = 132;
    private static final int PAGE_ROWS = 5;
    private static final int HUD_LEFT = FieldHudLayout.MARGIN + 8;
    private static final float VISOR_TILT_DEGREES = -3.8F;

    private static final int PAD_LEFT = 30;
    private static final int HISTORY_PAD_LEFT = 12;
    private static final int RIGHT_PAD = 14;
    private static final int INLINE_ICON = 19;
    private static final int ICON_GAP = 7;
    private static final int ITEM_SLOT = 26;
    private static final int TOP_PAD = 12;
    private static final int BOTTOM_PAD = 12;
    private static final int MIN_HEIGHT = 54;
    private static final int ROW_HEIGHT = 13;
    private static final int CONTEXT_GAP = 5;

    private static final int VALUE_GLYPH = 9;
    private static final String CONTEXT_SEPARATOR = " • ";
    private static final String MONEY_TOKEN_KEY = "pda.raidpack.notification.money_token";
    private static final String SKIP_HINT = "Alt";

    private static final ResourceLocation TEX_HAZE =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/notifications/visor_haze.png");
    private static final ResourceLocation TEX_CORNERS =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/notifications/visor_corners.png");
    private static final ResourceLocation TEX_ARC_TRACK =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/notifications/visor_arc_track.png");
    private static final ResourceLocation TEX_ARC_LIT =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/notifications/visor_arc_lit.png");
    private static final ResourceLocation TEX_WAVE =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/notifications/visor_wave.png");
    private static final ResourceLocation TEX_STASH =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/notifications/visor_stash.png");

    private static final int PDA_CARD_BG = 0xFF111815;
    private static final int PDA_CARD_BORDER = 0xFF29322D;
    private static final int PDA_CARD_WARNING_BORDER = 0x88C96B5D;

    private static final int ACCENT_AMBER = 0xFFFFB547;
    private static final int ACCENT_RADIO = 0xFFFFC15E;
    private static final int ACCENT_SAND = 0xFFD6BD8C;
    private static final int ACCENT_WARNING = 0xFFE37E6C;
    private static final int ACCENT_STASH = 0xFFB89FE3;

    private static final int TEXT_BRIGHT = 0xFFF5F1E6;
    private static final int TEXT_MUTED = 0xFFB8BCB7;
    private static final int TEXT_META = 0xFFD2D5CE;

    /** Text layouts are identical every frame; only width or reserved header space can change. */
    private static final IdentityHashMap<TaskNotificationClient.Notification, CachedCard> LAYOUTS =
            new IdentityHashMap<>();

    private NotificationHud() {
    }

    static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                     int screenWidth, int stackAnchorTop, float partialTick) {
        List<TaskNotificationClient.Notification> notifications = TaskNotificationClient.notifications();
        if (notifications.isEmpty()) {
            return;
        }
        var notification = notifications.get(0);
        int bottomGap = stackAnchorTop >= 460 ? 28 : 16;
        int bottom = stackAnchorTop - bottomGap;
        boolean message = notification.kind() == TaskNotificationClient.Kind.RADIO
                || notification.kind() == TaskNotificationClient.Kind.MESSAGE
                || notification.kind() == TaskNotificationClient.Kind.RAID;
        int maxWidth = Math.min(message ? MESSAGE_WIDTH : WIDTH, screenWidth - HUD_LEFT - FieldHudLayout.MARGIN - 6);
        if (maxWidth < MIN_WIDTH || bottom - MIN_HEIGHT < FieldHudLayout.MARGIN) {
            return;
        }

        int batchTotal = TaskNotificationClient.batchTotal();
        int batchPos = TaskNotificationClient.batchPosition();
        String queueLabel = batchTotal > 1 ? batchPos + "/" + batchTotal : "";
        boolean showSkipHint = batchTotal > 1;

        int rows = Math.max(1, Math.min(PAGE_ROWS,
                (bottom - FieldHudLayout.MARGIN - TOP_PAD - BOTTOM_PAD - CONTEXT_GAP) / ROW_HEIGHT));
        int width = contentWidth(font, notification, maxWidth, queueLabel, PAD_LEFT, showSkipHint);
        Card full = cachedLayout(font, notification, width, queueLabel, PAD_LEFT, showSkipHint);
        int pages = Math.max(1, (full.titles().size() + full.contexts().size() + rows - 1) / rows);
        if (!showSkipHint && pages > 1) {
            showSkipHint = true;
            width = contentWidth(font, notification, maxWidth, queueLabel, PAD_LEFT, true);
            full = cachedLayout(font, notification, width, queueLabel, PAD_LEFT, true);
            pages = Math.max(1, (full.titles().size() + full.contexts().size() + rows - 1) / rows);
        }
        int pageTicks = pageTicks(notification, pages);
        int elapsed = TaskNotificationClient.visibleTicks(notification);
        int page = Math.min(pages - 1, elapsed / pageTicks);
        Card layout = page(full, page * rows, rows);
        int duration = pages * pageTicks;
        TaskNotificationClient.showing(notification, duration);
        float remaining = Math.min(duration - elapsed, pageTicks - elapsed % pageTicks) - partialTick;
        float appearTicks = (elapsed % pageTicks) + partialTick;
        float pageFraction = clamp((pageTicks - (elapsed % pageTicks) - partialTick) / Math.max(1.0F, pageTicks));
        String pageLabel = pages > 1
                ? Component.translatable("pda.raidpack.notification.page", page + 1, pages).getString()
                : "";
        String metaLabel = combineMeta(queueLabel, pageLabel);

        drawHudVisor(graphics, ui, font, notification, layout, remaining, appearTicks, pageFraction,
                metaLabel, showSkipHint, HUD_LEFT, width, bottom);
    }

    private static String combineMeta(String queueLabel, String pageLabel) {
        if (queueLabel.isEmpty()) return pageLabel;
        if (pageLabel.isEmpty()) return queueLabel;
        return queueLabel + " · " + pageLabel;
    }

    private static int pageTicks(TaskNotificationClient.Notification notification, int pages) {
        int characters = notification.title().getString().length() + notification.rewardLabel().getString().length();
        return Math.max(TaskNotificationClient.DISPLAY_TICKS, 60 + characters * 2 / pages);
    }

    private static Card page(Card full, int start, int rows) {
        int titleStart = Math.min(start, full.titles().size());
        int titleEnd = Math.min(start + rows, full.titles().size());
        int contextStart = Math.max(0, start - full.titles().size());
        int contextEnd = Math.min(full.contexts().size(), Math.max(0, start + rows - full.titles().size()));
        return card(full.titles().subList(titleStart, titleEnd),
                full.contexts().subList(contextStart, contextEnd),
                full.value(), full.valueIcon(), full.itemCard(), full.radioBody());
    }

    static int cardHeight(Font font, TaskNotificationClient.Notification notification, int width) {
        return cardHeight(font, notification, width, "");
    }

    static int cardHeight(Font font, TaskNotificationClient.Notification notification, int width, String timeLabel) {
        return cachedLayout(font, notification, width, timeLabel == null ? "" : timeLabel, HISTORY_PAD_LEFT, false).height();
    }

    /** PDA archive card: clean flat dark card using the same icons and hierarchy. */
    static void drawHistoryCard(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                                TaskNotificationClient.Notification notification, int left, int top, int width) {
        drawHistoryCard(graphics, ui, font, notification, left, top, width, "");
    }

    static void drawHistoryCard(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                                TaskNotificationClient.Notification notification, int left, int top, int width,
                                String timeLabel) {
        String meta = timeLabel == null ? "" : timeLabel;
        Card layout = cachedLayout(font, notification, width, meta, HISTORY_PAD_LEFT, false);
        int right = left + width;
        int bottom = top + layout.height();
        boolean warning = isWarning(notification);

        GlassTheme.fillRoundRect(ui, left, top, right, bottom, PDA_CARD_BG, 4.5F);
        ui.setColor(warning ? PDA_CARD_WARNING_BORDER : PDA_CARD_BORDER);
        ui.setStrokeWidth(0.9F);
        ui.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, 4.5F);
        ui.setStrokeWidth(1.0F);

        drawCardContent(graphics, ui, font, notification, layout, left, top, right, 1.0F, meta,
                HISTORY_PAD_LEFT, false, false);
    }

    private static void drawHudVisor(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                                     TaskNotificationClient.Notification notification, Card layout,
                                     float remainingTicks, float appearTicks, float timerFraction,
                                     String metaLabel, boolean showSkipHint, int left, int width, int bottom) {
        float fadeOutAlpha = remainingTicks <= TaskNotificationClient.FADE_TICKS
                ? clamp(remainingTicks / TaskNotificationClient.FADE_TICKS) : 1.0F;
        float appear = appearTicks <= TaskNotificationClient.FADE_TICKS
                ? smoothstep(clamp(appearTicks / TaskNotificationClient.FADE_TICKS)) : 1.0F;
        float alpha = Math.min(fadeOutAlpha, appear);
        // Minecraft treats tiny text alpha as unspecified, making it opaque again.
        if (alpha < 0.04F) {
            return;
        }

        int right = left + width;
        int top = bottom - layout.height();
        boolean warning = isWarning(notification);
        int accent = accentColor(notification);

        float pivotX = left + width * 0.5F;
        float pivotY = top + layout.height() * 0.5F;
        float slideX = -(1.0F - appear) * 6.0F;
        float slideY = -(1.0F - fadeOutAlpha) * 4.5F;

        graphics.pose().pushPose();
        graphics.pose().translate(slideX, slideY, 0.0F);
        try {
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(pivotX, pivotY, 0.0F);
                graphics.pose().mulPose(Axis.ZP.rotationDegrees(VISOR_TILT_DEGREES));
                graphics.pose().translate(-pivotX, -pivotY, 0.0F);

                // 1. Soft feathered dark haze (no rectangular border)
                float padX = 24.0F;
                float padY = 20.0F;
                int hx = Math.round(left - padX);
                int hy = Math.round(top - padY);
                int hw = Math.round(width + 2.0F * padX);
                int hh = Math.round(layout.height() + 2.0F * padY);
                float hazeR = warning ? 0.085F : 0.024F;
                float hazeG = warning ? 0.025F : 0.031F;
                float hazeB = warning ? 0.025F : 0.035F;
                SmoothGuiTextures.drawTinted(graphics, TEX_HAZE, hazeR, hazeG, hazeB, 0.72F * alpha,
                        () -> graphics.blit(TEX_HAZE, hx, hy, hw, hh, 0.0F, 0.0F, 512, 256, 512, 256));

                float ar = ((accent >>> 16) & 0xFF) / 255.0F;
                float ag = ((accent >>> 8) & 0xFF) / 255.0F;
                float ab = (accent & 0xFF) / 255.0F;

                // 2. Glowing corner brackets
                int csize = 18;
                float off = 3.0F;
                int xL = Math.round(left - off);
                int xR = Math.round(right + off - csize);
                int yT = Math.round(top - off);
                int yB = Math.round(bottom + off - csize);
                SmoothGuiTextures.drawTinted(graphics, TEX_CORNERS, ar, ag, ab, alpha * 0.90F, () -> {
                    graphics.blit(TEX_CORNERS, xL, yT, csize, csize, 0.0F, 0.0F, 128, 128, 256, 256);
                    graphics.blit(TEX_CORNERS, xR, yT, csize, csize, 128.0F, 0.0F, 128, 128, 256, 256);
                    graphics.blit(TEX_CORNERS, xL, yB, csize, csize, 0.0F, 128.0F, 128, 128, 256, 256);
                    graphics.blit(TEX_CORNERS, xR, yB, csize, csize, 128.0F, 128.0F, 128, 128, 256, 256);
                });

                // 3. Curved 16-tick phosphor decay arc cleanly nested between left bracket and content
                int arcH = Math.max(44, layout.height() - 10);
                int arcW = Math.round(arcH * (112.0F / 256.0F));
                int arcTop = Math.round((top + bottom) * 0.5F - arcH * 0.5F);
                int arcX = Math.round(left + 1.0F);
                SmoothGuiTextures.drawTinted(graphics, TEX_ARC_TRACK, 0.96F, 0.94F, 0.90F, alpha * 0.28F,
                        () -> graphics.blit(TEX_ARC_TRACK, arcX, arcTop, arcW, arcH,
                                0.0F, 0.0F, 112, 256, 112, 256));

                if (timerFraction > 0.02F) {
                    float frac = clamp(timerFraction);
                    int cropY = Math.round(arcH * (1.0F - frac));
                    int litH = arcH - cropY;
                    if (litH > 0) {
                        int vStart = Math.round(256.0F * cropY / (float) arcH);
                        int vHeight = Math.max(1, 256 - vStart);
                        SmoothGuiTextures.drawTinted(graphics, TEX_ARC_LIT, ar, ag, ab, alpha * 0.96F,
                                () -> graphics.blit(TEX_ARC_LIT, arcX, arcTop + cropY, arcW, litH,
                                        0.0F, (float) vStart, 112, vHeight, 112, 256));
                    }
                }

            } finally {
                graphics.pose().popPose();
            }
            drawCardContent(graphics, ui, font, notification, layout, left, top, right, alpha, metaLabel,
                    PAD_LEFT, showSkipHint, true);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static void drawCardContent(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                                        TaskNotificationClient.Notification notification, Card layout,
                                        int left, int top, int right, float alpha, String metaLabel,
                                        int padLeft, boolean showSkipHint, boolean waveBitmap) {
        int accent = accentColor(notification);
        boolean hasInlineHeader = !layout.itemCard() && !layout.titles().isEmpty();
        int itemTextLeft = padLeft + ITEM_SLOT + 8;
        int titleX = left + (layout.itemCard() ? itemTextLeft
                : hasInlineHeader ? padLeft + INLINE_ICON + ICON_GAP : padLeft);
        int contextX = left + (layout.itemCard() ? itemTextLeft : padLeft);

        if (layout.itemCard()) {
            if (isAchievementCard(notification)) {
                drawAchievementSlot(graphics, notification, layout, left, top, padLeft, alpha);
            } else {
                drawItemSlot(graphics, font, notification, layout, left, top, padLeft, alpha);
            }
        } else if (hasInlineHeader) {
            int iconX = left + padLeft;
            int iconY = Math.round(top + layout.textTop() - 4.5F);
            // Flat PDA cards draw vector icons; bloom bitmaps are HUD-only
            // (inside the device capture their transparent corners show the world).
            ResourceLocation hudIcon = waveBitmap ? hudIconTexture(notification.kind()) : null;
            if (hudIcon != null) {
                float ar = ((accent >>> 16) & 0xFF) / 255.0F;
                float ag = ((accent >>> 8) & 0xFF) / 255.0F;
                float ab = (accent & 0xFF) / 255.0F;
                SmoothGuiTextures.drawTinted(graphics, hudIcon, ar, ag, ab, alpha,
                        () -> graphics.blit(hudIcon, iconX, iconY, INLINE_ICON, INLINE_ICON,
                                0.0F, 0.0F, 128, 128, 128, 128));
            } else {
                NotificationPresentation.drawIcon(graphics, ui, notification.kind(),
                        iconX + 1.0F, iconY + 1.0F, INLINE_ICON - 2, color(accent, alpha));
            }
        }

        boolean radioSender = notification.kind() == TaskNotificationClient.Kind.RADIO
                && !layout.contexts().isEmpty();
        boolean achievement = isAchievementCard(notification);
        int titleColor = achievement ? ACCENT_SAND
                : radioSender ? accent
                : isWarning(notification) ? 0xFFF4D5CE
                : notification.kind() == TaskNotificationClient.Kind.STASH ? 0xFFD9CCF0
                : TEXT_BRIGHT;

        for (int row = 0; row < layout.titles().size(); row++) {
            float y = top + layout.textTop() + row * ROW_HEIGHT;
            text(graphics, font, layout.titles().get(row), titleX, y, color(titleColor, alpha));
        }

        drawRightSlot(graphics, ui, font, notification, layout, right, top, alpha, metaLabel, showSkipHint);

        int contextColor = layout.radioBody() ? TEXT_BRIGHT : TEXT_MUTED;
        for (int row = 0; row < layout.contexts().size(); row++) {
            text(graphics, font, layout.contexts().get(row), contextX,
                    top + layout.contextTop() + row * ROW_HEIGHT, color(contextColor, alpha));
        }
    }

    private static Card cachedLayout(Font font, TaskNotificationClient.Notification notification,
                                     int width, String metaLabel, int padLeft, boolean showSkipHint) {
        int metaReserve = metaWidth(font, metaLabel);
        CachedCard cached = LAYOUTS.get(notification);
        if (cached == null || cached.width() != width || cached.metaReserve() != metaReserve
                || cached.padLeft() != padLeft || cached.showSkipHint() != showSkipHint) {
            Card layout = layout(font, notification, width, metaReserve, padLeft, showSkipHint);
            if (LAYOUTS.size() > 512) {
                LAYOUTS.clear();
            }
            cached = new CachedCard(width, metaReserve, padLeft, showSkipHint, layout);
            LAYOUTS.put(notification, cached);
        }
        return cached.card();
    }

    private static int metaWidth(Font font, String metaLabel) {
        return (metaLabel == null || metaLabel.isEmpty())
                ? 0 : font.width(metaLabel) + 10;
    }

    private static boolean isAchievementCard(TaskNotificationClient.Notification notification) {
        return notification.kind() == TaskNotificationClient.Kind.ACHIEVEMENT
                && notification.achievementId() != null && !notification.achievementId().isBlank();
    }

    private static int contentWidth(Font font, TaskNotificationClient.Notification notification,
                                    int maximum, String metaLabel, int padLeft, boolean showSkipHint) {
        boolean itemCard = notification.receivedItem() != null || isAchievementCard(notification);
        String value = valueText(notification);
        int amount = value.isEmpty() ? 0 : font.width(value) + 10
                + (valueHasGlyph(notification) ? VALUE_GLYPH + 3 : 0);
        int meta = metaWidth(font, metaLabel);
        int itemTextLeft = padLeft + ITEM_SLOT + 8;
        int titleLeft = itemCard ? itemTextLeft : padLeft + INLINE_ICON + ICON_GAP;
        int contextLeft = itemCard ? itemTextLeft : padLeft;
        int skipReserve = showSkipHint ? 22 : 0;
        int titleNeeded = titleLeft + paragraphWidth(font, titleText(notification))
                + amount + meta + RIGHT_PAD + (NotificationPresentation.plainText(contextText(notification)).isBlank() ? skipReserve : 0);
        int contextNeeded = contextLeft + paragraphWidth(font, contextText(notification))
                + RIGHT_PAD + skipReserve;
        return Math.min(maximum, Math.max(MIN_WIDTH, Math.max(titleNeeded, contextNeeded)));
    }

    private static int paragraphWidth(Font font, Component text) {
        int width = 0;
        for (String line : NotificationPresentation.plainText(text).split("\\R")) {
            width = Math.max(width, font.width(line));
        }
        return width;
    }

    private static Card layout(Font font, TaskNotificationClient.Notification notification,
                               int width, int metaReserve, int padLeft, boolean showSkipHint) {
        boolean itemCard = notification.receivedItem() != null || isAchievementCard(notification);
        boolean radioBody = notification.kind() == TaskNotificationClient.Kind.RADIO;
        String value = valueText(notification);
        boolean valueIcon = valueHasGlyph(notification);
        int valueWidth = value.isEmpty() ? 0
                : font.width(value) + (valueIcon ? VALUE_GLYPH + 3 : 0) + 10;

        int itemTextLeft = padLeft + ITEM_SLOT + 8;
        int titleLeft = itemCard ? itemTextLeft : padLeft + INLINE_ICON + ICON_GAP;
        int contextLeft = itemCard ? itemTextLeft : padLeft;
        int skipReserve = showSkipHint ? 20 : 0;
        Component context = contextText(notification);
        boolean hasContext = !NotificationPresentation.plainText(context).isBlank();
        int titleSkipReserve = (!hasContext && showSkipHint) ? skipReserve : 0;
        int titleRoom = Math.max(44, width - titleLeft - RIGHT_PAD - Math.max(valueWidth + metaReserve, titleSkipReserve));
        List<String> titles = NotificationPresentation.paragraphs(font, titleText(notification), titleRoom);

        int contextRoom = Math.max(48, width - contextLeft - RIGHT_PAD - skipReserve);
        List<String> contexts = NotificationPresentation.paragraphs(font, context, contextRoom);
        return card(titles, contexts, value, valueIcon, itemCard, radioBody);
    }

    private static Card card(List<String> titles, List<String> contexts, String value,
                             boolean valueIcon, boolean itemCard, boolean radioBody) {
        int glyphHeight = 9;
        int contentHeight = Math.max(0, titles.size() + contexts.size() - 1) * ROW_HEIGHT + glyphHeight
                + (titles.isEmpty() || contexts.isEmpty() ? 0 : CONTEXT_GAP);
        int minHeight = itemCard ? Math.max(MIN_HEIGHT, ITEM_SLOT + 16) : MIN_HEIGHT;
        int height = Math.max(minHeight, contentHeight + TOP_PAD + BOTTOM_PAD);
        int textTop = Math.max(TOP_PAD, (height - contentHeight) / 2);
        int contextTop = textTop + titles.size() * ROW_HEIGHT + (titles.isEmpty() ? 0 : CONTEXT_GAP);
        return new Card(titles, contexts, textTop, contextTop, value, valueIcon, itemCard, radioBody, height);
    }

    /** Headline of the card: the event result, never a generic category label. */
    private static Component titleText(TaskNotificationClient.Notification notification) {
        return switch (notification.kind()) {
            case TASK -> Component.literal(sentenceCase(notification.title()));
            case CASH, RANK_UP, RANK_DOWN, ACHIEVEMENT -> Component.literal(sentenceCase(notification.completedLabel()));
            default -> notification.title();
        };
    }

    /** Amber right-hand value: quantity for items, rating for tasks, rank for rank cards. */
    private static String valueText(TaskNotificationClient.Notification notification) {
        if (notification.kind() == TaskNotificationClient.Kind.RANK_UP
                || notification.kind() == TaskNotificationClient.Kind.RANK_DOWN) {
            return NotificationPresentation.plainText(notification.title());
        }
        var received = notification.receivedItem();
        if (received != null && notification.kind() == TaskNotificationClient.Kind.ITEM) {
            return "+" + received.stack().getCount();
        }
        var rewards = notification.taskRewards();
        if (rewards != null) {
            return rewards.rating() == 0 ? "" : NotificationPresentation.signedNumber(rewards.rating());
        }
        if (notification.kind() == TaskNotificationClient.Kind.CASH) {
            return NotificationPresentation.plainText(notification.title());
        }
        return "";
    }

    private static boolean valueHasGlyph(TaskNotificationClient.Notification notification) {
        var rewards = notification.taskRewards();
        return rewards != null && rewards.rating() != 0;
    }

    /** Context line: radio message text, item provenance, achievement title, or quest payout. */
    private static Component contextText(TaskNotificationClient.Notification notification) {
        if (notification.kind() == TaskNotificationClient.Kind.ACHIEVEMENT) {
            return notification.title();
        }
        if (notification.kind() == TaskNotificationClient.Kind.RADIO
                || notification.kind() == TaskNotificationClient.Kind.RANK_UP
                || notification.kind() == TaskNotificationClient.Kind.RANK_DOWN) {
            return notification.rewardLabel();
        }
        var received = notification.receivedItem();
        if (received != null) {
            return received.detail();
        }
        var rewards = notification.taskRewards();
        if (rewards == null) {
            return notification.rewardLabel();
        }
        StringBuilder text = new StringBuilder();
        if (rewards.money() != 0) {
            text.append(NotificationPresentation.plainText(
                    Component.translatable(MONEY_TOKEN_KEY,
                            NotificationPresentation.signedNumber(rewards.money()))));
        }
        String items = NotificationPresentation.plainText(rewards.items());
        if (!items.isBlank()) {
            if (!text.isEmpty()) {
                text.append(CONTEXT_SEPARATOR);
            }
            text.append(items);
        }
        return text.isEmpty() ? Component.empty() : Component.literal(text.toString());
    }

    private static void drawAchievementSlot(GuiGraphics graphics,
                                            TaskNotificationClient.Notification notification, Card layout,
                                            int left, int top, int padLeft, float alpha) {
        int slotTop = top + (layout.height() - ITEM_SLOT) / 2;
        int slotLeft = left + padLeft;
        AchievementIcons.drawTinted(graphics, notification.achievementId(),
                slotLeft + 1, slotTop + 1, ITEM_SLOT - 2, ACCENT_SAND, alpha);
    }

    private static void drawItemSlot(GuiGraphics graphics, Font font,
                                     TaskNotificationClient.Notification notification, Card layout,
                                     int left, int top, int padLeft, float alpha) {
        var received = notification.receivedItem();
        if (received == null) {
            return;
        }
        int slotTop = top + Math.min((layout.height() - ITEM_SLOT) / 2, layout.textTop() + 1);
        int slotLeft = left + padLeft;
        var icon = received.stack().copy();
        icon.setCount(1);
        graphics.setColor(1, 1, 1, alpha);
        try {
            GlassItemIcons.renderModel(graphics, font, icon, slotLeft + ITEM_SLOT / 2, slotTop + ITEM_SLOT / 2,
                    ITEM_SLOT - 2, ITEM_SLOT - 2, 1.0F);
        } finally {
            graphics.setColor(1, 1, 1, 1);
        }
    }

    private static void drawRightSlot(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                                      TaskNotificationClient.Notification notification, Card layout,
                                      int right, int top, float alpha, String metaLabel, boolean showSkipHint) {
        float metaShift = 0.0F;
        if (metaLabel != null && !metaLabel.isEmpty()) {
            int mw = font.width(metaLabel);
            float mx = right - RIGHT_PAD - mw;
            text(graphics, font, metaLabel, mx, top + layout.textTop() + 1.0F,
                    color(TEXT_META, alpha * 0.90F));
            metaShift = mw + 8.0F;
        }
        if (!layout.value().isEmpty()) {
            int valColor = isWarning(notification) ? ACCENT_WARNING : ACCENT_AMBER;
            float x = right - RIGHT_PAD - metaShift - font.width(layout.value());
            if (layout.valueIcon()) {
                NotificationPresentation.drawRewardIcon(ui, true, x - VALUE_GLYPH - 3,
                        top + layout.textTop() + 0.5F, VALUE_GLYPH, color(valColor, alpha));
            }
            text(graphics, font, layout.value(), x, top + layout.textTop(), color(valColor, alpha));
        }
        if (showSkipHint) {
            float hx = right - RIGHT_PAD - font.width(SKIP_HINT);
            float hy = top + layout.height() - 14.0F;
            text(graphics, font, SKIP_HINT, hx, hy, color(TEXT_MUTED, alpha * 0.65F));
        }
    }

    static ResourceLocation hudIconTexture(TaskNotificationClient.Kind kind) {
        return switch (kind) {
            case RADIO -> TEX_WAVE;
            case STASH -> TEX_STASH;
            default -> null;
        };
    }

    private static boolean isWarning(TaskNotificationClient.Notification notification) {
        TaskNotificationClient.Kind kind = notification.kind();
        if (kind == TaskNotificationClient.Kind.WARNING || kind == TaskNotificationClient.Kind.RANK_DOWN) {
            return true;
        }
        if (kind == TaskNotificationClient.Kind.RAID) {
            if (notification.raidSummary() != null) {
                return notification.raidSummary().outcome() == RaidSummary.Outcome.FAILED;
            }
            if (notification.title().getContents() instanceof TranslatableContents translated) {
                return "raid.raidpack.summary.outcome.failed".equals(translated.getKey());
            }
        }
        return false;
    }

    private static int accentColor(TaskNotificationClient.Notification notification) {
        if (isWarning(notification)) {
            return ACCENT_WARNING;
        }
        return switch (notification.kind()) {
            case STASH -> ACCENT_STASH;
            case RADIO -> ACCENT_RADIO;
            case MAP, ACHIEVEMENT -> ACCENT_SAND;
            default -> ACCENT_AMBER;
        };
    }

    /** Card labels are category text in the language files; the HUD reads as a sentence. */
    private static String sentenceCase(Component component) {
        String text = NotificationPresentation.plainText(component).trim();
        if (text.isEmpty()) {
            return "";
        }
        boolean shouting = text.chars().noneMatch(Character::isLowerCase);
        if (!shouting) {
            return text;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.substring(0, 1).toUpperCase(Locale.ROOT) + lower.substring(1);
    }

    private static void text(GuiGraphics graphics, Font font, String text,
                             float x, float y, int color) {
        graphics.drawString(font, Component.literal(text), Math.round(x), Math.round(y), color, false);
    }

    private static int color(int color, float alpha) {
        return GlassTheme.withAlpha(color, alpha);
    }

    private static float clamp(float value) {
        return Math.max(0, Math.min(1, value));
    }

    private static float smoothstep(float value) {
        float clamped = clamp(value);
        return clamped * clamped * (3.0F - 2.0F * clamped);
    }

    private record Card(List<String> titles, List<String> contexts, int textTop, int contextTop,
                        String value, boolean valueIcon, boolean itemCard, boolean radioBody, int height) {
    }

    private record CachedCard(int width, int metaReserve, int padLeft, boolean showSkipHint, Card card) {
    }
}
