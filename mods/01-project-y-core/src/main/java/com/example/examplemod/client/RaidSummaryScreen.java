package com.example.examplemod.client;

import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.example.examplemod.pda.QuestRewardTable;
import com.example.examplemod.pda.RaidSummary;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Read-only Modern UI report; closing or reopening it never requests rewards. */
public final class RaidSummaryScreen extends Screen {
    private static final int DESIGN_WIDTH = 872;
    private static final int DESIGN_HEIGHT = 491;
    private static final int LEFT = 80;
    private static final int RIGHT = 792;
    private static final int TOP = 32;
    private static final int BOTTOM = 459;
    private static final int CONTENT_LEFT = 104;
    private static final int CONTENT_RIGHT = 768;
    private static final int LIST_TOP = 202;
    private static final int LIST_BOTTOM = 396;
    private static final int BUTTON_LEFT = 562;
    private static final int BUTTON_TOP = 414;
    private static final int BUTTON_BOTTOM = 443;
    private static final int AMBER = FieldHudArt.AMBER;
    private static final int TEAL = 0xFF8DBBC0;
    private static final int DANGER = GlassTheme.DANGER;

    private final RaidSummary summary;
    private final Screen parent;
    private List<Row> rows = List.of();
    private int contentHeight;
    private int scroll;
    private float scale;
    private float originX;
    private float originY;

    public RaidSummaryScreen(RaidSummary summary, Screen parent) {
        super(label("title"));
        this.summary = summary;
        this.parent = parent;
    }

    @Override
    protected void init() {
        scale = Math.min(width / (float) DESIGN_WIDTH, height / (float) DESIGN_HEIGHT);
        originX = (width - DESIGN_WIDTH * scale) / 2;
        originY = (height - DESIGN_HEIGHT * scale) / 2;
        rows = buildRows();
        contentHeight = rows.stream().mapToInt(Row::height).sum();
        scroll = Math.min(scroll, maxScroll());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        GlassTheme.drawBackdrop(graphics, width, height);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0);
        graphics.pose().scale(scale, scale, 1);
        try {
            ExtendedGuiGraphics ui = new ExtendedGuiGraphics(graphics);
            int accent = summary.outcome() == RaidSummary.Outcome.EXTRACTED ? AMBER
                    : summary.outcome() == RaidSummary.Outcome.FAILED ? DANGER : TEAL;
            ui.setColor(0xE0101614);
            ui.fillRoundRect(LEFT, TOP, RIGHT, BOTTOM, 7);
            ui.setColor(GlassTheme.withAlpha(accent, 0.3F));
            ui.strokeRoundRect(LEFT, TOP, RIGHT, BOTTOM, 7);
            text(graphics, label("title"), CONTENT_LEFT, 48, accent, 0.8F);
            text(graphics, label("outcome." + summary.outcome().name().toLowerCase(Locale.ROOT)),
                    CONTENT_LEFT, 65, GlassTheme.TEXT, 1.5F);
            textRight(graphics, Component.translatable("pda.examplemod.raid." + summary.locationId() + ".name"),
                    CONTENT_RIGHT, 48, GlassTheme.MUTED, 0.8F);
            Component reason = summary.reason().isBlank() ? label("returned") : summary.reasonComponent();
            List<String> reasons = NotificationPresentation.lines(font, reason, 830, 2);
            for (int index = 0; index < reasons.size(); index++) {
                text(graphics, Component.literal(reasons.get(index)), CONTENT_LEFT, 91 + index * 10,
                        GlassTheme.MUTED, 0.75F);
            }

            metric(graphics, ui, CONTENT_LEFT, 350, label("money"), money(summary.totalMoney()), accent);
            metric(graphics, ui, 362, 556, label("rating"),
                    Component.literal(NotificationPresentation.signedNumber(summary.totalRating())), accent);
            metric(graphics, ui, 568, CONTENT_RIGHT, label("completed"),
                    Component.literal(Integer.toString(summary.tasks().size())), accent);
            text(graphics, label("money_sources", number(summary.questMoney()), number(summary.cashMoney())),
                    CONTENT_LEFT + 12, 173, GlassTheme.MUTED, 0.65F);
            text(graphics, label(summary.outcome() == RaidSummary.Outcome.FAILED ? "failed_tasks" : "remaining_tasks",
                            summary.remainingTasks()), 580, 173, GlassTheme.MUTED, 0.65F);

            drawRows(graphics, ui);
            text(graphics, label(maxScroll() > 0 ? "controls_scroll" : "controls"),
                    CONTENT_LEFT, 424, GlassTheme.MUTED, 0.75F);
            boolean hovered = inside((mouseX - originX) / scale, (mouseY - originY) / scale,
                    BUTTON_LEFT, BUTTON_TOP, CONTENT_RIGHT, BUTTON_BOTTOM);
            ui.setColor(hovered ? 0xB3303B34 : 0xA51D2722);
            ui.fillRoundRect(BUTTON_LEFT, BUTTON_TOP, CONTENT_RIGHT, BUTTON_BOTTOM, 4);
            ui.setColor(GlassTheme.withAlpha(accent, hovered ? 0.8F : 0.4F));
            ui.strokeRoundRect(BUTTON_LEFT, BUTTON_TOP, CONTENT_RIGHT, BUTTON_BOTTOM, 4);
            Component close = label("close");
            text(graphics, close, (BUTTON_LEFT + CONTENT_RIGHT - font.width(close) * 0.9F) / 2,
                    424, GlassTheme.TEXT, 0.9F);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void metric(GuiGraphics graphics, ExtendedGuiGraphics ui, int left, int right,
                         Component caption, Component value, int accent) {
        ui.setColor(0x8041493E);
        ui.fillRoundRect(left, 119, right, 190, 4);
        ui.setColor(0xC0141D18);
        ui.fillRoundRect(left + 0.6F, 119.6F, right - 0.6F, 189.4F, 4);
        text(graphics, caption, left + 12, 130, GlassTheme.MUTED, 0.75F);
        float valueScale = Math.min(1.65F, (right - left - 24) / (float) Math.max(1, font.width(value)));
        text(graphics, value, left + 12, 148, accent, valueScale);
    }

    private void drawRows(GuiGraphics graphics, ExtendedGuiGraphics ui) {
        graphics.enableScissor((int) Math.floor(originX + CONTENT_LEFT * scale),
                (int) Math.floor(originY + LIST_TOP * scale),
                (int) Math.ceil(originX + CONTENT_RIGHT * scale),
                (int) Math.ceil(originY + LIST_BOTTOM * scale));
        try {
            int y = LIST_TOP - scroll;
            for (Row row : rows) {
                if (y + row.height() > LIST_TOP && y < LIST_BOTTOM) {
                    if (row.icon() != null) {
                        PdaGlyphs.draw(ui, row.icon(), CONTENT_LEFT + 2, y + 1, 11, row.color());
                    }
                    text(graphics, row.text(), CONTENT_LEFT + (row.indented() ? 22 : 0), y,
                            row.color(), row.scale());
                }
                y += row.height();
            }
        } finally {
            graphics.disableScissor();
        }
        if (maxScroll() > 0) {
            int viewport = LIST_BOTTOM - LIST_TOP;
            float thumb = Math.max(18, viewport * viewport / (float) contentHeight);
            float top = LIST_TOP + (viewport - thumb) * scroll / maxScroll();
            ui.setColor(GlassTheme.LINE);
            ui.fillRoundRect(CONTENT_RIGHT - 2, LIST_TOP, CONTENT_RIGHT, LIST_BOTTOM, 1);
            ui.setColor(GlassTheme.MUTED);
            ui.fillRoundRect(CONTENT_RIGHT - 2, top, CONTENT_RIGHT, top + thumb, 1);
        }
    }

    private List<Row> buildRows() {
        List<Row> result = new ArrayList<>();
        add(result, label("tasks"), AMBER, 0.8F, 22, null, false);
        if (summary.tasks().isEmpty()) {
            add(result, label("no_tasks"), GlassTheme.MUTED, 0.85F, 24, null, false);
        }
        for (var task : summary.tasks()) {
            wrapped(result, Component.translatable(task.titleKey()), GlassTheme.TEXT, 0.9F,
                    PdaGlyphs.Icon.CHECK);
            // The issuing channel opens the reward line; reputation appears only
            // when the completed quest actually granted it (capped saves show 0).
            var faction = Component.translatable(ProjectYPdaCatalog.factionNameKey(task.factionId()));
            var detail = Component.empty();
            if (task.reputationDelta() > 0) {
                detail.append(label("task_reputation",
                        NotificationPresentation.signedNumber(task.reputationDelta()), faction));
            } else {
                detail.append(faction);
            }
            detail.append("  •  ").append(label("task_reward",
                    NotificationPresentation.signedNumber(task.ratingDelta()),
                    NotificationPresentation.signedNumber(task.moneyDelta())));
            wrapped(result, detail, GlassTheme.MUTED, 0.75F, null);
            if (!task.items().isEmpty()) {
                var items = Component.empty();
                for (var item : task.items()) {
                    if (!items.getString().isBlank()) {
                        items.append("  •  ");
                    }
                    items.append(QuestRewardTable.displayName(item.catalogId()));
                    if (item.count() > 1) {
                        items.append(" ×" + item.count());
                    }
                }
                wrapped(result, items, GlassTheme.MUTED, 0.75F, PdaGlyphs.Icon.CRATE);
            }
            add(result, Component.empty(), GlassTheme.MUTED, 1, 10, null, false);
        }
        add(result, label("rating"), AMBER, 0.8F, 22, null, false);
        wrapped(result, label("rating_change", number(summary.ratingBefore()), number(summary.ratingAfter()),
                        Component.translatable(com.example.examplemod.pda.RatingProgression
                                .rankFor(summary.ratingAfter()).titleKey())),
                GlassTheme.TEXT, 0.85F, PdaGlyphs.Icon.CONTACT);
        return List.copyOf(result);
    }

    private void wrapped(List<Row> result, Component text, int color, float textScale, PdaGlyphs.Icon icon) {
        List<String> lines = NotificationPresentation.lines(font, text,
                (int) ((CONTENT_RIGHT - CONTENT_LEFT - 36) / textScale), Integer.MAX_VALUE);
        for (int index = 0; index < lines.size(); index++) {
            add(result, Component.literal(lines.get(index)), color, textScale, 13,
                    index == 0 ? icon : null, true);
        }
    }

    private static void add(List<Row> result, Component text, int color, float scale, int height,
                             PdaGlyphs.Icon icon, boolean indented) {
        result.add(new Row(text, color, scale, height, icon, indented));
    }

    private int maxScroll() {
        return Math.max(0, contentHeight - (LIST_BOTTOM - LIST_TOP));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (delta != 0) {
            scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.signum(delta) * 30));
        }
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && inside((mouseX - originX) / scale,
                (mouseY - originY) / scale, BUTTON_LEFT, BUTTON_TOP, CONTENT_RIGHT, BUTTON_BOTTOM)) {
            ProjectYUiSounds.click();
            onClose();
        }
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            onClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
            scroll = Math.max(0, Math.min(maxScroll(), scroll + (key == GLFW.GLFW_KEY_UP ? -30 : 30)));
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static boolean inside(double x, double y, int left, int top, int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    private static Component label(String suffix, Object... values) {
        return Component.translatable("raid.examplemod.summary." + suffix, values);
    }

    private static String number(long value) {
        return String.format(Locale.ROOT, "%,d", value).replace(',', ' ');
    }

    private static Component money(long value) {
        return Component.translatable("pda.examplemod.notification.money_token",
                NotificationPresentation.signedNumber(value));
    }

    private void textRight(GuiGraphics graphics, Component text, float right, float y, int color, float textScale) {
        text(graphics, text, right - font.width(text) * textScale, y, color, textScale);
    }

    private void text(GuiGraphics graphics, Component text, float x, float y, int color, float textScale) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0);
            graphics.pose().scale(textScale, textScale, 1);
            graphics.drawString(font, text, 0, 0, color, false);
        } finally {
            graphics.pose().popPose();
        }
    }

    private record Row(Component text, int color, float scale, int height,
                       PdaGlyphs.Icon icon, boolean indented) {
    }
}
