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
 * <p>Every kind reuses the received-item card anatomy: a 30 px slot on the left,
 * an ivory title, an optional amber value on the right and a muted context line
 * under the title. A kind only changes the slot symbol and which text slots it
 * fills, so the stack reads as one instrument instead of six card styles.</p>
 */
final class NotificationHud {
    private static final int WIDTH = 240;
    private static final int GAP = 6;
    private static final int BOTTOM_GAP = 10;
    /** Received-item slot geometry; every kind aligns to the same box. */
    private static final int SLOT = 30;
    private static final int SLOT_INSET = 10;
    private static final int SLOT_RADIUS = 3;
    private static final int SLOT_GLYPH = 18;
    private static final int TEXT_LEFT = SLOT_INSET + SLOT + 10;
    private static final int RIGHT_PAD = 12;
    private static final int MIN_HEIGHT = 46;
    private static final float TITLE_SCALE = 0.9F;
    private static final float CONTEXT_SCALE = 0.75F;
    private static final float VALUE_SCALE = 0.9F;
    private static final int VALUE_GLYPH = 9;
    private static final String CONTEXT_SEPARATOR = " • ";
    private static final String MONEY_TOKEN_KEY = "pda.examplemod.notification.money_token";
    private static final int AMBER = GlassTheme.ACCENT;
    private static final int BODY = 0xD9101518;
    private static final int BORDER = 0x99626A6C;
    private static final int SLOT_FILL = 0xDA212A2C;
    private static final int TEXT = GlassTheme.TEXT;
    private static final int MUTED = GlassTheme.MUTED;
    /** Text layouts are identical every frame; only width can change. */
    private static final java.util.IdentityHashMap<TaskNotificationClient.Notification, Card> LAYOUTS =
            new java.util.IdentityHashMap<>();
    private static int layoutWidth = -1;

    private NotificationHud() {
    }

    static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                      int screenWidth, int stackAnchorTop, float partialTick) {
        List<TaskNotificationClient.DisplayedNotification> notifications = TaskNotificationClient.notifications();
        int width = Math.min(WIDTH, screenWidth - 2 * FieldHudLayout.MARGIN);
        if (width < 120) {
            return;
        }
        int bottom = stackAnchorTop - BOTTOM_GAP;
        for (int index = notifications.size() - 1; index >= 0; index--) {
            var displayed = notifications.get(index);
            var notification = displayed.notification();
            Card layout = cachedLayout(font, notification, width);
            if (bottom - layout.height() < 40) {
                break;
            }
            drawCard(graphics, ui, font, notification, layout,
                    displayed.remainingTicks() - partialTick, width, bottom);
            bottom -= layout.height() + GAP;
        }
    }

    private static Card cachedLayout(Font font, TaskNotificationClient.Notification notification, int width) {
        if (layoutWidth != width) {
            layoutWidth = width;
            LAYOUTS.clear();
        }
        Card layout = LAYOUTS.get(notification);
        if (layout == null) {
            layout = layout(font, notification, width);
            if (LAYOUTS.size() > 32) {
                LAYOUTS.clear();
            }
            LAYOUTS.put(notification, layout);
        }
        return layout;
    }

    private static Card layout(Font font, TaskNotificationClient.Notification notification, int width) {
        String value = valueText(notification);
        boolean valueIcon = valueHasGlyph(notification);
        int valueWidth = value.isEmpty() ? 0
                : Math.round(font.width(value) * VALUE_SCALE) + (valueIcon ? VALUE_GLYPH + 3 : 0);
        // A long right-hand amount must never squeeze the headline out of the card.
        int titleRoom = Math.max(48, width - TEXT_LEFT - RIGHT_PAD - (value.isEmpty() ? 0 : valueWidth + 8));
        List<String> titles = NotificationPresentation.lines(font, titleText(notification),
                (int) (titleRoom / TITLE_SCALE), 2);
        List<String> contexts = NotificationPresentation.lines(font, contextText(notification),
                (int) ((width - TEXT_LEFT - RIGHT_PAD) / CONTEXT_SCALE), 2);
        int titleBottom = 10 + titles.size() * 11;
        int height = contexts.isEmpty()
                ? Math.max(MIN_HEIGHT, titleBottom + 9)
                : Math.max(MIN_HEIGHT, titleBottom + 3 + contexts.size() * 9 + 9);
        // Short cards (one line, no context) keep the text block on the slot's axis
        // instead of pinning it to the top edge; tall cards land at the same 10.
        int contentHeight = titles.size() * 11
                + (contexts.isEmpty() ? 0 : 3 + contexts.size() * 9);
        int textTop = Math.max(6, (height - contentHeight) / 2 + 1);
        int contextTop = textTop + titles.size() * 11 + 3;
        return new Card(titles, contexts, textTop, contextTop, value, valueIcon, height);
    }

    /** Headline of the card: the event result, never a generic category label. */
    private static Component titleText(TaskNotificationClient.Notification notification) {
        return switch (notification.kind()) {
            // Task and cash labels are uppercase category text; the HUD speaks in sentence case.
            case TASK -> Component.literal(sentenceCase(notification.title()));
            case CASH -> Component.literal(sentenceCase(notification.completedLabel()));
            default -> notification.title();
        };
    }

    /** Amber right-hand value: quantity for items, rating for tasks, amount for cash. */
    private static String valueText(TaskNotificationClient.Notification notification) {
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
        if (notification.kind() == TaskNotificationClient.Kind.RADIO) {
            return notification.rewardLabel();
        }
        var received = notification.receivedItem();
        if (received != null) {
            return received.detail();
        }
        var rewards = notification.taskRewards();
        if (rewards == null) {
            return Component.empty();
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
        float entrance = clamp((TaskNotificationClient.DISPLAY_TICKS - remainingTicks)
                / TaskNotificationClient.FADE_TICKS);
        float alpha = remainingTicks <= TaskNotificationClient.FADE_TICKS
                ? clamp(remainingTicks / TaskNotificationClient.FADE_TICKS) : entrance;
        // Minecraft treats tiny text alpha as unspecified, making it opaque again.
        if (alpha < 0.02F) {
            return;
        }
        float offset = 1 - entrance;
        int left = FieldHudLayout.MARGIN - Math.round(8 * offset * offset * offset);
        int right = left + width;
        int top = bottom - layout.height();

        ui.setColor(color(BODY, alpha));
        ui.fillRoundRect(left, top, right, bottom, 4);
        ui.setColor(color(BORDER, alpha));
        ui.setStrokeWidth(1);
        ui.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, 4);

        drawSlot(graphics, ui, font, notification, layout, left, top, alpha);
        for (int row = 0; row < layout.titles().size(); row++) {
            text(graphics, font, layout.titles().get(row), left + TEXT_LEFT,
                    top + layout.textTop() + row * 11, color(TEXT, alpha), TITLE_SCALE);
        }
        drawValue(graphics, ui, font, layout, right, top, alpha);
        for (int row = 0; row < layout.contexts().size(); row++) {
            text(graphics, font, layout.contexts().get(row), left + TEXT_LEFT,
                    top + layout.contextTop() + row * 9, color(MUTED, alpha), CONTEXT_SCALE);
        }
    }

    /**
     * Left symbol box shared by all kinds. Received items keep their real model,
     * other kinds show one amber mark, so the card silhouette stays identical.
     */
    private static void drawSlot(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                                 TaskNotificationClient.Notification notification, Card layout,
                                 int left, int top, float alpha) {
        int slotTop = top + (layout.height() - SLOT) / 2;
        int slotLeft = left + SLOT_INSET;
        ui.setColor(color(SLOT_FILL, alpha));
        ui.fillRoundRect(slotLeft, slotTop, slotLeft + SLOT, slotTop + SLOT, SLOT_RADIUS);
        var received = notification.receivedItem();
        if (received == null) {
            int inset = (SLOT - SLOT_GLYPH) / 2;
            NotificationPresentation.drawIcon(ui, notification.kind(),
                    slotLeft + inset, slotTop + inset, SLOT_GLYPH, color(AMBER, alpha));
            return;
        }
        // Quantity is drawn once, outside the item model; keep the real item/NBT appearance.
        var icon = received.stack().copy();
        icon.setCount(1);
        graphics.setColor(1, 1, 1, alpha);
        try {
            GlassItemIcons.renderModel(graphics, font, icon, slotLeft + SLOT / 2, slotTop + SLOT / 2,
                    SLOT - 2, SLOT - 2);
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
            graphics.drawString(font, text, 0, 0, color, false);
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
}
