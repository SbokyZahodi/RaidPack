package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

/** Compact tactical glass cards in the shared field HUD coordinates. */
final class NotificationHud {
    private static final int WIDTH = 240;
    private static final int GAP = 6;
    private static final int BOTTOM_GAP = 10;
    private static final int AMBER = GlassTheme.ACCENT;
    private static final int BODY = 0xD9101518;
    private static final int BORDER = 0x99626A6C;
    private static final int TEXT = GlassTheme.TEXT;
    private static final int MUTED = GlassTheme.MUTED;
    private static final float REWARD_SCALE = 0.8F;
    private static final float ITEM_SCALE = 0.75F;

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
            Card layout = layout(font, notification, width);
            if (bottom - layout.height() < 40) {
                break;
            }
            drawCard(graphics, ui, font, notification, layout,
                    displayed.remainingTicks() - partialTick, width, bottom);
            bottom -= layout.height() + GAP;
        }
    }

    private static Card layout(Font font, TaskNotificationClient.Notification notification, int width) {
        float titleScale = 0.9F;
        Component title = notification.title();
        if (notification.kind() == TaskNotificationClient.Kind.TASK) {
            // Task templates are uppercase on the PDA board; the HUD uses sentence case.
            String text = NotificationPresentation.plainText(title).toLowerCase(Locale.ROOT);
            if (!text.isEmpty()) {
                title = Component.literal(text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1));
            }
        }
        var received = notification.receivedItem();
        int titleWidth = received == null ? width - 50
                : width - 74 - Math.round(font.width("+" + received.stack().getCount()) * 0.9F);
        List<String> titles = NotificationPresentation.lines(font, title,
                (int) (titleWidth / titleScale), 2);
        int titleBottom = (hasCaption(notification) ? 17 : 11) + titles.size() * 11;
        var rewards = notification.taskRewards();
        if (rewards == null) {
            List<String> details = received == null ? List.of()
                    : NotificationPresentation.lines(font, received.detail(),
                    (int) ((width - 62) / ITEM_SCALE), 2);
            int detailTop = 10 + titles.size() * 11 + 3;
            int height = received == null ? titleBottom + 8
                    : Math.max(46, detailTop + details.size() * 9 + 9);
            return new Card(titles, titleScale, "", "", details, false, 0, detailTop, height);
        }
        String reputation = NotificationPresentation.plainText(rewards.reputation());
        String money = NotificationPresentation.plainText(rewards.money());
        int contentWidth = width - 20;
        float rewardWidth = tokenWidth(font, reputation) + 14 + tokenWidth(font, money);
        boolean stacked = rewardWidth > contentWidth;
        int rewardTop = titleBottom + 10;
        int rewardBottom = rewardTop + (stacked ? 27 : 11);
        List<String> items = NotificationPresentation.lines(font, rewards.items(),
                (int) ((width - 38) / ITEM_SCALE), 2);
        int itemTop = rewardBottom + 7;
        int height = items.isEmpty() ? rewardBottom + 8 : itemTop + items.size() * 9 + 8;
        return new Card(titles, titleScale, reputation, money, items, stacked, rewardTop, itemTop, height);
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
        int accent = AMBER;
        float offset = 1 - entrance;
        int left = FieldHudLayout.MARGIN - Math.round(8 * offset * offset * offset);
        int right = left + width;
        int top = bottom - layout.height();

        ui.setColor(color(BODY, alpha));
        ui.fillRoundRect(left, top, right, bottom, 4);
        ui.setColor(color(BORDER, alpha));
        ui.setStrokeWidth(1);
        ui.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, 4);

        if (notification.receivedItem() != null) {
            drawReceivedItem(graphics, ui, font, notification.receivedItem(), layout,
                    left, top, right, alpha);
            return;
        }

        int iconTop = notification.taskRewards() == null ? top + (layout.height() - 18) / 2 : top + 10;
        NotificationPresentation.drawIcon(ui, notification.kind(), left + 10, iconTop,
                18, color(accent, alpha));
        int textLeft = left + 38;
        if (hasCaption(notification)) {
            String caption = NotificationPresentation.fit(font,
                    notification.completedLabel().getString().toUpperCase(Locale.ROOT),
                    (int) ((width - 50) / 0.65F));
            text(graphics, font, caption, textLeft, top + 7, color(MUTED, alpha), 0.65F);
        }
        int titleTop = hasCaption(notification) ? 17 : 11;
        for (int row = 0; row < layout.titles().size(); row++) {
            text(graphics, font, layout.titles().get(row), textLeft, top + titleTop + row * 11,
                    color(TEXT, alpha), layout.titleScale());
        }

        if (notification.taskRewards() != null) {
            float rewardY = top + layout.rewardTop();
            float reputationWidth = tokenWidth(font, layout.reputation());
            float moneyX = layout.stacked() ? left + 10 : left + 10 + reputationWidth + 14;
            float moneyY = rewardY + (layout.stacked() ? 16 : 0);
            token(graphics, ui, font, layout.reputation(), true, left + 10, rewardY,
                    layout.stacked() ? width - 20 : reputationWidth, accent, alpha);
            token(graphics, ui, font, layout.money(), false, moneyX, moneyY,
                    right - 10 - moneyX, accent, alpha);
            if (!layout.items().isEmpty()) {
                PdaGlyphs.draw(ui, PdaGlyphs.Icon.CRATE, left + 10, top + layout.itemTop(),
                        10, color(MUTED, alpha));
                for (int row = 0; row < layout.items().size(); row++) {
                    text(graphics, font, layout.items().get(row), left + 28,
                            top + layout.itemTop() + row * 9, color(MUTED, alpha), ITEM_SCALE);
                }
            }
        }
    }

    private static boolean hasCaption(TaskNotificationClient.Notification notification) {
        return notification.kind() == TaskNotificationClient.Kind.TASK
                || notification.kind() == TaskNotificationClient.Kind.CASH;
    }

    private static void drawReceivedItem(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                                         TaskNotificationClient.ReceivedItem received, Card layout,
                                         int left, int top, int right, float alpha) {
        int iconTop = top + (layout.height() - 30) / 2;
        ui.setColor(color(0xDA212A2C, alpha));
        ui.fillRoundRect(left + 10, iconTop, left + 40, iconTop + 30, 3);
        // Quantity is drawn once, outside the item model; keep the real item/NBT appearance.
        var icon = received.stack().copy();
        icon.setCount(1);
        graphics.setColor(1, 1, 1, alpha);
        try {
            GlassItemIcons.renderModel(graphics, font, icon, left + 25, iconTop + 15, 28, 28);
        } finally {
            graphics.setColor(1, 1, 1, 1);
        }
        for (int row = 0; row < layout.titles().size(); row++) {
            text(graphics, font, layout.titles().get(row), left + 50, top + 10 + row * 11,
                    color(TEXT, alpha), layout.titleScale());
        }
        String quantity = "+" + received.stack().getCount();
        text(graphics, font, quantity, right - 12 - font.width(quantity) * 0.9F, top + 10,
                color(AMBER, alpha), 0.9F);
        for (int row = 0; row < layout.items().size(); row++) {
            text(graphics, font, layout.items().get(row), left + 50,
                    top + layout.itemTop() + row * 9, color(MUTED, alpha), ITEM_SCALE);
        }
    }

    private static float tokenWidth(Font font, String label) {
        return 17 + font.width(label) * REWARD_SCALE;
    }

    private static void token(GuiGraphics graphics, ExtendedGuiGraphics ui, Font font,
                               String label, boolean reputation, float x, float y,
                               float width, int accent, float alpha) {
        NotificationPresentation.drawRewardIcon(ui, reputation, x, y, 11, color(accent, alpha));
        String fitted = NotificationPresentation.fit(font, label, (int) ((width - 17) / REWARD_SCALE));
        text(graphics, font, fitted, x + 17, y + 0.5F, color(TEXT, alpha), REWARD_SCALE);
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

    private record Card(List<String> titles, float titleScale, String reputation, String money,
                        List<String> items, boolean stacked, int rewardTop, int itemTop, int height) {
    }
}
