package com.raidpack.client;

import net.minecraft.client.resources.language.I18n;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import icyllis.modernui.graphics.text.OutlineFont;
import icyllis.modernui.mc.text.GlyphManager;
import icyllis.modernui.mc.text.TextLayout;
import icyllis.modernui.mc.text.TextLayoutEngine;
import icyllis.modernui.mc.text.TextLayoutProcessor;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Centered character carousel over the local saves. The vanilla world list stays the data
 * source; this screen only replaces its presentation.
 */
public final class ProjectYWorldSelectionScreen extends SelectWorldScreen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;
    private static final int CENTER_X = 480;
    private static final int CAROUSEL_LEFT = 52;
    private static final int CAROUSEL_RIGHT = 908;
    private static final int CAROUSEL_TOP = 128;
    private static final int CAROUSEL_BOTTOM = 388;
    private static final int SELECTED_CARD_WIDTH = 172;
    private static final int SELECTED_CARD_HEIGHT = 256;
    private static final int NEIGHBOUR_CARD_WIDTH = 136;
    private static final int NEIGHBOUR_CARD_HEIGHT = 224;
    private static final int OUTER_CARD_WIDTH = 118;
    private static final int OUTER_CARD_HEIGHT = 196;
    private static final int NEIGHBOUR_OFFSET = SELECTED_CARD_WIDTH / 2 + 16 + NEIGHBOUR_CARD_WIDTH / 2;
    private static final int OUTER_OFFSET = NEIGHBOUR_OFFSET + NEIGHBOUR_CARD_WIDTH / 2 + 14 + OUTER_CARD_WIDTH / 2;
    private static final int ARROW_WIDTH = 34;
    private static final int ARROW_HEIGHT = 52;
    private static final int ARROW_TOP = 130 + (SELECTED_CARD_HEIGHT - ARROW_HEIGHT) / 2;
    private static final int DOTS_CENTER_Y = 404;
    private static final int MAX_INDIVIDUAL_DOTS = 9;
    // The vanilla list owns saves and loads off screen, without painting visible rows.
    private static final int LIST_PARK_TOP = 40000;
    private static final int COLOR_TEXT = ProjectYMenuArt.TEXT;
    private static final int COLOR_MUTED = ProjectYMenuArt.MUTED;
    private static final int COLOR_DIM = ProjectYMenuArt.DIM;
    private static final int COLOR_ACCENT = ProjectYMenuArt.AMBER;
    private static final int COLOR_CARD_NAME_IDLE = 0xFFDCDAD4;
    private static final int COLOR_CARD_HOVER_EDGE = 0xD4B8BBC0;
    private static final int COLOR_CORNER_BRACKET = 0x88FFAF32;

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("menu.raidpack.title.enter_zone", 346, 422, 268, 40, Style.PRIMARY, ButtonAction.JOIN),
            new ButtonSpec("menu.raidpack.worlds.rename", 346, 472, 129, 29, Style.ACTION, ButtonAction.RENAME),
            new ButtonSpec("menu.raidpack.worlds.create", 30, 472, 162, 29, Style.SECONDARY, ButtonAction.CREATE),
            new ButtonSpec("menu.raidpack.worlds.back_arrow", 30, 24, 88, 28, Style.BACK, ButtonAction.BACK),
            new ButtonSpec("menu.raidpack.worlds.delete", 485, 472, 129, 29, Style.ACTION, ButtonAction.DELETE),
            new ButtonSpec("‹", 0, ARROW_TOP, ARROW_WIDTH, ARROW_HEIGHT, Style.ARROW, ButtonAction.PREVIOUS),
            new ButtonSpec("›", 0, ARROW_TOP, ARROW_WIDTH, ARROW_HEIGHT, Style.ARROW, ButtonAction.NEXT),
    };

    private static String tr(String key, Object... args) {
        return I18n.get(key, args);
    }

    private final Screen lastScreen;
    private final ProjectYCharacterArmor characterArmor = new ProjectYCharacterArmor();
    private final Map<TextLayout, ButtonInk> buttonInkCache = new WeakHashMap<>();
    private final UiAnim.FrameClock frameClock = new UiAnim.FrameClock();
    private final float[] buttonHover = new float[BUTTONS.length];
    private final UiAnim.HoverMap<Integer> cardHover = new UiAnim.HoverMap<>();
    private final float[] dotActive = new float[MAX_INDIVIDUAL_DOTS];
    private final float[] dotHover = new float[MAX_INDIVIDUAL_DOTS];
    private float carouselPos;
    private boolean carouselInitialized;
    private float headLookYawDeg;
    private float headLookPitchDeg;
    /** The buffer of the frame being drawn: plates and labels run in separate passes. */
    private GuiGraphics graphics;
    private WorldSelectionList worldList;
    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private int focusedButton;
    private boolean focusActions;

    public ProjectYWorldSelectionScreen(Screen lastScreen) {
        super(lastScreen);
        this.lastScreen = lastScreen;
    }

    @Override
    protected void init() {
        updateLayout();
        buttonInkCache.clear();
        frameClock.reset();
        java.util.Arrays.fill(buttonHover, 0.0F);
        java.util.Arrays.fill(dotHover, 0.0F);
        cardHover.clear();
        carouselInitialized = false;
        characterArmor.refresh();
        ProjectYMenuFigure.preload(minecraft);
        if (!hasLocalSaves()) {
            clearWidgets();
            worldList = null;
            focusedButton = indexOf(ButtonAction.CREATE);
            focusActions = false;
            return;
        }
        super.init();
        WorldSelectionList previousList = null;
        for (var child : children()) {
            if (child instanceof WorldSelectionList list) {
                previousList = list;
                break;
            }
        }
        clearWidgets();
        worldList = previousList != null ? previousList
                : new WorldSelectionList(this, minecraft, CAROUSEL_RIGHT - CAROUSEL_LEFT, DESIGN_HEIGHT,
                LIST_PARK_TOP, LIST_PARK_TOP + CAROUSEL_BOTTOM - CAROUSEL_TOP, 36, "", null);
        worldList.updateSize(CAROUSEL_RIGHT - CAROUSEL_LEFT, DESIGN_HEIGHT,
                LIST_PARK_TOP, LIST_PARK_TOP + CAROUSEL_BOTTOM - CAROUSEL_TOP);
        worldList.setLeftPos(0);
        worldList.setRenderBackground(false);
        worldList.setRenderTopAndBottom(false);
        worldList.setRenderSelection(false);
        // The list is the data source, not a widget: it is parked far below the window so
        // its own render cannot paint vanilla rows over the cards, while still running
        // (see render) because that render call is what swaps the loading rows for saves.
        focusedButton = indexOf(ButtonAction.CREATE);
        focusActions = false;
    }

    @Override
    public void updateButtonStatus(boolean hasSelection, boolean isSelectable) {
    }

    @Override
    public void tick() {
        // Override vanilla SelectWorldScreen.tick(), which dereferences the vanilla
        // searchBox (absent when saves/ is empty and super.init() is skipped).
    }

    @Override
    public void removed() {
        if (worldList != null) {
            super.removed();
        }
    }

    private boolean hasLocalSaves() {
        try {
            return minecraft != null && !minecraft.getLevelSource().findLevelCandidates().isEmpty();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.graphics = graphics;
        updateLayout();
        // WorldSelectionList only converts its loading rows into real saves inside its own
        // render, so the parked list has to be rendered every frame. It paints off screen
        // and balances its own scissor stack; an extra disableScissor would pop an empty
        // stack (or remove a clip owned by the caller).
        if (worldList != null) {
            worldList.render(graphics, mouseX, mouseY, partialTick);
        }
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);
        ensureSelection();
        float dt = frameClock.step();
        var entries = worldEntries();
        int selection = selectedIndex();
        updateCarouselAnimation(entries.size(), selection, designMouseX, designMouseY, dt);
        List<Card> visibleCards = buildVisibleCards(entries.size());
        int hoveredCardIndex = cardAt(visibleCards, designMouseX, designMouseY);
        cardHover.step(dt, 18.0F, hoveredCardIndex >= 0 ? hoveredCardIndex : null);
        int hoveredButtonIndex = buttonAt(designMouseX, designMouseY);
        int activeButtonIndex = hoveredButtonIndex >= 0 ? hoveredButtonIndex : (focusActions ? focusedButton : -1);
        UiAnim.stepHoverArray(buttonHover, activeButtonIndex, dt, 18.0F);
        updateDotAnimations(entries.size(), selection, dotAt(designMouseX, designMouseY), dt);

        ProjectYMenuArt.characterSelectionBackground(graphics, width, height, mouseX, mouseY);

        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            drawCardPlates(visibleCards);
            drawActionPlates();
            drawEmptyPlate();
            drawCarouselIndicator(entries.size(), selection);
            drawCardLabels(entries, visibleCards);
            drawTitle();
            drawEmptyState();
            drawActionLabels();
            drawFigures(graphics, entries, visibleCards);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void updateCarouselAnimation(int count, int selection, double designMouseX, double designMouseY, float dt) {
        if (count <= 0 || selection < 0) {
            carouselInitialized = false;
            carouselPos = 0.0F;
        } else if (!carouselInitialized) {
            carouselPos = selection;
            carouselInitialized = true;
            for (int i = 0; i < Math.min(count, MAX_INDIVIDUAL_DOTS); i++) {
                dotActive[i] = i == selection ? 1.0F : 0.0F;
            }
        } else if (count == 2) {
            carouselPos = UiAnim.approach(carouselPos, selection, dt, 14.0F, 0.002F);
        } else {
            float delta = UiAnim.shortestCyclicDelta(carouselPos, selection, count);
            if (Math.abs(delta) <= 0.002F) {
                carouselPos = selection;
            } else {
                float factor = 1.0F - (float) Math.exp(-dt * 14.0F);
                carouselPos = UiAnim.wrapCyclic(carouselPos + delta * factor, count);
            }
        }

        boolean pointerInBounds = designMouseX >= 0 && designMouseX <= DESIGN_WIDTH
                && designMouseY >= 0 && designMouseY <= DESIGN_HEIGHT;
        float targetYaw = pointerInBounds
                ? UiAnim.clamp((float) ((designMouseX - CENTER_X) / 280.0D), -1.0F, 1.0F) * 9.5F
                : 0.0F;
        float targetPitch = pointerInBounds
                ? UiAnim.clamp((float) ((designMouseY - 220.0D) / 240.0D), -1.0F, 1.0F) * 5.0F
                : 0.0F;
        headLookYawDeg = UiAnim.approach(headLookYawDeg, targetYaw, dt, 8.5F, 0.02F);
        headLookPitchDeg = UiAnim.approach(headLookPitchDeg, targetPitch, dt, 8.5F, 0.02F);
    }

    private void updateDotAnimations(int count, int selection, int hoveredDot, float dt) {
        int limit = Math.min(count, MAX_INDIVIDUAL_DOTS);
        for (int i = 0; i < MAX_INDIVIDUAL_DOTS; i++) {
            float activeTarget = (i < limit && i == selection) ? 1.0F : 0.0F;
            float hoverTarget = (i < limit && i == hoveredDot) ? 1.0F : 0.0F;
            dotActive[i] = UiAnim.approach(dotActive[i], activeTarget, dt, 16.0F);
            dotHover[i] = UiAnim.approach(dotHover[i], hoverTarget, dt, 18.0F);
        }
    }

    private void drawTitle() {
        drawCenteredText(tr("menu.raidpack.worlds.title"), CENTER_X, 50, COLOR_TEXT, 32, true);
    }

    private int selectedIndex() {
        var selected = selectedEntry();
        return selected == null ? -1 : worldEntries().indexOf(selected);
    }

    private record Card(int index, float left, float top, float width, float height, float offset, float alpha) {
        float right() { return left + width; }
        float bottom() { return top + height; }
    }

    private List<Card> buildVisibleCards(int count) {
        if (count <= 0) return List.of();
        List<Card> cards = new ArrayList<>(Math.min(count, 6));
        for (int index = 0; index < count; index++) {
            Card card = cardBounds(index, carouselPos, count);
            if (card != null && card.alpha() > 0.03F) {
                cards.add(card);
            }
        }
        // Paint back-to-front so the approaching center card rises smoothly in front of neighbours.
        cards.sort((a, b) -> Float.compare(Math.abs(b.offset()), Math.abs(a.offset())));
        return cards;
    }

    private Card cardBounds(int index, float position, int count) {
        float offset = count == 2
                ? index - position
                : UiAnim.shortestCyclicDelta(position, index, count);
        float abs = Math.abs(offset);
        float maxVisible = count == 3 ? 1.5F : 2.55F;
        if (abs > maxVisible) return null;

        float width;
        float height;
        float top;
        float dist;
        if (abs <= 1.0F) {
            width = UiAnim.lerp(SELECTED_CARD_WIDTH, NEIGHBOUR_CARD_WIDTH, abs);
            height = UiAnim.lerp(SELECTED_CARD_HEIGHT, NEIGHBOUR_CARD_HEIGHT, abs);
            top = UiAnim.lerp(130.0F, 146.0F, abs);
            dist = UiAnim.lerp(0.0F, NEIGHBOUR_OFFSET, abs);
        } else if (abs <= 2.0F) {
            float t = abs - 1.0F;
            width = UiAnim.lerp(NEIGHBOUR_CARD_WIDTH, OUTER_CARD_WIDTH, t);
            height = UiAnim.lerp(NEIGHBOUR_CARD_HEIGHT, OUTER_CARD_HEIGHT, t);
            top = UiAnim.lerp(146.0F, 160.0F, t);
            dist = UiAnim.lerp(NEIGHBOUR_OFFSET, OUTER_OFFSET, t);
        } else {
            float t = abs - 2.0F;
            width = OUTER_CARD_WIDTH - t * 14.0F;
            height = OUTER_CARD_HEIGHT - t * 20.0F;
            top = 160.0F + t * 10.0F;
            dist = OUTER_OFFSET + t * (OUTER_OFFSET - NEIGHBOUR_OFFSET);
        }
        float alpha = 1.0F;
        if (count == 3 && abs > 1.15F) {
            alpha = 1.0F - UiAnim.smoothstep((abs - 1.15F) / 0.35F);
        } else if (abs > 2.0F) {
            alpha = 1.0F - UiAnim.smoothstep((abs - 2.0F) / 0.55F);
        }
        float centerX = CENTER_X + Math.signum(offset) * dist;
        return new Card(index, centerX - width * 0.5F, top, width, height, offset, alpha);
    }

    private void drawPanel(int left, int top, int right, int bottom, int fill, int edge,
                           float radius, float strokeWidth, int shadowColor) {
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        if (shadowColor != 0) {
            modern.setColor(shadowColor);
            modern.fillRoundRect(left - 2, top + 2, right + 2, bottom + 4, radius + 1.0F);
        }
        // Stroke after filling so translucent glass stays clear over the backdrop.
        modern.setColor(fill);
        modern.fillRoundRect(left, top, right, bottom, radius);
        modern.setColor(edge);
        modern.setStrokeWidth(strokeWidth);
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, radius);
    }

    private void drawCardPlates(List<Card> visibleCards) {
        for (Card card : visibleCards) {
            drawCarouselCard(card, cardHover.get(card.index()));
        }
    }

    private void drawCarouselCard(Card card, float hover) {
        float abs = Math.abs(card.offset());
        float sel = UiAnim.clamp01(1.0F - abs);
        float near = UiAnim.clamp01(2.0F - abs);
        float a = card.alpha();
        float sideHover = hover * (1.0F - sel);

        int sideIdleFill = UiAnim.lerpArgb(0xA00C0D0F, 0xBC0F1012, near);
        int sideHoverFill = UiAnim.lerpArgb(0xC617181C, 0xD41B1C20, near);
        int sideFill = UiAnim.lerpArgb(sideIdleFill, sideHoverFill, sideHover);
        int fill = UiAnim.scaleAlpha(UiAnim.lerpArgb(sideFill, 0xCE101113, sel), a);

        int sideIdleEdge = UiAnim.lerpArgb(0x6640444A, 0x884E5258, near);
        int sideHoverEdge = UiAnim.lerpArgb(0xB8A8ACB2, COLOR_CARD_HOVER_EDGE, near);
        int sideEdge = UiAnim.lerpArgb(sideIdleEdge, sideHoverEdge, sideHover);
        int edge = UiAnim.scaleAlpha(UiAnim.lerpArgb(sideEdge, COLOR_ACCENT, sel), a);

        int shadow = UiAnim.scaleAlpha(UiAnim.lerpArgb(UiAnim.lerpArgb(0x30000000, 0x42000000, near), 0x5C000000, sel), a);
        float radius = UiAnim.lerp(4.0F, 5.0F, sel);
        float stroke = UiAnim.lerp(UiAnim.lerp(0.65F, 0.9F, sideHover), 1.1F, sel);

        int left = Math.round(card.left());
        int top = Math.round(card.top());
        int right = Math.round(card.right());
        int bottom = Math.round(card.bottom());

        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        float shadowPad = UiAnim.lerp(2.0F, 3.0F, sel);
        modern.setColor(shadow);
        modern.fillRoundRect(card.left() - shadowPad, card.top() + shadowPad,
                card.right() + shadowPad, card.bottom() + shadowPad * 2.0F, radius + 1.0F);
        modern.setColor(fill);
        modern.fillRoundRect(card.left(), card.top(), card.right(), card.bottom(), radius);
        graphics.flush();

        // Soft studio key lift behind the 3D figure, warming smoothly into amber at center.
        if (sel > 0.02F) {
            graphics.fillGradient(left + 2, top + 2, right - 2, top + Math.round(card.height() * 0.59F),
                    UiAnim.scaleAlpha(0x28FFAF32, sel * a), 0x00101113);
        }
        int coolLift = UiAnim.scaleAlpha(UiAnim.lerpArgb(0x143C4048, 0x1E464A52, Math.max(near, sel)), a);
        graphics.fillGradient(left + 2, top + 2, right - 2, top + Math.round(card.height() * 0.68F),
                coolLift, 0x000F1012);
        int scrimHeight = Math.round(UiAnim.lerp(UiAnim.lerp(48.0F, 56.0F, near), 72.0F, sel));
        int scrimBottom = UiAnim.scaleAlpha(UiAnim.lerpArgb(0xCC060708, 0xD4060708, sel), a);
        graphics.fillGradient(left + 2, bottom - scrimHeight, right - 2, bottom - 2,
                0x00000000, scrimBottom);

        if (sel > 0.05F) {
            int bracketColor = UiAnim.scaleAlpha(COLOR_CORNER_BRACKET, sel * a);
            int bx1 = left + 5, by1 = top + 5;
            int bx2 = right - 5, by2 = bottom - 5;
            graphics.fill(bx1, by1, bx1 + 7, by1 + 1, bracketColor);
            graphics.fill(bx1, by1 + 1, bx1 + 1, by1 + 7, bracketColor);
            graphics.fill(bx2 - 7, by1, bx2, by1 + 1, bracketColor);
            graphics.fill(bx2 - 1, by1 + 1, bx2, by1 + 7, bracketColor);
            graphics.fill(bx1, by2 - 1, bx1 + 7, by2, bracketColor);
            graphics.fill(bx1, by2 - 7, bx1 + 1, by2 - 1, bracketColor);
            graphics.fill(bx2 - 7, by2 - 1, bx2, by2, bracketColor);
            graphics.fill(bx2 - 1, by2 - 7, bx2, by2 - 1, bracketColor);
        }
        graphics.flush();
        modern.setColor(edge);
        modern.setStrokeWidth(stroke);
        modern.strokeRoundRect(card.left() + 0.5F, card.top() + 0.5F,
                card.right() - 0.5F, card.bottom() - 0.5F, radius);
    }

    private void drawCardLabels(List<WorldSelectionList.WorldListEntry> entries, List<Card> visibleCards) {
        for (Card card : visibleCards) {
            if (card.alpha() < 0.05F) continue;
            float abs = Math.abs(card.offset());
            float sel = UiAnim.clamp01(1.0F - abs);
            float near = UiAnim.clamp01(2.0F - abs);
            boolean bold = sel > 0.55F;
            float hover = cardHover.get(card.index());
            String name = entries.get(card.index()).getLevelName();
            float nameInset = UiAnim.lerp(UiAnim.lerp(33.0F, 37.0F, near), 48.0F, sel);
            float nameY = card.bottom() - nameInset;
            float nameSize = UiAnim.lerp(UiAnim.lerp(9.5F, 10.5F, near), 13.5F, sel);
            int baseNameColor = UiAnim.lerpArgb(UiAnim.lerpArgb(COLOR_MUTED, COLOR_CARD_NAME_IDLE, near), COLOR_TEXT, Math.max(sel, hover));
            drawCenteredFittedText(name, card, nameY, UiAnim.scaleAlpha(baseNameColor, card.alpha()), nameSize, bold);

            var rank = characterArmor.rank(name);
            String rankLabel = tr("menu.raidpack.worlds.rank",
                    rank == null ? "—" : Component.translatable(rank.titleKey()).getString());
            float rankInset = UiAnim.lerp(UiAnim.lerp(18.0F, 20.0F, near), 25.0F, sel);
            float rankY = card.bottom() - rankInset;
            float rankSize = UiAnim.lerp(UiAnim.lerp(7.5F, 8.5F, near), 9.5F, sel);
            int rankColor = UiAnim.scaleAlpha(UiAnim.lerpArgb(UiAnim.lerpArgb(COLOR_DIM, COLOR_MUTED, near), COLOR_ACCENT, sel), card.alpha());
            float badgeSize = rank != null && abs < 1.35F ? UiAnim.lerp(10.0F, 12.0F, sel) : 0.0F;
            drawCenteredRankWithBadge(rankLabel, rank, card, rankY, rankColor, rankSize, badgeSize);
        }
    }

    private void drawCenteredRankWithBadge(String text, com.raidpack.pda.RatingProgression.Rank rank,
                                           Card card, float y, int color, float size, float badgeSize) {
        float gap = badgeSize > 0 ? 4.0F : 0.0F;
        float maxTextWidth = card.width() - 18 - badgeSize - gap;
        String fitted = fitText(text, maxTextWidth, size, false);
        float textW = textWidth(fitted, size, false);
        float totalW = badgeSize + gap + textW;
        float groupLeft = card.left() + (card.width() - totalW) / 2.0F;
        if (badgeSize > 0 && rank != null) {
            PdaRankIcons.drawSmooth(graphics, rank, groupLeft, y + (size - badgeSize) / 2.0F - 0.5F, badgeSize);
        }
        drawText(graphics, fitted, groupLeft + badgeSize + gap, y, color, size, false);
    }

    private void drawCarouselIndicator(int count, int selection) {
        if (count <= 1) return;
        if (count > MAX_INDIVIDUAL_DOTS) {
            String counter = (selection + 1) + " / " + count;
            drawCenteredText(counter, CENTER_X, DOTS_CENTER_Y - 4.5F, COLOR_MUTED, 8.5F);
            return;
        }
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        float totalWidth = 0.0F;
        for (int i = 0; i < count; i++) {
            totalWidth += UiAnim.lerp(6.0F, 18.0F, dotActive[i]);
            if (i > 0) totalWidth += 6.0F;
        }
        float cursor = CENTER_X - totalWidth / 2.0F;
        for (int i = 0; i < count; i++) {
            float active = dotActive[i];
            float hover = dotHover[i];
            float w = UiAnim.lerp(6.0F, 18.0F, active);
            float h = 4.0F;
            int idleColor = UiAnim.lerpArgb(0x6C8C8F94, 0xD0DFDDD7, hover);
            int color = UiAnim.lerpArgb(idleColor, COLOR_ACCENT, active);
            modern.setColor(color);
            modern.fillRoundRect(cursor, DOTS_CENTER_Y - h / 2.0F, cursor + w, DOTS_CENTER_Y + h / 2.0F, 2.0F);
            cursor += w + 6.0F;
        }
    }

    private int dotAt(double mouseX, double mouseY) {
        var entries = worldEntries();
        int count = entries.size();
        if (count <= 1 || count > MAX_INDIVIDUAL_DOTS) return -1;
        if (mouseY < DOTS_CENTER_Y - 8 || mouseY > DOTS_CENTER_Y + 8) return -1;
        float totalWidth = 0.0F;
        for (int i = 0; i < count; i++) {
            totalWidth += UiAnim.lerp(6.0F, 18.0F, dotActive[i]);
            if (i > 0) totalWidth += 6.0F;
        }
        float cursor = CENTER_X - totalWidth / 2.0F;
        for (int i = 0; i < count; i++) {
            float w = UiAnim.lerp(6.0F, 18.0F, dotActive[i]);
            if (mouseX >= cursor - 3.0F && mouseX <= cursor + w + 3.0F) {
                return i;
            }
            cursor += w + 6.0F;
        }
        return -1;
    }

    private void drawCenteredText(String text, float center, float y, int color, float size) {
        drawCenteredText(text, center, y, color, size, false);
    }

    private void drawCenteredText(String text, float center, float y, int color, float size, boolean bold) {
        drawText(graphics, text, center - textWidth(text, size, bold) / 2, y, color, size, bold);
    }

    private void drawCenteredFittedText(String text, Card card, float y, int color, float size) {
        drawCenteredFittedText(text, card, y, color, size, false);
    }

    private void drawCenteredFittedText(String text, Card card, float y, int color, float size, boolean bold) {
        String fitted = fitText(text, card.width() - 18, size, bold);
        drawCenteredText(fitted, card.left() + card.width() / 2.0F, y, color, size, bold);
    }

    private String fitText(String text, float maxWidth, float size, boolean bold) {
        String fitted = text;
        while (!fitted.isEmpty() && textWidth(fitted, size, bold) > maxWidth) {
            int end = fitted.offsetByCodePoints(fitted.length(), -1);
            fitted = fitted.substring(0, end);
            if (textWidth(fitted + "…", size, bold) <= maxWidth) {
                fitted += "…";
                break;
            }
        }
        return fitted;
    }

    private record Rect(int left, int top, int width, int height) {
        int right() { return left + width; }
        int bottom() { return top + height; }
    }

    /** Dynamic, symmetric arrow placement beside the visible carousel span; fixed for other buttons. */
    private Rect buttonRect(ButtonSpec button) {
        if (button.style() != Style.ARROW) {
            return new Rect(button.left(), button.top(), button.width(), button.height());
        }
        int count = worldEntries().size();
        int halfSpan = count >= 4
                ? OUTER_OFFSET + OUTER_CARD_WIDTH / 2
                : NEIGHBOUR_OFFSET + NEIGHBOUR_CARD_WIDTH / 2;
        int gap = count >= 4 ? 18 : 24;
        int left = button.action() == ButtonAction.PREVIOUS
                ? CENTER_X - halfSpan - gap - ARROW_WIDTH
                : CENTER_X + halfSpan + gap;
        return new Rect(left, ARROW_TOP, ARROW_WIDTH, ARROW_HEIGHT);
    }

    private void drawActionPlates() {
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            boolean enabled = isEnabled(index);
            float hover = enabled ? buttonHover[index] : 0.0F;
            if (button.style() == Style.ARROW) {
                if (!enabled) continue;
                Rect rect = buttonRect(button);
                drawPanel(rect.left(), rect.top(), rect.right(), rect.bottom(),
                        UiAnim.lerpArgb(0xAC0F1012, 0xD8201B14, hover),
                        UiAnim.lerpArgb(0x804E5258, COLOR_ACCENT, hover),
                        4.0F, UiAnim.lerp(0.65F, 0.9F, hover), 0x3E000000);
                continue;
            }
            Rect rect = buttonRect(button);
            boolean focused = focusActions && index == focusedButton;
            if (button.style() == Style.PRIMARY) {
                ProjectYMenuArt.primaryButton(graphics, rect.left(), rect.top(),
                        rect.right(), rect.bottom(), hover, focused, enabled, 1.0F);
            } else if (button.action() == ButtonAction.DELETE) {
                ProjectYMenuArt.dangerActionButton(graphics, rect.left(), rect.top(),
                        rect.right(), rect.bottom(), hover, focused, enabled, 1.0F);
            } else {
                ProjectYMenuArt.menuActionButton(graphics, rect.left(), rect.top(),
                        rect.right(), rect.bottom(), hover, focused, enabled, 1.0F);
            }
        }
    }

    private void drawActionLabels() {
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            boolean enabled = isEnabled(index);
            if (button.style() == Style.ARROW && !enabled) {
                continue;
            }
            Rect rect = buttonRect(button);
            float hover = enabled ? buttonHover[index] : 0.0F;
            int color = !enabled ? ProjectYMenuArt.DISABLED_TEXT
                    : UiAnim.lerpArgb(COLOR_TEXT, COLOR_ACCENT, hover);
            switch (button.style()) {
                case PRIMARY -> {
                    int ink = enabled ? ProjectYMenuArt.ON_AMBER : ProjectYMenuArt.DISABLED_TEXT;
                    drawButtonLabel(modern, rect, button.label(), 13.5F, ink, true, false, true);
                }
                case BACK -> drawButtonLabel(modern, rect, "menu.raidpack.worlds.back", 9.5F, color, false, true, false);
                case ARROW -> {
                    float x = rect.left() + rect.width() / 2.0F;
                    float y = rect.top() + rect.height() / 2.0F;
                    drawChevron(modern, x, y, button.action() == ButtonAction.PREVIOUS, color);
                }
                case ACTION, SECONDARY -> {
                    // The destructive action keeps its danger identity in every state.
                    if (button.action() == ButtonAction.DELETE) {
                        color = !enabled ? ProjectYMenuArt.DISABLED_TEXT
                                : UiAnim.lerpArgb(ProjectYMenuArt.DANGER, ProjectYMenuArt.DANGER_HOVER, hover);
                    }
                    drawButtonLabel(modern, rect, button.label(), 9.5F, color, false, false, false);
                }
            }
        }
    }

    /** Carousel chevrons using explicit left/right geometry so OpenGL never backface-culls the left arrow. */
    private static void drawChevron(ExtendedGuiGraphics modern, float x, float y,
                                    boolean left, int color) {
        float size = 18.0F;
        PauseMenuGlyphs.Icon icon = left ? PauseMenuGlyphs.Icon.CHEVRON_LEFT : PauseMenuGlyphs.Icon.CHEVRON;
        PauseMenuGlyphs.draw(modern, icon, x - size / 2.0F, y - size / 2.0F, size, color);
    }

    private record ButtonInk(float left, float top, float right, float bottom) {}

    /** Centre the visible glyph outlines, rather than the advance width or nominal line box. */
    private void drawButtonLabel(ExtendedGuiGraphics modern, Rect button, String text,
                                 float size, int color, boolean bold, boolean arrowBefore, boolean arrowAfter) {
        text = tr(text);
        TextLayout layout = TextLayoutEngine.getInstance().lookupFormattedLayout(menuText(text, bold));
        ButtonInk ink = buttonInkCache.computeIfAbsent(layout, this::measureButtonInk);
        float scale = size / 9.0F;
        float textWidth = (ink.right() - ink.left()) * scale;
        boolean large = size >= 12.0F;
        float arrowHalfSpan = large ? 4.5F : 3.6F;
        float arrowStroke = large ? 1.15F : 0.85F;
        float arrowWidth = arrowHalfSpan * 2.0F + arrowStroke;
        float gap = large ? 8.0F : 6.0F;
        float groupWidth = textWidth + (arrowBefore || arrowAfter ? gap + arrowWidth : 0);
        float left = button.left() + (button.width() - groupWidth) / 2;
        float centerY = button.top() + button.height() / 2.0F;
        float textLeft = left + (arrowBefore ? arrowWidth + gap : 0);
        float textY = centerY - (TextLayout.sBaselineOffset + (ink.top() + ink.bottom()) / 2) * scale;
        drawText(graphics, text, textLeft - ink.left() * scale, textY, color, size, bold);
        if (arrowBefore || arrowAfter) {
            float arrowX = arrowBefore ? left + arrowWidth / 2
                    : left + textWidth + gap + arrowWidth / 2;
            drawArrow(modern, arrowX, centerY, arrowBefore, arrowHalfSpan, arrowStroke, color);
        }
    }

    private ButtonInk measureButtonInk(TextLayout layout) {
        int density = TextLayoutEngine.getInstance().getResLevel();
        int fontSize = TextLayoutProcessor.computeFontSize(density);
        var context = new java.awt.font.FontRenderContext(null,
                GlyphManager.sAntiAliasing, GlyphManager.sFractionalMetrics);
        float left = Float.POSITIVE_INFINITY, top = Float.POSITIVE_INFINITY;
        float right = Float.NEGATIVE_INFINITY, bottom = Float.NEGATIVE_INFINITY;
        int[] glyphs = layout.getGlyphs();
        float[] positions = layout.getPositions();
        for (int index = 0; index < glyphs.length; index++) {
            if (!(layout.getFont(index) instanceof OutlineFont outline)) {
                // Bitmap resource-pack fonts have no outline; retain their logical line box.
                return new ButtonInk(0, -TextLayoutProcessor.sBaseFontSize,
                        layout.getTotalAdvance(), 0);
            }
            var vector = outline.chooseFont(fontSize).createGlyphVector(context, new int[]{glyphs[index]});
            var bounds = vector.getGlyphVisualBounds(0).getBounds2D();
            if (bounds.isEmpty()) continue; // Leading/trailing spaces must not offset the ink.
            float x = positions[index * 2], y = positions[index * 2 + 1];
            left = Math.min(left, x + (float) bounds.getMinX() / density);
            right = Math.max(right, x + (float) bounds.getMaxX() / density);
            top = Math.min(top, y + (float) bounds.getMinY() / density);
            bottom = Math.max(bottom, y + (float) bounds.getMaxY() / density);
        }
        return Float.isFinite(left) ? new ButtonInk(left, top, right, bottom)
                : new ButtonInk(0, -TextLayoutProcessor.sBaseFontSize, layout.getTotalAdvance(), 0);
    }

    private static void drawArrow(ExtendedGuiGraphics modern, float x, float y, boolean left,
                                  float halfSpan, float stroke, int color) {
        float direction = left ? -1 : 1;
        float head = halfSpan * 0.78F;
        FieldHudArt.line(modern, x - direction * halfSpan, y, x + direction * halfSpan, y, stroke, color);
        FieldHudArt.line(modern, x + direction * (halfSpan - head), y - head,
                x + direction * halfSpan, y, stroke, color);
        FieldHudArt.line(modern, x + direction * halfSpan, y,
                x + direction * (halfSpan - head), y + head, stroke, color);
    }

    private void drawEmptyPlate() {
        if (worldEntries().isEmpty()) {
            drawPanel(300, 212, 660, 304, 0xE20E0F11, 0x904E5258, 5.0F, 0.75F, 0x52000000);
        }
    }

    private void drawEmptyState() {
        if (!worldEntries().isEmpty()) return;
        boolean loading = worldList != null && worldList.children().stream()
                .anyMatch(entry -> !(entry instanceof WorldSelectionList.WorldListEntry));
        drawCenteredText(loading ? tr("menu.raidpack.worlds.loading") : tr("menu.raidpack.worlds.none"),
                CENTER_X, 236, COLOR_TEXT, 13);
        if (loading) {
            // The stalker rotor, shared with world loading and early boot.
            ProjectYVanillaLoading.drawRotor(graphics, CENTER_X, 274, 0.62F);
        } else {
            drawCenteredText(tr("menu.raidpack.worlds.empty_hint"),
                    CENTER_X, 268, COLOR_MUTED, 10);
        }
    }

    private void drawFigures(GuiGraphics graphics, List<WorldSelectionList.WorldListEntry> entries, List<Card> visibleCards) {
        graphics.flush();
        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
        characterArmor.request(minecraft, entries.stream()
                .map(WorldSelectionList.WorldListEntry::getLevelName).toList());
        for (Card card : visibleCards) {
            if (card.alpha() < 0.25F) continue;
            float abs = Math.abs(card.offset());
            float sel = UiAnim.clamp01(1.0F - abs);
            float near = UiAnim.clamp01(2.0F - abs);
            float feetInset = UiAnim.lerp(UiAnim.lerp(42.0F, 48.0F, near), 62.0F, sel);
            float pixelHeight = UiAnim.lerp(UiAnim.lerp(132.0F, 152.0F, near), 174.0F, sel) * UiAnim.lerp(0.88F, 1.0F, card.alpha());
            float sideYaw = card.offset() < 0.0F ? -12.0F : 12.0F;
            float yaw = UiAnim.lerp(sideYaw, 10.0F, sel);
            float brightness = UiAnim.lerp(UiAnim.lerp(0.94F, 1.08F, near), 1.38F, sel) * card.alpha();
            float lookYaw = headLookYawDeg * sel;
            float lookPitch = headLookPitchDeg * sel;
            // Reserve the foot of each card for its labels and rank insignia.
            ProjectYMenuFigure.render(graphics, card.left() + card.width() / 2.0F,
                    card.bottom() - feetInset, pixelHeight, yaw, time + card.index() * 0.55F,
                    characterArmor.suitId(entries.get(card.index()).getLevelName()), brightness, lookYaw, lookPitch);
        }
    }

    private void activate(int index) {
        if (index < 0 || index >= BUTTONS.length || !isEnabled(index)) {
            return;
        }
        focusedButton = index;
        focusActions = true;
        ProjectYUiSounds.click();
        var selected = selectedEntry();
        switch (BUTTONS[index].action()) {
            case PREVIOUS -> { focusActions = false; moveSelection(-1); }
            case NEXT -> { focusActions = false; moveSelection(1); }
            case JOIN -> {
                if (selected != null) {
                    selected.joinWorld();
                }
            }
            case CREATE -> minecraft.setScreen(new ProjectYCharacterCreationScreen(this));
            case BACK -> onClose();
            case RENAME -> {
                if (selected != null) {
                    selected.editWorld();
                }
            }
            case DELETE -> {
                if (selected != null) {
                    selected.deleteWorld();
                }
            }
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return true;
        }
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);
        int target = buttonAt(designMouseX, designMouseY);
        if (target >= 0) {
            activate(target);
            return true;
        }
        int card = cardAt(designMouseX, designMouseY);
        if (card >= 0) {
            var entries = worldEntries();
            focusActions = false;
            worldList.setSelected(entries.get(card));
            ProjectYUiSounds.click();
            return true;
        }
        int dot = dotAt(designMouseX, designMouseY);
        if (dot >= 0) {
            var entries = worldEntries();
            focusActions = false;
            worldList.setSelected(entries.get(dot));
            ProjectYUiSounds.click();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (delta != 0 && inside(toDesignX(mouseX), toDesignY(mouseY),
                CAROUSEL_LEFT, CAROUSEL_TOP, CAROUSEL_RIGHT, CAROUSEL_BOTTOM)) {
            focusActions = false;
            moveSelection(delta > 0 ? -1 : 1);
        }
        return true;
    }

    private List<WorldSelectionList.WorldListEntry> worldEntries() {
        if (worldList == null) {
            return List.of();
        }
        List<WorldSelectionList.WorldListEntry> entries = new ArrayList<>();
        for (var entry : worldList.children()) {
            if (entry instanceof WorldSelectionList.WorldListEntry world) {
                entries.add(world);
            }
        }
        return entries;
    }

    private void moveSelection(int delta) {
        var entries = worldEntries();
        if (entries.isEmpty() || worldList == null) {
            return;
        }
        var selected = selectedEntry();
        int current = selected == null ? -1 : entries.indexOf(selected);
        int next = current < 0 ? 0 : Math.floorMod(current + delta, entries.size());
        worldList.setSelected(entries.get(next));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            int direction = hasShiftDown() ? -1 : 1;
            if (!focusActions) {
                focusActions = true;
                focusedButton = direction > 0
                        ? (hasSelectedWorld() ? indexOf(ButtonAction.JOIN) : indexOf(ButtonAction.CREATE))
                        : nextFocusable(0, -1);
            } else {
                int next = nextFocusable(focusedButton, direction);
                boolean wrapped = direction > 0 ? next <= focusedButton : next >= focusedButton;
                if (wrapped) {
                    focusActions = false;
                } else {
                    focusedButton = next;
                }
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_DOWN) {
            if (focusActions) {
                focusedButton = nextFocusable(focusedButton, 1);
            } else {
                moveSelection(1);
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_UP) {
            if (focusActions) {
                focusedButton = nextFocusable(focusedButton, -1);
            } else {
                moveSelection(-1);
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER
                || keyCode == GLFW.GLFW_KEY_SPACE) {
            activate(focusActions ? focusedButton : indexOf(ButtonAction.JOIN));
            return true;
        }
        return false;
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        // Never delegate to SelectWorldScreen.charTyped(), which dereferences the
        // vanilla searchBox (removed/absent on this custom screen).
        return false;
    }

    @Override
    public void onClose() {
        if (lastScreen instanceof ProjectYTitleScreen) {
            minecraft.setScreen(lastScreen);
        } else {
            minecraft.setScreen(new ProjectYTitleScreen(lastScreen));
        }
    }

    private void ensureSelection() {
        if (worldList == null || worldList.getSelectedOpt().isPresent()) {
            return;
        }
        var entries = worldEntries();
        if (!entries.isEmpty()) {
            worldList.setSelected(entries.get(0));
        }
    }

    private boolean isEnabled(int index) {
        return switch (BUTTONS[index].action()) {
            case JOIN, RENAME, DELETE -> hasSelectedWorld();
            case PREVIOUS, NEXT -> hasSelectedWorld() && worldEntries().size() > 1;
            case CREATE, BACK -> true;
        };
    }

    private boolean hasSelectedWorld() {
        return worldList != null && worldList.getSelectedOpt().isPresent();
    }

    private WorldSelectionList.WorldListEntry selectedEntry() {
        return worldList == null ? null : worldList.getSelectedOpt().orElse(null);
    }

    String selectedWorldName() {
        var selected = selectedEntry();
        return selected == null ? null : selected.getLevelName();
    }

    private int cardAt(double mouseX, double mouseY) {
        return cardAt(buildVisibleCards(worldEntries().size()), mouseX, mouseY);
    }

    private int cardAt(List<Card> visibleCards, double mouseX, double mouseY) {
        // Test front-to-back (highest priority on foreground cards).
        for (int i = visibleCards.size() - 1; i >= 0; i--) {
            Card card = visibleCards.get(i);
            if (mouseX >= card.left() && mouseX < card.right()
                    && mouseY >= card.top() && mouseY < card.bottom()) {
                return card.index();
            }
        }
        return -1;
    }

    private int buttonAt(double mouseX, double mouseY) {
        for (int index = 0; index < BUTTONS.length; index++) {
            if (!isEnabled(index)) {
                continue;
            }
            Rect rect = buttonRect(BUTTONS[index]);
            if (inside(mouseX, mouseY, rect.left(), rect.top(), rect.right(), rect.bottom())) {
                return index;
            }
        }
        return -1;
    }

    private int indexOf(ButtonAction action) {
        for (int index = 0; index < BUTTONS.length; index++) {
            if (BUTTONS[index].action() == action) {
                return index;
            }
        }
        return 0;
    }

    private int nextFocusable(int current, int direction) {
        int candidate = current;
        for (int attempts = 0; attempts < BUTTONS.length; attempts++) {
            candidate = Math.floorMod(candidate + direction, BUTTONS.length);
            if (isEnabled(candidate)) {
                return candidate;
            }
        }
        return current;
    }

    private void updateLayout() {
        layoutScale = Math.min(width / (float) DESIGN_WIDTH, height / (float) DESIGN_HEIGHT);
        originX = (width - DESIGN_WIDTH * layoutScale) * 0.5F;
        originY = (height - DESIGN_HEIGHT * layoutScale) * 0.5F;
    }

    private double toDesignX(double mouseX) {
        return (mouseX - originX) / layoutScale;
    }

    private double toDesignY(double mouseY) {
        return (mouseY - originY) / layoutScale;
    }

    private static boolean inside(double x, double y, int left, int top, int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    private static Component menuText(String text, boolean bold) {
        return Component.literal(text).withStyle(style -> style.withBold(bold));
    }

    private void drawText(GuiGraphics graphics, String text, float x, float y, int color, float size) {
        drawText(graphics, text, x, y, color, size, false);
    }

    private void drawText(GuiGraphics graphics, String text, float x, float y, int color, float size, boolean bold) {
        graphics.pose().pushPose();
        // Retain subpixel coordinates through the Modern UI text engine instead of snapping
        // scaled glyph origins to whole vanilla-font pixels at every GUI scale.
        graphics.pose().translate(x, y, 0);
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, menuText(text, bold), 0, 0, color, false);
        graphics.pose().popPose();
    }

    private float textWidth(String text, float size, boolean bold) {
        return icyllis.modernui.mc.text.TextLayoutEngine.getInstance()
                .lookupFormattedLayout(menuText(text, bold)).getTotalAdvance() * size / 9.0F;
    }

    private record ButtonSpec(String label, int left, int top, int width, int height,
                              Style style, ButtonAction action) {
        int right() {
            return left + width;
        }

        int bottom() {
            return top + height;
        }
    }

    private enum Style {
        PRIMARY, SECONDARY, BACK, ACTION, ARROW
    }

    private enum ButtonAction {
        JOIN, CREATE, BACK, RENAME, DELETE, PREVIOUS, NEXT
    }
}
