package com.example.examplemod.client;

import com.example.examplemod.content.LegacyArmorBalance;
import com.example.examplemod.ExampleMod;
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
import net.minecraft.resources.ResourceLocation;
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
    private static final int CAROUSEL_LEFT = 92;
    private static final int CAROUSEL_RIGHT = 868;
    private static final int CAROUSEL_TOP = 150;
    private static final int CAROUSEL_BOTTOM = 404;
    // Measured from the approved 1672x941 concept, in the 960x540 design space.
    private static final int NEIGHBOUR_OFFSET = 153;
    private static final int OUTER_CARD_STEP = 140;
    private static final ResourceLocation AMBER_GRAIN = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/characters/amber_grain.png");
    // The vanilla list owns saves and loads off screen, without painting visible rows.
    private static final int LIST_PARK_TOP = 40000;
    private static final int COLOR_TEXT = ProjectYMenuArt.TEXT;
    private static final int COLOR_MUTED = ProjectYMenuArt.MUTED;
    private static final int COLOR_DIM = ProjectYMenuArt.DIM;
    private static final int COLOR_ACCENT = ProjectYMenuArt.AMBER;

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("ВОЙТИ В ЗОНУ", 363, 424, 234, 39, Style.PRIMARY, ButtonAction.JOIN),
            new ButtonSpec("ПЕРЕИМЕНОВАТЬ", 355, 481, 84, 20, Style.TEXT, ButtonAction.RENAME),
            new ButtonSpec("ПЕРЕСОЗДАТЬ", 461, 481, 70, 20, Style.TEXT, ButtonAction.RECREATE),
            new ButtonSpec("+  СОЗДАТЬ ПЕРСОНАЖА", 30, 475, 152, 31, Style.SECONDARY, ButtonAction.CREATE),
            new ButtonSpec("←  НАЗАД", 30, 19, 82, 27, Style.BACK, ButtonAction.BACK),
            new ButtonSpec("УДАЛИТЬ", 554, 481, 50, 20, Style.LINK, ButtonAction.DELETE),
            new ButtonSpec("‹", 31, 244, 28, 52, Style.ARROW, ButtonAction.PREVIOUS),
            new ButtonSpec("›", 901, 244, 28, 52, Style.ARROW, ButtonAction.NEXT),
    };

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
            drawCardLabels();
            drawTitle();
            drawEmptyState();
            drawActionLabels(designMouseX, designMouseY);
            drawFigures(graphics);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawTitle() {
        drawCenteredText("ПЕРСОНАЖИ", CENTER_X, 61, COLOR_TEXT, 37, true);
        // The approved header uses a trefoil and two fine rules, rather than a counter.
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        FieldHudArt.line(modern, 369, 109, 463, 109, 0.6F, 0xB5E7B675);
        FieldHudArt.line(modern, 497, 109, 591, 109, 0.6F, 0xB5E7B675);
        drawRadiationMark(modern, CENTER_X, 109, 6.2F);
        drawCenteredText("Выберите персонажа для входа в Зону", CENTER_X, 121, COLOR_DIM, 10);
    }

    private static void drawRadiationMark(ExtendedGuiGraphics modern, float x, float y, float radius) {
        // Three filled annular sectors: no dependency on an OS symbol font.
        modern.setColor(COLOR_ACCENT);
        modern.fillCircle(x, y, 1.2F);
        for (int sector = 0; sector < 3; sector++) {
            for (int step = 0; step < 12; step++) {
                double angle = Math.toRadians(-150 + sector * 120 + step * 5);
                float cos = (float) Math.cos(angle);
                float sin = (float) Math.sin(angle);
                FieldHudArt.line(modern, x + cos * 2.7F, y + sin * 2.7F,
                        x + cos * radius, y + sin * radius, 0.65F, COLOR_ACCENT);
            }
        }
    }

    private int selectedIndex() {
        return worldEntries().indexOf(selectedEntry());
    }

    private record Card(int left, int top, int width, int height) {
        int right() { return left + width; }
        int bottom() { return top + height; }
    }

    private Card cardBounds(int index, int selection, int count) {
        // Wrap the neighbours without duplicating saves when fewer than five exist.
        int offset = Math.floorMod(index - selection + count / 2, count) - count / 2;
        if (Math.abs(offset) > 2) return null;
        boolean selected = offset == 0;
        int width = selected ? 160 : 126;
        int distance = offset == 0 ? 0
                : Integer.signum(offset) * (NEIGHBOUR_OFFSET + (Math.abs(offset) - 1) * OUTER_CARD_STEP);
        return new Card(CENTER_X + distance - width / 2,
                selected ? 154 : 170, width, selected ? 250 : 218);
    }

    private void drawPanel(int left, int top, int right, int bottom, int fill, int edge) {
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        // A translucent interior must not sit on a full plate of the border colour.
        // Stroke after filling, so the background remains visible through the glass.
        modern.setColor(fill);
        modern.fillRoundRect(left, top, right, bottom, 0.6F);
        modern.setColor(edge);
        modern.setStrokeWidth(0.65F);
        modern.strokeRoundRect(left + 0.35F, top + 0.35F, right - 0.35F, bottom - 0.35F, 0.6F);
    }

    private void drawCardPlates(double mouseX, double mouseY) {
        var entries = worldEntries();
        int selection = selectedIndex();
        for (int index = 0; index < entries.size(); index++) {
            Card card = cardBounds(index, selection, entries.size());
            if (card == null) continue;
            boolean hovered = inside(mouseX, mouseY, card.left(), card.top(), card.right(), card.bottom());
            if (index == selection) {
                drawSelectedCard(card);
            } else {
                drawPanel(card.left(), card.top(), card.right(), card.bottom(),
                        hovered ? 0xC82C3536 : 0xB0101518,
                        hovered ? COLOR_ACCENT : 0x99626A6C);
            }
            ProjectYMenuArt.nameScrim(graphics, card.left() + 1, card.bottom() - 58,
                    card.right() - 1, card.bottom() - 4);
        }
    }

    private void drawSelectedCard(Card card) {
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        int cut = 3;
        modern.setColor(0x99352B19);
        modern.fillRoundRect(card.left(), card.top() + cut, card.right(), card.bottom() - cut, 0);
        // Adjacent strips avoid overlapping alpha at the clipped corners.
        for (int row = 0; row < cut; row++) {
            float inset = cut - row - 0.5F;
            modern.fillRoundRect(card.left() + inset, card.top() + row,
                    card.right() - inset, card.top() + row + 1, 0);
            modern.fillRoundRect(card.left() + inset, card.bottom() - row - 1,
                    card.right() - inset, card.bottom() - row, 0);
        }
        float l = card.left() + 0.4F, r = card.right() - 0.4F;
        float t = card.top() + 0.4F, b = card.bottom() - 0.4F;
        float[] outline = {l + cut, t, r - cut, t, r, t + cut, r, b - cut,
                r - cut, b, l + cut, b, l, b - cut, l, t + cut, l + cut, t};
        for (int point = 2; point < outline.length; point += 2) {
            FieldHudArt.line(modern, outline[point - 2], outline[point - 1],
                    outline[point], outline[point + 1], 0.8F, COLOR_ACCENT);
        }
    }

    private void drawCardLabels() {
        var entries = worldEntries();
        int selection = selectedIndex();
        for (int index = 0; index < entries.size(); index++) {
            Card card = cardBounds(index, selection, entries.size());
            if (card == null) continue;
            boolean selected = index == selection;
            String name = entries.get(index).getLevelName();
            drawCenteredFittedText(name, card, card.bottom() - (selected ? 46 : 31),
                    selected ? COLOR_TEXT : COLOR_MUTED, selected ? 12.5F : 10, selected);
            var rank = characterArmor.rank(name);
            String rankLabel = "Ранг: " + (rank == null ? "—" : Component.translatable(rank.titleKey()).getString());
            drawCenteredFittedText(rankLabel, card, card.bottom() - (selected ? 28 : 16),
                    selected ? COLOR_ACCENT : COLOR_MUTED, 8);
            if (selected) {
                FieldHudArt.line(new ExtendedGuiGraphics(graphics), card.left() + 27, card.bottom() - 31,
                        card.right() - 27, card.bottom() - 31, 0.65F, COLOR_ACCENT);
                var suitId = characterArmor.suitId(name);
                var suit = suitId == null ? null : LegacyArmorBalance.definition(suitId);
                String line = suit == null ? "Костюм: не назначен" : "Костюм: " + suit.displayName();
                drawCenteredFittedText(line, card, card.bottom() - 13, COLOR_DIM, 8);
            }
        }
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
        String fitted = text;
        while (!fitted.isEmpty() && textWidth(fitted, size, bold) > card.width() - 20) {
            int end = fitted.offsetByCodePoints(fitted.length(), -1);
            fitted = fitted.substring(0, end);
            if (textWidth(fitted + "…", size, bold) <= card.width() - 20) {
                fitted += "…";
                break;
            }
        }
        drawCenteredText(fitted, card.left() + card.width() / 2.0F, y, color, size, bold);
    }

    private void drawActionPlates(double mouseX, double mouseY) {
        int hovered = buttonAt(mouseX, mouseY);
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            if (button.style() == Style.LINK || button.style() == Style.TEXT) {
                continue;
            }
            boolean enabled = isEnabled(index);
            boolean isHovered = index == hovered;
            boolean focused = focusActions && index == focusedButton;
            int fill = !enabled ? 0xD80A0E0F
                    : button.style() == Style.PRIMARY ? (isHovered ? 0xFFFFC566 : 0xFFE5B565)
                    : isHovered ? 0xD82C3536 : 0x70101518;
            int edge = !enabled ? 0x60414B4D
                    : focused && button.style() == Style.PRIMARY ? COLOR_TEXT
                    : focused || isHovered || button.style() == Style.PRIMARY ? COLOR_ACCENT : 0x99626A6C;
            drawPanel(button.left(), button.top(), button.right(), button.bottom(), fill, edge);
            if (button.style() == Style.PRIMARY && enabled) {
                graphics.flush();
                com.mojang.blaze3d.systems.RenderSystem.enableBlend();
                com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
                graphics.blit(AMBER_GRAIN, button.left() + 1, button.top() + 1,
                        button.width() - 2, button.height() - 2, 0, 0, 468, 78, 468, 78);
                graphics.flush();
                com.mojang.blaze3d.systems.RenderSystem.disableBlend();
            }
        }
    }

    private void drawActionLabels(double mouseX, double mouseY) {
        int hovered = buttonAt(mouseX, mouseY);
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            boolean enabled = isEnabled(index);
            boolean highlighted = enabled && (index == hovered || focusActions && index == focusedButton);
            int color = !enabled ? ProjectYMenuArt.DISABLED_TEXT
                    : highlighted ? COLOR_ACCENT : COLOR_TEXT;
            float center = button.left() + button.width() / 2.0F;
            switch (button.style()) {
                case PRIMARY -> {
                    int ink = enabled ? ProjectYMenuArt.ON_AMBER : ProjectYMenuArt.DISABLED_TEXT;
                    drawButtonLabel(modern, button, button.label(), 14, ink, false, true);
                }
                case BACK -> drawButtonLabel(modern, button, "НАЗАД", 9.5F, color, true, false);
                case ARROW -> {
                    float x = center;
                    float y = button.top() + button.height() / 2.0F;
                    boolean left = button.action() == ButtonAction.PREVIOUS;
                    float tip = x + (left ? -3 : 3);
                    float tail = x + (left ? 3 : -3);
                    FieldHudArt.line(modern, tail, y - 5.5F, tip, y, 1.15F, color);
                    FieldHudArt.line(modern, tip, y, tail, y + 5.5F, 1.15F, color);
                }
                case SECONDARY -> drawButtonLabel(modern, button, button.label(), 9, color, false, false);
                case TEXT -> drawButtonLabel(modern, button, button.label(), 8.2F, color, false, false);
                case LINK -> drawButtonLabel(modern, button, button.label(), 8.2F,
                        !enabled ? ProjectYMenuArt.DISABLED_TEXT
                                : highlighted ? ProjectYMenuArt.DANGER_HOVER : ProjectYMenuArt.DANGER, false, false);
            }
        }
        // Separators are part of the approved action row, with generous hit areas between them.
        FieldHudArt.line(modern, 449, 487, 449, 494, 0.5F, 0x997C8582);
        FieldHudArt.line(modern, 541, 487, 541, 494, 0.5F, 0x997C8582);
    }

    private record ButtonInk(float left, float top, float right, float bottom) {}

    /** Centre the visible glyph outlines, rather than the advance width or nominal line box. */
    private void drawButtonLabel(ExtendedGuiGraphics modern, ButtonSpec button, String text,
                                 float size, int color, boolean arrowBefore, boolean arrowAfter) {
        TextLayout layout = TextLayoutEngine.getInstance().lookupFormattedLayout(menuText(text, false));
        ButtonInk ink = buttonInkCache.computeIfAbsent(layout, this::measureButtonInk);
        float scale = size / 9.0F;
        float textWidth = (ink.right() - ink.left()) * scale;
        // drawArrow spans eight units plus half of its 0.8-unit stroke at each end.
        float arrowWidth = 8.8F;
        float gap = 7;
        float groupWidth = textWidth + (arrowBefore || arrowAfter ? gap + arrowWidth : 0);
        float left = button.left() + (button.width() - groupWidth) / 2;
        float centerY = button.top() + button.height() / 2.0F;
        float textLeft = left + (arrowBefore ? arrowWidth + gap : 0);
        float textY = centerY - (TextLayout.sBaselineOffset + (ink.top() + ink.bottom()) / 2) * scale;
        drawText(graphics, text, textLeft - ink.left() * scale, textY, color, size);
        if (arrowBefore || arrowAfter) {
            float arrowX = arrowBefore ? left + arrowWidth / 2
                    : left + textWidth + gap + arrowWidth / 2;
            drawArrow(modern, arrowX, centerY, arrowBefore, color);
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

    private static void drawArrow(ExtendedGuiGraphics modern, float x, float y, boolean left, int color) {
        float direction = left ? -1 : 1;
        FieldHudArt.line(modern, x - direction * 4, y, x + direction * 4, y, 0.8F, color);
        FieldHudArt.line(modern, x, y - 3.3F, x + direction * 4, y, 0.8F, color);
        FieldHudArt.line(modern, x + direction * 4, y, x, y + 3.3F, 0.8F, color);
    }

    private void drawEmptyPlate() {
        if (worldEntries().isEmpty()) {
            drawPanel(300, 220, 660, 310, 0xD9101518, 0x99626A6C);
        }
    }

    private void drawEmptyState() {
        if (!worldEntries().isEmpty()) return;
        boolean loading = worldList != null && worldList.children().stream()
                .anyMatch(entry -> !(entry instanceof WorldSelectionList.WorldListEntry));
        drawCenteredText(loading ? "ЗАГРУЗКА ПЕРСОНАЖЕЙ..." : "НЕТ ПЕРСОНАЖЕЙ",
                CENTER_X, 244, COLOR_TEXT, 13);
        if (!loading) {
            drawCenteredText("Создайте персонажа для первого выхода в Зону.",
                    CENTER_X, 276, COLOR_DIM, 10);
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
            boolean selected = index == selection;
            // Reserve the foot of each card for its labels.
            ProjectYMenuFigure.render(graphics, card.left() + card.width() / 2.0F,
                    card.bottom() - (selected ? 60 : 43), selected ? 174 : 154,
                    selected ? 10.0F : 14.0F, time + index * 0.55F,
                    characterArmor.suitId(entries.get(index).getLevelName()));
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
            case RECREATE -> {
                if (selected != null) {
                    selected.recreateWorld();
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
        int current = entries.indexOf(selectedEntry());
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
        return super.keyPressed(keyCode, scanCode, modifiers);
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
            case JOIN, RENAME, DELETE, RECREATE -> hasSelectedWorld();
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
            ButtonSpec button = BUTTONS[index];
            if (inside(mouseX, mouseY, button.left(), button.top(), button.right(), button.bottom())) {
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
        PRIMARY, SECONDARY, BACK, LINK, TEXT, ARROW
    }

    private enum ButtonAction {
        JOIN, CREATE, BACK, RENAME, DELETE, RECREATE, PREVIOUS, NEXT
    }
}
