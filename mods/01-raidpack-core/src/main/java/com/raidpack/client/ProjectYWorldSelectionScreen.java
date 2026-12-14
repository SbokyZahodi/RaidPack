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
    private static final int COLOR_CARD_NAME_IDLE = 0xFFD6DCDA;
    private static final int COLOR_CARD_HOVER_EDGE = 0xD4CBD3D2;
    private static final int COLOR_CORNER_BRACKET = 0x7CE7B675;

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

        ProjectYMenuArt.characterSelectionBackground(graphics, width, height);

        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            drawCardPlates(designMouseX, designMouseY);
            drawActionPlates(designMouseX, designMouseY);
            drawEmptyPlate();
            drawCarouselIndicator(designMouseX, designMouseY);
            drawCardLabels(designMouseX, designMouseY);
            drawTitle();
            drawEmptyState();
            drawActionLabels(designMouseX, designMouseY);
            drawFigures(graphics);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawTitle() {
        drawCenteredText(tr("menu.raidpack.worlds.title"), CENTER_X, 50, COLOR_TEXT, 32, true);
    }

    private int selectedIndex() {
        var selected = selectedEntry();
        return selected == null ? -1 : worldEntries().indexOf(selected);
    }

    private record Card(int left, int top, int width, int height, int offset) {
        int right() { return left + width; }
        int bottom() { return top + height; }
    }

    private Card cardBounds(int index, int selection, int count) {
        // Wrap the neighbours without duplicating saves when fewer than five exist.
        int offset = Math.floorMod(index - selection + count / 2, count) - count / 2;
        int abs = Math.abs(offset);
        if (abs > 2) return null;
        int width = abs == 0 ? SELECTED_CARD_WIDTH : abs == 1 ? NEIGHBOUR_CARD_WIDTH : OUTER_CARD_WIDTH;
        int height = abs == 0 ? SELECTED_CARD_HEIGHT : abs == 1 ? NEIGHBOUR_CARD_HEIGHT : OUTER_CARD_HEIGHT;
        int top = abs == 0 ? 130 : abs == 1 ? 146 : 160;
        int distance = abs == 0 ? 0 : Integer.signum(offset) * (abs == 1 ? NEIGHBOUR_OFFSET : OUTER_OFFSET);
        return new Card(CENTER_X + distance - width / 2, top, width, height, offset);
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

    private void drawCardPlates(double mouseX, double mouseY) {
        var entries = worldEntries();
        int selection = selectedIndex();
        for (int index = 0; index < entries.size(); index++) {
            Card card = cardBounds(index, selection, entries.size());
            if (card == null) continue;
            boolean hovered = inside(mouseX, mouseY, card.left(), card.top(), card.right(), card.bottom());
            int abs = Math.abs(card.offset());
            if (abs == 0) {
                drawSelectedCard(card);
            } else {
                drawSideCard(card, abs, hovered);
            }
        }
    }

    private void drawSideCard(Card card, int abs, boolean hovered) {
        int fill = abs == 1
                ? (hovered ? 0xD21D262A : 0xBA101518)
                : (hovered ? 0xC41A2226 : 0x9C0D1215);
        int edge = abs == 1
                ? (hovered ? COLOR_CARD_HOVER_EDGE : 0x88626A6C)
                : (hovered ? 0xB8BFC9C9 : 0x66586163);
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        modern.setColor(abs == 1 ? 0x42000000 : 0x30000000);
        modern.fillRoundRect(card.left() - 2, card.top() + 2, card.right() + 2, card.bottom() + 4, 5.0F);
        modern.setColor(fill);
        modern.fillRoundRect(card.left(), card.top(), card.right(), card.bottom(), 4.0F);
        graphics.flush();
        // Soft backdrop lift behind the 3D figure keeps dark armor separated from the glass.
        graphics.fillGradient(card.left() + 2, card.top() + 2, card.right() - 2,
                card.top() + Math.round(card.height() * 0.62F),
                abs == 1 ? 0x1E4B5C63 : 0x14445258, 0x00101518);
        graphics.fillGradient(card.left() + 2, card.bottom() - (abs == 1 ? 56 : 48),
                card.right() - 2, card.bottom() - 2, 0x00000000, 0xCC060A0C);
        graphics.flush();
        modern.setColor(edge);
        modern.setStrokeWidth(hovered ? 0.9F : 0.65F);
        modern.strokeRoundRect(card.left() + 0.5F, card.top() + 0.5F,
                card.right() - 0.5F, card.bottom() - 0.5F, 4.0F);
    }

    private void drawSelectedCard(Card card) {
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        modern.setColor(0x5C000000);
        modern.fillRoundRect(card.left() - 3, card.top() + 3, card.right() + 3, card.bottom() + 6, 6.0F);
        modern.setColor(0xCC12181B);
        modern.fillRoundRect(card.left(), card.top(), card.right(), card.bottom(), 5.0F);
        graphics.flush();
        // Subtle warm studio key lift behind the active character silhouette and deep scrim behind the labels.
        graphics.fillGradient(card.left() + 2, card.top() + 2, card.right() - 2, card.top() + 150,
                0x26E7B675, 0x0012181B);
        graphics.fillGradient(card.left() + 2, card.top() + 2, card.right() - 2, card.top() + 190,
                0x1E56686E, 0x0012181B);
        graphics.fillGradient(card.left() + 2, card.bottom() - 72, card.right() - 2, card.bottom() - 2,
                0x00000000, 0xD4070B0D);
        // Subtle tactical corner brackets echoing the field inventory and raid summary cards.
        int bx1 = card.left() + 5, by1 = card.top() + 5;
        int bx2 = card.right() - 5, by2 = card.bottom() - 5;
        graphics.fill(bx1, by1, bx1 + 7, by1 + 1, COLOR_CORNER_BRACKET);
        graphics.fill(bx1, by1 + 1, bx1 + 1, by1 + 7, COLOR_CORNER_BRACKET);
        graphics.fill(bx2 - 7, by1, bx2, by1 + 1, COLOR_CORNER_BRACKET);
        graphics.fill(bx2 - 1, by1 + 1, bx2, by1 + 7, COLOR_CORNER_BRACKET);
        graphics.fill(bx1, by2 - 1, bx1 + 7, by2, COLOR_CORNER_BRACKET);
        graphics.fill(bx1, by2 - 7, bx1 + 1, by2 - 1, COLOR_CORNER_BRACKET);
        graphics.fill(bx2 - 7, by2 - 1, bx2, by2, COLOR_CORNER_BRACKET);
        graphics.fill(bx2 - 1, by2 - 7, bx2, by2 - 1, COLOR_CORNER_BRACKET);
        graphics.flush();
        modern.setColor(COLOR_ACCENT);
        modern.setStrokeWidth(1.1F);
        modern.strokeRoundRect(card.left() + 0.5F, card.top() + 0.5F,
                card.right() - 0.5F, card.bottom() - 0.5F, 5.0F);
    }

    private void drawCardLabels(double mouseX, double mouseY) {
        var entries = worldEntries();
        int selection = selectedIndex();
        for (int index = 0; index < entries.size(); index++) {
            Card card = cardBounds(index, selection, entries.size());
            if (card == null) continue;
            int abs = Math.abs(card.offset());
            boolean selected = abs == 0;
            boolean hovered = inside(mouseX, mouseY, card.left(), card.top(), card.right(), card.bottom());
            String name = entries.get(index).getLevelName();
            float nameY = card.bottom() - (selected ? 48 : abs == 1 ? 37 : 33);
            float nameSize = selected ? 13.5F : abs == 1 ? 10.5F : 9.5F;
            int nameColor = selected ? COLOR_TEXT
                    : hovered ? COLOR_TEXT
                    : abs == 1 ? COLOR_CARD_NAME_IDLE : COLOR_MUTED;
            drawCenteredFittedText(name, card, nameY, nameColor, nameSize, selected);

            var rank = characterArmor.rank(name);
            String rankLabel = tr("menu.raidpack.worlds.rank",
                    rank == null ? "—" : Component.translatable(rank.titleKey()).getString());
            float rankY = card.bottom() - (selected ? 25 : abs == 1 ? 20 : 18);
            float rankSize = selected ? 9.5F : abs == 1 ? 8.5F : 7.5F;
            int rankColor = selected ? COLOR_ACCENT : abs == 1 ? COLOR_MUTED : COLOR_DIM;
            float badgeSize = rank != null && abs <= 1 ? (selected ? 12.0F : 10.0F) : 0.0F;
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

    private void drawCarouselIndicator(double mouseX, double mouseY) {
        var entries = worldEntries();
        int count = entries.size();
        if (count <= 1) return;
        int selection = selectedIndex();
        if (count > MAX_INDIVIDUAL_DOTS) {
            String counter = (selection + 1) + " / " + count;
            drawCenteredText(counter, CENTER_X, DOTS_CENTER_Y - 4.5F, COLOR_MUTED, 8.5F);
            return;
        }
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        int hoveredDot = dotAt(mouseX, mouseY);
        float totalWidth = dotGroupWidth(count);
        float cursor = CENTER_X - totalWidth / 2.0F;
        for (int i = 0; i < count; i++) {
            boolean active = i == selection;
            float w = active ? 18.0F : 6.0F;
            float h = 4.0F;
            int color = active ? COLOR_ACCENT : (i == hoveredDot ? 0xD0DCE2DF : 0x6C9AA6A3);
            modern.setColor(color);
            modern.fillRoundRect(cursor, DOTS_CENTER_Y - h / 2.0F, cursor + w, DOTS_CENTER_Y + h / 2.0F, 2.0F);
            cursor += w + 6.0F;
        }
    }

    private static float dotGroupWidth(int count) {
        // One active pill (18) + (count - 1) inactive dots (6) + (count - 1) gaps (6).
        return 18.0F + (count - 1) * 12.0F;
    }

    private int dotAt(double mouseX, double mouseY) {
        var entries = worldEntries();
        int count = entries.size();
        if (count <= 1 || count > MAX_INDIVIDUAL_DOTS) return -1;
        if (mouseY < DOTS_CENTER_Y - 8 || mouseY > DOTS_CENTER_Y + 8) return -1;
        int selection = selectedIndex();
        float cursor = CENTER_X - dotGroupWidth(count) / 2.0F;
        for (int i = 0; i < count; i++) {
            float w = i == selection ? 18.0F : 6.0F;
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

    private void drawActionPlates(double mouseX, double mouseY) {
        int hovered = buttonAt(mouseX, mouseY);
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            boolean enabled = isEnabled(index);
            if (button.style() == Style.ARROW) {
                if (!enabled) continue;
                Rect rect = buttonRect(button);
                boolean highlighted = index == hovered || (focusActions && index == focusedButton);
                drawPanel(rect.left(), rect.top(), rect.right(), rect.bottom(),
                        highlighted ? 0xD81E272B : 0xA811171A,
                        highlighted ? COLOR_ACCENT : 0x80626A6C,
                        4.0F, highlighted ? 0.9F : 0.65F, 0x3E000000);
                continue;
            }
            Rect rect = buttonRect(button);
            boolean isHovered = index == hovered;
            boolean focused = focusActions && index == focusedButton;
            if (button.style() == Style.PRIMARY) {
                ProjectYMenuArt.primaryButton(graphics, rect.left(), rect.top(),
                        rect.right(), rect.bottom(), isHovered, focused, enabled);
            } else if (button.action() == ButtonAction.DELETE) {
                ProjectYMenuArt.dangerActionButton(graphics, rect.left(), rect.top(),
                        rect.right(), rect.bottom(), isHovered, focused, enabled);
            } else {
                ProjectYMenuArt.menuActionButton(graphics, rect.left(), rect.top(),
                        rect.right(), rect.bottom(), isHovered, focused, enabled);
            }
        }
    }

    private void drawActionLabels(double mouseX, double mouseY) {
        int hovered = buttonAt(mouseX, mouseY);
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            boolean enabled = isEnabled(index);
            if (button.style() == Style.ARROW && !enabled) {
                continue;
            }
            Rect rect = buttonRect(button);
            boolean highlighted = enabled && (index == hovered || focusActions && index == focusedButton);
            int color = !enabled ? ProjectYMenuArt.DISABLED_TEXT
                    : highlighted ? COLOR_ACCENT : COLOR_TEXT;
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
                                : highlighted ? ProjectYMenuArt.DANGER_HOVER : ProjectYMenuArt.DANGER;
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
            drawPanel(300, 212, 660, 304, 0xD9101518, 0x99626A6C, 5.0F, 0.75F, 0x52000000);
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

    private void drawFigures(GuiGraphics graphics) {
        graphics.flush();
        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
        var entries = worldEntries();
        int selection = selectedIndex();
        characterArmor.request(minecraft, entries.stream()
                .map(WorldSelectionList.WorldListEntry::getLevelName).toList());
        for (int index = 0; index < entries.size(); index++) {
            Card card = cardBounds(index, selection, entries.size());
            if (card == null) continue;
            int abs = Math.abs(card.offset());
            float feetInset = abs == 0 ? 62 : abs == 1 ? 48 : 42;
            float pixelHeight = abs == 0 ? 174 : abs == 1 ? 152 : 132;
            float yaw = abs == 0 ? 10.0F : (card.offset() < 0 ? -12.0F : 12.0F);
            float brightness = abs == 0 ? 1.38F : abs == 1 ? 1.08F : 0.94F;
            // Reserve the foot of each card for its labels and rank insignia.
            ProjectYMenuFigure.render(graphics, card.left() + card.width() / 2.0F,
                    card.bottom() - feetInset, pixelHeight, yaw, time + index * 0.55F,
                    characterArmor.suitId(entries.get(index).getLevelName()), brightness);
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
        var entries = worldEntries();
        int selection = selectedIndex();
        for (int index = 0; index < entries.size(); index++) {
            Card card = cardBounds(index, selection, entries.size());
            if (card != null && inside(mouseX, mouseY, card.left(), card.top(), card.right(), card.bottom())) {
                return index;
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
