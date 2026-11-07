package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

/**
 * Compact tactical glass cards in the shared field HUD coordinates.
 *
 * <p>Every kind reuses the received-item card anatomy: a frameless icon on the left,
 * an ivory title, an optional amber value on the right and a muted context line
 * under the title. A kind only changes the slot symbol and which text slots it
 * fills, so the stack reads as one instrument instead of six card styles.</p>
 */
final class NotificationHud {
    static final int WIDTH = 230;
    private static final int MESSAGE_WIDTH = 260;
    private static final int MAX_VISIBLE = 3;
    private static final int STACK_GAP = 6;
    private static final int PAGE_ROWS = 12;
    private static final int BOTTOM_GAP = 10;
    /** Received-item slot geometry; every kind aligns to the same box. */
    private static final int SLOT = 28;
    private static final int SLOT_INSET = 10;
    private static final int SLOT_GLYPH = 18;
    private static final int TEXT_LEFT = SLOT_INSET + SLOT + 10;
    private static final int RIGHT_PAD = 12;
    private static final int MIN_HEIGHT = 36;
    private static final int VERTICAL_PAD = 8;
    private static final int ROW_HEIGHT = 11;
    private static final int CONTEXT_GAP = 3;
    private static final float TITLE_SCALE = 0.95F;
    private static final float CONTEXT_SCALE = 0.85F;
    private static final float VALUE_SCALE = 0.85F;
    private static final int VALUE_GLYPH = 9;
    private static final String CONTEXT_SEPARATOR = " • ";
    private static final String MONEY_TOKEN_KEY = "pda.examplemod.notification.money_token";
    private static final int AMBER = GlassTheme.ACCENT;
    private static final int BODY = 0x88080B0D;
    private static final int STASH = 0xFFB39ADD;
    private static final int TEXT = GlassTheme.TEXT;
    private static final int MUTED = GlassTheme.MUTED;
    /** Text layouts are identical every frame; only width can change. */
    private static final java.util.IdentityHashMap<TaskNotificationClient.Notification, CachedCard> LAYOUTS =
            new java.util.IdentityHashMap<>();

    private NotificationHud() {
    }

    static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                      int screenWidth, int stackAnchorTop, float partialTick) {
        List<TaskNotificationClient.Notification> notifications = TaskNotificationClient.notifications();
        if (notifications.isEmpty()) return;
        int bottom = stackAnchorTop - BOTTOM_GAP;
        int visible = Math.min(MAX_VISIBLE, notifications.size());
        for (int index = 0; index < visible; index++) {
            var notification = notifications.get(index);
            boolean message = notification.kind() == TaskNotificationClient.Kind.RADIO
                    || notification.kind() == TaskNotificationClient.Kind.MESSAGE;
            int maxWidth = Math.min(message ? MESSAGE_WIDTH : WIDTH, screenWidth - 2 * FieldHudLayout.MARGIN);
            if (maxWidth < 120 || bottom - MIN_HEIGHT < FieldHudLayout.MARGIN) break;
            int width = contentWidth(font, notification, maxWidth);
            Card full = cachedLayout(font, notification, width);
            // Leave space for other cards even when this message needs pages.
            int reserve = (visible - index - 1) * (MIN_HEIGHT + STACK_GAP);
            int rows = Math.max(1, Math.min(PAGE_ROWS,
                    (bottom - FieldHudLayout.MARGIN - reserve - 2 * VERTICAL_PAD - CONTEXT_GAP) / ROW_HEIGHT));
            int pages = Math.max(1, (full.titles().size() + full.contexts().size() + rows - 1) / rows);
            int pageTicks = pageTicks(notification, pages);
            int elapsed = TaskNotificationClient.visibleTicks(notification);
            int page = Math.min(pages - 1, elapsed / pageTicks);
            Card layout = page(full, page * rows, rows);
            int duration = TaskNotificationClient.isMutantPart(notification)
                    ? TaskNotificationClient.MUTANT_PART_TICKS : pages * pageTicks;
            TaskNotificationClient.showing(notification, duration);
            drawCard(graphics, ui, font, notification, layout,
                    Math.min(duration - elapsed, pageTicks - elapsed % pageTicks) - partialTick, width, bottom);
            if (pages > 1) {
                text(graphics, font, (page + 1) + " / " + pages, FieldHudLayout.MARGIN + width - 30,
                        bottom - 7, MUTED, 0.6F);
            }
            bottom -= layout.height() + STACK_GAP;
        }
    }

    private static int pageTicks(TaskNotificationClient.Notification notification, int pages) {
        if (TaskNotificationClient.isMutantPart(notification)) {
            return Math.max(1, TaskNotificationClient.MUTANT_PART_TICKS / pages);
        }
        int characters = notification.title().getString().length() + notification.rewardLabel().getString().length();
        return Math.max(TaskNotificationClient.DISPLAY_TICKS, 60 + characters * 2 / pages);
    }

    private static Card page(Card full, int start, int rows) {
        int titleStart = Math.min(start, full.titles().size());
        int titleEnd = Math.min(start + rows, full.titles().size());
        int contextStart = Math.max(0, start - full.titles().size());
        int contextEnd = Math.min(full.contexts().size(), Math.max(0, start + rows - full.titles().size()));
        return card(full.titles().subList(titleStart, titleEnd),
                full.contexts().subList(contextStart, contextEnd), full.value(), full.valueIcon());
    }

    static int cardHeight(Font font, TaskNotificationClient.Notification notification, int width) {
        return cachedLayout(font, notification, width).height();
    }

    /** Shared with the PDA: the same geometry, wrapping, icons and colors, without a timer. */
    static void drawHistoryCard(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                                TaskNotificationClient.Notification notification, int left, int top, int width) {
        Card layout = cachedLayout(font, notification, width);
        graphics.pose().pushPose();
        graphics.pose().translate(left - FieldHudLayout.MARGIN, 0, 0);
        try {
            drawCard(graphics, ui, font, notification, layout, TaskNotificationClient.DISPLAY_TICKS / 2F,
                    width, top + layout.height());
        } finally {
            graphics.pose().popPose();
        }
    }

    private static Card cachedLayout(Font font, TaskNotificationClient.Notification notification, int width) {
        CachedCard cached = LAYOUTS.get(notification);
        if (cached == null || cached.width() != width) {
            Card layout = layout(font, notification, width);
            if (LAYOUTS.size() > 512) {
                LAYOUTS.clear();
            }
            cached = new CachedCard(width, layout);
            LAYOUTS.put(notification, cached);
        }
        return cached.card();
    }

    private static int contentWidth(Font font, TaskNotificationClient.Notification notification, int maximum) {
        String value = valueText(notification);
        int amount = value.isEmpty() ? 0 : Math.round(font.width(value) * VALUE_SCALE) + 8
                + (valueHasGlyph(notification) ? VALUE_GLYPH + 3 : 0);
        int text = Math.max(paragraphWidth(font, titleText(notification), TITLE_SCALE) + amount,
                paragraphWidth(font, contextText(notification), CONTEXT_SCALE));
        return Math.min(maximum, Math.max(176, TEXT_LEFT + text + RIGHT_PAD));
    }

    private static int paragraphWidth(Font font, Component text, float scale) {
        int width = 0;
        for (String line : NotificationPresentation.plainText(text).split("\\R")) {
            width = Math.max(width, Math.round(font.width(line) * scale));
        }
        return width;
    }

    private static Card layout(Font font, TaskNotificationClient.Notification notification, int width) {
        String value = valueText(notification);
        boolean valueIcon = valueHasGlyph(notification);
        int valueWidth = value.isEmpty() ? 0
                : Math.round(font.width(value) * VALUE_SCALE) + (valueIcon ? VALUE_GLYPH + 3 : 0);
        // A long right-hand amount must never squeeze the headline out of the card.
        int titleRoom = Math.max(48, width - TEXT_LEFT - RIGHT_PAD - (value.isEmpty() ? 0 : valueWidth + 8));
        List<String> titles = NotificationPresentation.paragraphs(font, titleText(notification),
                (int) (titleRoom / TITLE_SCALE));
        List<String> contexts = NotificationPresentation.paragraphs(font, contextText(notification),
                (int) ((width - TEXT_LEFT - RIGHT_PAD) / CONTEXT_SCALE));
        return card(titles, contexts, value, valueIcon);
    }

    private static Card card(List<String> titles, List<String> contexts, String value, boolean valueIcon) {
        // Include the larger headline's glyphs without padding with an entire line advance.
        int glyphHeight = Math.round(9 * (contexts.isEmpty() ? TITLE_SCALE : CONTEXT_SCALE));
        int contentHeight = Math.max(0, titles.size() + contexts.size() - 1) * ROW_HEIGHT + glyphHeight
                + (titles.isEmpty() || contexts.isEmpty() ? 0 : CONTEXT_GAP);
        int height = Math.max(MIN_HEIGHT, contentHeight + 2 * VERTICAL_PAD);
        int textTop = Math.max(VERTICAL_PAD, (height - contentHeight) / 2);
        int contextTop = textTop + titles.size() * ROW_HEIGHT + (titles.isEmpty() ? 0 : CONTEXT_GAP);
        return new Card(titles, contexts, textTop, contextTop, value, valueIcon, height);
    }

    /** Headline of the card: the event result, never a generic category label. */
    private static Component titleText(TaskNotificationClient.Notification notification) {
        return switch (notification.kind()) {
            // Task/cash/rank labels are category text; the HUD speaks in sentence case.
            case TASK -> Component.literal(sentenceCase(notification.title()));
            case CASH, RANK_UP, RANK_DOWN -> Component.literal(sentenceCase(notification.completedLabel()));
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
        if (notification.kind() == TaskNotificationClient.Kind.PURCHASE) {
            return NotificationPresentation.plainText(notification.rewardLabel());
        }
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

    /** Muted context line: item provenance, or what a quest paid out. */
    private static Component contextText(TaskNotificationClient.Notification notification) {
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
        StringBuilder text = new StringBuilder(sentenceCase(notification.completedLabel()));
        if (rewards.money() != 0) {
            text.append(CONTEXT_SEPARATOR).append(NotificationPresentation.plainText(
                    Component.translatable(MONEY_TOKEN_KEY,
                            NotificationPresentation.signedNumber(rewards.money()))));
        }
        String items = NotificationPresentation.plainText(rewards.items());
        if (!items.isBlank()) {
            text.append(CONTEXT_SEPARATOR).append(items);
        }
        return Component.literal(text.toString());
    }

    private static void drawCard(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                                 TaskNotificationClient.Notification notification, Card layout,
                                 float remainingTicks, int width, int bottom) {
        float alpha = remainingTicks <= TaskNotificationClient.FADE_TICKS
                ? clamp(remainingTicks / TaskNotificationClient.FADE_TICKS) : 1;
        // Minecraft treats tiny text alpha as unspecified, making it opaque again.
        if (alpha < 0.02F) {
            return;
        }
        int left = FieldHudLayout.MARGIN;
        int right = left + width;
        int top = bottom - layout.height();

        ui.setColor(color(BODY, alpha));
        ui.fillRoundRect(left, top, right, bottom, 4);

        drawSlot(graphics, ui, font, notification, layout, left, top, alpha);
        for (int row = 0; row < layout.titles().size(); row++) {
            text(graphics, font, layout.titles().get(row), left + TEXT_LEFT,
                    top + layout.textTop() + row * ROW_HEIGHT, color(TEXT, alpha), TITLE_SCALE);
        }
        drawValue(graphics, ui, font, layout, right, top, alpha);
        for (int row = 0; row < layout.contexts().size(); row++) {
            text(graphics, font, layout.contexts().get(row), left + TEXT_LEFT,
                    top + layout.contextTop() + row * ROW_HEIGHT, color(MUTED, alpha), CONTEXT_SCALE);
        }
    }

    /**
     * Frameless symbols retain real item models. On a long message the icon stays
     * beside the sender and first line rather than dropping to the card's centre.
     */
    private static void drawSlot(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                                 TaskNotificationClient.Notification notification, Card layout,
                                 int left, int top, float alpha) {
        int slotTop = top + Math.min((layout.height() - SLOT) / 2, layout.textTop() + 6);
        int slotLeft = left + SLOT_INSET;
        var received = notification.receivedItem();
        if (received == null) {
            int inset = (SLOT - SLOT_GLYPH) / 2;
            NotificationPresentation.drawIcon(graphics, ui, notification.kind(),
                    slotLeft + inset, slotTop + inset, SLOT_GLYPH,
                    color(notification.kind() == TaskNotificationClient.Kind.STASH ? STASH : AMBER, alpha));
            return;
        }
        // Quantity is drawn once, outside the item model; keep the real item/NBT appearance.
        var icon = received.stack().copy();
        icon.setCount(1);
        graphics.setColor(1, 1, 1, alpha);
        try {
            GlassItemIcons.renderModel(graphics, font, icon, slotLeft + SLOT / 2, slotTop + SLOT / 2,
                    SLOT - 2, SLOT - 2, 1.0F);
        } finally {
            graphics.setColor(1, 1, 1, 1);
        }
    }

    private static void drawValue(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font, Card layout,
                                  int right, int top, float alpha) {
        if (layout.value().isEmpty()) {
            return;
        }
        float x = right - RIGHT_PAD - font.width(layout.value()) * VALUE_SCALE;
        if (layout.valueIcon()) {
            NotificationPresentation.drawRewardIcon(ui, true, x - VALUE_GLYPH - 3,
                    top + layout.textTop() + 0.5F, VALUE_GLYPH, color(AMBER, alpha));
        }
        text(graphics, font, layout.value(), x, top + layout.textTop(), color(AMBER, alpha), VALUE_SCALE);
    }

    /** Card labels are category text in the language files; the HUD reads as a sentence. */
    private static String sentenceCase(Component component) {
        String text = NotificationPresentation.plainText(component).trim();
        if (text.isEmpty()) {
            return "";
        }
        // Only shouting labels are rewritten; a name that already carries its own case
        // (mixed words, acronyms) is left exactly as the author wrote it.
        boolean shouting = text.chars().noneMatch(Character::isLowerCase);
        if (!shouting) {
            return text;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.substring(0, 1).toUpperCase(Locale.ROOT) + lower.substring(1);
    }

    private static void text(GuiGraphics graphics, Font font, String text,
                              float x, float y, int color, float scale) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0);
            graphics.pose().scale(scale, scale, 1);
            graphics.drawString(font, text, 0, 0, color, true);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static int color(int color, float alpha) {
        return GlassTheme.withAlpha(color, alpha);
    }

    private static float clamp(float value) {
        return Math.max(0, Math.min(1, value));
    }

    private record Card(List<String> titles, List<String> contexts, int textTop, int contextTop,
                        String value, boolean valueIcon, int height) {
    }

    private record CachedCard(int width, Card card) { }
}
