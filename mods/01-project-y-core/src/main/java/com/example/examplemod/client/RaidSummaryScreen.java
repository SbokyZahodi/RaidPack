package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.pda.RaidSummary;
import com.example.examplemod.pda.RatingProgression;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.example.examplemod.client.NotificationPresentation.groupedNumber;
import static com.example.examplemod.client.NotificationPresentation.signedNumber;

/** Read-only Modern UI report; closing or reopening it never requests rewards. */
public final class RaidSummaryScreen extends Screen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;
    private static final int LEFT = 199;
    private static final int RIGHT = 761;
    private static final int PADDING_X = 24;
    private static final int CONTENT_LEFT = LEFT + PADDING_X;
    private static final int CONTENT_RIGHT = RIGHT - PADDING_X;
    private static final int CONTENT_WIDTH = CONTENT_RIGHT - CONTENT_LEFT;
    private static final int RANK_LEFT = CONTENT_LEFT;
    private static final int RANK_RIGHT = CONTENT_LEFT + 266;
    private static final int RIGHT_COL_LEFT = RANK_RIGHT + 12;
    private static final int RIGHT_COL_RIGHT = CONTENT_RIGHT;
    private static final int METRIC_GAP = 10;
    private static final int METRIC_WIDTH = (RIGHT_COL_RIGHT - RIGHT_COL_LEFT - METRIC_GAP) / 2;
    private static final int METRICS_HEIGHT = 100;
    private static final int BODY_GAP = 12;
    private static final int BUTTON_HEIGHT = 38;
    private static final int BODY_CONTENT_HEIGHT = METRICS_HEIGHT + BODY_GAP + BUTTON_HEIGHT;
    private static final int BODY_PADDING_TOP = 16;
    private static final int BODY_PADDING_BOTTOM = 20;
    private static final int BODY_HEIGHT = BODY_PADDING_TOP + BODY_CONTENT_HEIGHT + BODY_PADDING_BOTTOM;
    private static final float REASON_SCALE = 1.3F;
    private static final int CELL_FILL = 0x9E101518;
    private static final int CORNER_TICK = 0x5CC3B796;
    private static final int TRACK_FILL = 0xFF2C3336;
    private static final int ACCENT = FieldInventoryTheme.ACCENT;
    private static final int DANGER = GlassTheme.DANGER;
    private static final int AMBER_GRAIN_WIDTH = 468;
    private static final int AMBER_GRAIN_HEIGHT = 78;

    private static final Map<String, LocationArt> LOCATION_ART = Map.of(
            "agroprom", new LocationArt(new ResourceLocation(ExampleMod.MODID, "textures/gui/raid/raid_agroprom.png"), 960, 540),
            "svalka", new LocationArt(new ResourceLocation(ExampleMod.MODID, "textures/gui/raid/raid_svalka.png"), 1280, 720),
            "kishka", new LocationArt(new ResourceLocation(ExampleMod.MODID, "textures/gui/raid/raid_kishka.png"), 512, 512)
    );

    private final RaidSummary summary;
    private final Screen parent;
    private List<String> reasons = List.of();
    private float scale;
    private float originX;
    private float originY;
    private int panelTop;
    private int headerBottom;
    private int panelBottom;
    private int bodyTop;
    private int bodyBottom;
    private int buttonTop;
    private int buttonBottom;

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
        reasons = NotificationPresentation.lines(font, summary.reasonComponent(),
                (int) (CONTENT_WIDTH / REASON_SCALE), 2);
        int headerHeight = reasons.isEmpty() ? 84 : (reasons.size() == 1 ? 102 : 116);
        panelTop = (DESIGN_HEIGHT - (headerHeight + BODY_HEIGHT)) / 2;
        headerBottom = panelTop + headerHeight;
        panelBottom = headerBottom + BODY_HEIGHT;
        bodyTop = headerBottom + BODY_PADDING_TOP;
        bodyBottom = bodyTop + BODY_CONTENT_HEIGHT;
        buttonTop = bodyTop + METRICS_HEIGHT + BODY_GAP;
        buttonBottom = bodyBottom;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        GlassTheme.drawBackdrop(graphics, width, height);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0);
        graphics.pose().scale(scale, scale, 1);
        try {
            ExtendedGuiGraphics ui = new ExtendedGuiGraphics(graphics);
            FieldInventoryTheme.panel(graphics, ui, LEFT, panelTop, RIGHT, panelBottom);
            drawHeaderArt(graphics);
            graphics.fill(LEFT + 1, headerBottom, RIGHT - 1, headerBottom + 1, FieldInventoryTheme.DIVIDER);
            drawHeader(graphics, ui);
            drawRankCard(graphics, ui);
            drawMetrics(graphics, ui);
            drawContinue(graphics, ui, isOverContinue(mouseX, mouseY));
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawHeaderArt(GuiGraphics graphics) {
        LocationArt art = LOCATION_ART.get(summary.locationId());
        if (art == null) return;
        int artLeft = LEFT + 140;
        int artTop = panelTop + 2;
        int artRight = RIGHT - 6;
        int artWidth = artRight - artLeft;
        int artHeight = headerBottom - artTop;
        if (artWidth <= 0 || artHeight <= 0) return;

        int srcWidth = art.width();
        int srcHeight = Math.min(art.height(), Math.max(1, Math.round(srcWidth * (artHeight / (float) artWidth))));
        int srcY = Math.max(0, Math.min(art.height() - srcHeight, Math.round((art.height() - srcHeight) * 0.44F)));

        graphics.flush();
        graphics.enableScissor(
                Math.max(0, Math.round(originX + artLeft * scale)),
                Math.max(0, Math.round(originY + artTop * scale)),
                Math.min(width, Math.round(originX + artRight * scale)),
                Math.min(height, Math.round(originY + headerBottom * scale)));
        try {
            SmoothGuiTextures.drawTinted(graphics, art.texture(), 0.78F, 0.80F, 0.82F, 0.54F, () ->
                    graphics.blit(art.texture(), artLeft, artTop, artWidth, artHeight,
                            0, srcY, srcWidth, srcHeight, art.width(), art.height()));
            drawHorizontalFade(graphics, artLeft, artTop, artRight, headerBottom, 0xFF1A2125, 0x381A2125);
            graphics.fillGradient(artLeft, artTop, artRight, headerBottom, 0x181A2125, 0xEA1A2125);
            graphics.flush();
        } finally {
            graphics.disableScissor();
        }
    }

    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics ui) {
        text(graphics, label("title"), CONTENT_LEFT, panelTop + 25, ACCENT, 1.05F);

        var location = Component.translatable("pda.examplemod.raid." + summary.locationId() + ".name");
        location = Component.literal(location.getString().toUpperCase(Locale.ROOT));
        float locationScale = fittingScale(location, 1.05F, 130);
        int chipWidth = Math.round(30 + font.width(location) * locationScale);
        int chipLeft = CONTENT_RIGHT - chipWidth;
        int chipTop = panelTop + 17;
        int chipBottom = panelTop + 36;
        GlassTheme.fillRoundRect(ui, chipLeft, chipTop, CONTENT_RIGHT, chipBottom, 0xB8101518, 3.0F);
        ui.setColor(FieldInventoryTheme.CELL_BORDER);
        ui.setStrokeWidth(0.65F);
        ui.strokeRoundRect(chipLeft + 0.5F, chipTop + 0.5F, CONTENT_RIGHT - 0.5F, chipBottom - 0.5F, 3.0F);
        PdaGlyphs.draw(ui, PdaGlyphs.Icon.MAP, chipLeft + 7, chipTop + 4, 11, FieldInventoryTheme.MUTED);
        text(graphics, location, chipLeft + 22, (chipTop + chipBottom) / 2.0F, FieldInventoryTheme.TEXT, locationScale);

        var outcome = label("outcome." + summary.outcome().name().toLowerCase(Locale.ROOT))
                .withStyle(style -> style.withBold(true));
        int titleColor = switch (summary.outcome()) {
            case FAILED -> DANGER;
            case ABORTED -> FieldInventoryTheme.MUTED;
            case EXTRACTED -> FieldInventoryTheme.TEXT;
        };
        text(graphics, outcome, CONTENT_LEFT, panelTop + 55, titleColor,
                fittingScale(outcome, 3.05F, CONTENT_WIDTH));
        for (int index = 0; index < reasons.size(); index++) {
            text(graphics, Component.literal(reasons.get(index)), CONTENT_LEFT, panelTop + 80 + index * 14,
                    FieldInventoryTheme.MUTED, REASON_SCALE);
        }
    }

    private void drawRankCard(GuiGraphics graphics, ExtendedGuiGraphics ui) {
        drawCellCard(graphics, ui, RANK_LEFT, bodyTop, RANK_RIGHT, bodyBottom);

        RatingProgression.Rank rank = RatingProgression.rankFor(summary.ratingAfter());
        PdaRankIcons.draw(graphics, rank, RANK_LEFT + 14, bodyTop + 15, 60);

        int infoLeft = RANK_LEFT + 86;
        int infoMaxWidth = RANK_RIGHT - 14 - infoLeft;
        text(graphics, label("rank_and_rating"), infoLeft, bodyTop + 29, 0xFF9AA3A2,
                fittingScale(label("rank_and_rating"), 1.0F, infoMaxWidth));

        var rankTitle = Component.translatable(rank.titleKey()).withStyle(style -> style.withBold(true));
        int delta = summary.totalRating();
        var deltaText = Component.literal(delta == 0 ? "0" : signedNumber(delta))
                .withStyle(style -> style.withBold(true));
        float combinedWidth = font.width(rankTitle) + font.width(deltaText) + 5.0F;
        float rankScale = Math.min(1.85F, infoMaxWidth / Math.max(1.0F, combinedWidth));
        text(graphics, rankTitle, infoLeft, bodyTop + 52, ACCENT, rankScale);
        float deltaLeft = infoLeft + font.width(rankTitle) * rankScale + 8.0F;
        text(graphics, deltaText, deltaLeft, bodyTop + 52, delta < 0 ? DANGER : FieldInventoryTheme.TEXT, rankScale);

        int barLeft = RANK_LEFT + 14;
        int barRight = RANK_RIGHT - 14;
        int barWidth = barRight - barLeft;
        var progress = label("rating_progress", groupedNumber(summary.ratingBefore()),
                groupedNumber(summary.ratingAfter()), groupedNumber(RatingProgression.MAX_RATING));
        float progressScale = fittingScale(progress, 1.12F, barWidth * 0.65F);
        float progressLeft = barRight - font.width(progress) * progressScale;
        text(graphics, label("progress"), barLeft, bodyBottom - 31, FieldInventoryTheme.DIM,
                fittingScale(label("progress"), 0.98F, Math.max(1.0F, progressLeft - barLeft - 8)));
        text(graphics, progress, progressLeft, bodyBottom - 31, FieldInventoryTheme.MUTED, progressScale);

        int trackTop = bodyBottom - 19;
        int trackBottom = bodyBottom - 13;
        GlassTheme.fillRoundRect(ui, barLeft, trackTop, barRight, trackBottom, TRACK_FILL, 2.0F);
        int filled = Math.round(barWidth * (summary.ratingAfter() / (float) RatingProgression.MAX_RATING));
        if (filled > 0) {
            GlassTheme.fillRoundRect(ui, barLeft, trackTop, barLeft + Math.max(4, filled), trackBottom, ACCENT, 2.0F);
        }
    }

    private void drawMetrics(GuiGraphics graphics, ExtendedGuiGraphics ui) {
        int metricsBottom = bodyTop + METRICS_HEIGHT;
        long money = summary.totalMoney();
        var income = Component.translatable("pda.examplemod.notification.money_token",
                money == 0 ? "0" : signedNumber(money));
        int moneyColor = money > 0 ? ACCENT : money < 0 ? DANGER : FieldInventoryTheme.TEXT;
        drawMetricCard(graphics, ui, RIGHT_COL_LEFT, bodyTop, RIGHT_COL_LEFT + METRIC_WIDTH, metricsBottom,
                PdaGlyphs.Icon.COIN, label("money"), income, moneyColor);

        int completed = summary.tasks().size();
        long total = (long) completed + Math.max(0, summary.remainingTasks());
        var count = label("completion_count", groupedNumber(completed), groupedNumber(total));
        int secondLeft = RIGHT_COL_LEFT + METRIC_WIDTH + METRIC_GAP;
        drawMetricCard(graphics, ui, secondLeft, bodyTop, RIGHT_COL_RIGHT, metricsBottom,
                PdaGlyphs.Icon.JOURNAL, label("tasks_short"), count, FieldInventoryTheme.TEXT);
    }

    private void drawMetricCard(GuiGraphics graphics, ExtendedGuiGraphics ui,
                                int left, int top, int right, int bottom,
                                PdaGlyphs.Icon icon, Component caption, Component value, int valueColor) {
        drawCellCard(graphics, ui, left, top, right, bottom);
        PdaGlyphs.draw(ui, icon, left + 12, top + 12, 13, FieldInventoryTheme.MUTED);
        int capLeft = left + 29;
        text(graphics, caption, capLeft, top + 19, FieldInventoryTheme.MUTED,
                fittingScale(caption, 0.98F, right - 10 - capLeft));

        var boldValue = value.copy().withStyle(style -> style.withBold(true));
        text(graphics, boldValue, left + 12, bottom - 26, valueColor,
                fittingScale(boldValue, 2.25F, right - left - 24));
    }

    private void drawContinue(GuiGraphics graphics, ExtendedGuiGraphics ui, boolean hovered) {
        GlassTheme.fillRoundRect(ui, RIGHT_COL_LEFT, buttonTop, RIGHT_COL_RIGHT, buttonBottom,
                hovered ? FieldInventoryTheme.TEXT : ACCENT, 4.0F);
        int grainLeft = RIGHT_COL_LEFT + 4;
        int grainTop = buttonTop + 4;
        int grainWidth = RIGHT_COL_RIGHT - RIGHT_COL_LEFT - 8;
        int grainHeight = buttonBottom - buttonTop - 8;
        if (grainWidth > 0 && grainHeight > 0) {
            SmoothGuiTextures.draw(graphics, ProjectYMenuArt.AMBER_GRAIN, 0.35F, () ->
                    graphics.blit(ProjectYMenuArt.AMBER_GRAIN, grainLeft, grainTop, grainWidth, grainHeight,
                            0, 0, AMBER_GRAIN_WIDTH, AMBER_GRAIN_HEIGHT, AMBER_GRAIN_WIDTH, AMBER_GRAIN_HEIGHT));
        }

        int centerY = (buttonTop + buttonBottom) / 2;
        int keyLeft = RIGHT_COL_RIGHT - 46;
        int keyRight = RIGHT_COL_RIGHT - 8;
        ui.setColor(FieldInventoryTheme.PANEL);
        ui.setStrokeWidth(0.65F);
        ui.strokeRoundRect(keyLeft, buttonTop + 8, keyRight, buttonBottom - 8, 2.0F);
        centeredText(graphics, Component.literal("Enter"), (keyLeft + keyRight) / 2.0F, centerY,
                FieldInventoryTheme.PANEL, 1.05F);
        var close = label("close").withStyle(style -> style.withBold(true));
        centeredText(graphics, close, (RIGHT_COL_LEFT + keyLeft) / 2.0F, centerY,
                FieldInventoryTheme.PANEL, fittingScale(close, 1.45F, keyLeft - RIGHT_COL_LEFT - 14));
    }

    private static void drawCellCard(GuiGraphics graphics, ExtendedGuiGraphics ui,
                                     int left, int top, int right, int bottom) {
        GlassTheme.fillRoundRect(ui, left, top, right, bottom, CELL_FILL, 4.0F);
        ui.setColor(FieldInventoryTheme.CELL_BORDER);
        ui.setStrokeWidth(0.65F);
        ui.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, 4.0F);
        // Subtle corner brackets echo the field inventory grid.
        graphics.fill(left + 4, top + 4, left + 10, top + 5, CORNER_TICK);
        graphics.fill(left + 4, top + 5, left + 5, top + 10, CORNER_TICK);
        graphics.fill(right - 10, bottom - 5, right - 4, bottom - 4, CORNER_TICK);
        graphics.fill(right - 5, bottom - 10, right - 4, bottom - 5, CORNER_TICK);
    }

    private static void drawHorizontalFade(GuiGraphics graphics, int left, int top, int right, int bottom,
                                           int leftColor, int rightColor) {
        graphics.flush();
        Matrix4f matrix = graphics.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        float la = ((leftColor >>> 24) & 0xFF) / 255.0F;
        float lr = ((leftColor >>> 16) & 0xFF) / 255.0F;
        float lg = ((leftColor >>> 8) & 0xFF) / 255.0F;
        float lb = (leftColor & 0xFF) / 255.0F;
        float ra = ((rightColor >>> 24) & 0xFF) / 255.0F;
        float rr = ((rightColor >>> 16) & 0xFF) / 255.0F;
        float rg = ((rightColor >>> 8) & 0xFF) / 255.0F;
        float rb = (rightColor & 0xFF) / 255.0F;

        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        buffer.vertex(matrix, left, top, 0).color(lr, lg, lb, la).endVertex();
        buffer.vertex(matrix, left, bottom, 0).color(lr, lg, lb, la).endVertex();
        buffer.vertex(matrix, right, bottom, 0).color(rr, rg, rb, ra).endVertex();
        buffer.vertex(matrix, right, top, 0).color(rr, rg, rb, ra).endVertex();
        BufferUploader.drawWithShader(buffer.end());
        RenderSystem.disableBlend();
    }

    private float fittingScale(Component text, float preferred, float width) {
        return Math.min(preferred, Math.max(1, width) / Math.max(1, font.width(text)));
    }

    private boolean isOverContinue(double mouseX, double mouseY) {
        double x = (mouseX - originX) / scale;
        double y = (mouseY - originY) / scale;
        return x >= RIGHT_COL_LEFT && x < RIGHT_COL_RIGHT && y >= buttonTop && y < buttonBottom;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && isOverContinue(mouseX, mouseY)) {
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

    private static MutableComponent label(String suffix, Object... values) {
        return Component.translatable("raid.examplemod.summary." + suffix, values);
    }

    private void centeredText(GuiGraphics graphics, Component text, float centerX, float centerY,
                              int color, float textScale) {
        text(graphics, text, centerX - font.width(text) * textScale / 2, centerY, color, textScale);
    }

    private void text(GuiGraphics graphics, Component text, float x, float centerY, int color, float textScale) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, centerY - font.lineHeight * textScale / 2, 0);
            graphics.pose().scale(textScale, textScale, 1);
            graphics.drawString(font, text, 0, 0, color, false);
        } finally {
            graphics.pose().popPose();
        }
    }

    private record LocationArt(ResourceLocation texture, int width, int height) {
    }
}
