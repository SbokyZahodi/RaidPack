package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Project Y's cinematic world browser. The vanilla world list remains the data
 * and interaction source; this screen only replaces its presentation and
 * routes the familiar world-management actions through the selected entry.
 */
public final class ProjectYWorldSelectionScreen extends SelectWorldScreen {
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;
    private static final int LIST_LEFT = 88;
    private static final int LIST_WIDTH = 642;
    private static final int LIST_TOP = 198;
    private static final int LIST_BOTTOM = 590;
    private static final int ROW_HEIGHT = 64;
    private static final int COLOR_TEXT = ProjectYMenuArt.TEXT;
    private static final int COLOR_MUTED = ProjectYMenuArt.MUTED;
    private static final int COLOR_DIM = ProjectYMenuArt.DIM;
    private static final int COLOR_ACCENT = ProjectYMenuArt.AMBER;

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("ВОЙТИ В ЗОНУ", "ОТКРЫТЬ ВЫБРАННЫЙ МИР", 800, 372, 392, 64,
                    ButtonAction.JOIN),
            new ButtonSpec("СОЗДАТЬ ПЕРСОНАЖА", "", 800, 452, 392, 46, ButtonAction.CREATE),
            new ButtonSpec("НАЗАД", "", 88, 632, 180, 44, ButtonAction.BACK),
            new ButtonSpec("ПЕРЕИМЕНОВАТЬ", "", 800, 522, 198, 36, ButtonAction.RENAME),
            new ButtonSpec("УДАЛИТЬ", "", 1010, 522, 182, 36, ButtonAction.DELETE),
            new ButtonSpec("ПЕРЕСОЗДАТЬ", "", 800, 568, 392, 36, ButtonAction.RECREATE),
    };

    private final Screen lastScreen;
    private WorldSelectionList worldList;
    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private int focusedButton;
    private boolean focusActions = true;
    private double scrollAmount;
    private boolean draggingScroll;

    public ProjectYWorldSelectionScreen(Screen lastScreen) {
        super(lastScreen);
        this.lastScreen = lastScreen;
    }

    @Override
    protected void init() {
        updateLayout();
        // SelectWorldScreen.tick() still services the vanilla search field.
        // Let the parent initialise its internal fields first, then remove
        // only its visible widgets before installing the Project Y layout.
        super.init();
        WorldSelectionList previousList = null;
        for (var child : children()) {
            if (child instanceof WorldSelectionList list) {
                previousList = list;
                break;
            }
        }
        clearWidgets();
        // Keep the one list created by SelectWorldScreen. It owns the
        // asynchronous LevelSummary load and therefore already knows about
        // the profile's saves; creating a second list can leave the custom
        // view stuck on its loading state.
        worldList = previousList != null ? previousList
                : new WorldSelectionList(this, minecraft, LIST_WIDTH, DESIGN_HEIGHT,
                LIST_TOP, LIST_BOTTOM, ROW_HEIGHT, "", null);
        worldList.updateSize(LIST_WIDTH, DESIGN_HEIGHT, LIST_TOP, LIST_BOTTOM);
        worldList.setLeftPos(0);
        // Vanilla retains save loading and entry lifecycle; custom rows own
        // presentation, scrolling and selection.
        worldList.setRenderBackground(false);
        worldList.setRenderTopAndBottom(false);
        worldList.setRenderSelection(false);
        addRenderableWidget(worldList);
        focusedButton = hasSelectedWorld() ? 0 : 1;
    }

    /** The vanilla list calls this while it loads; our buttons are drawn manually. */
    @Override
    public void updateButtonStatus(boolean hasSelection, boolean isSelectable) {
        // Selection state is read directly from worldList during rendering.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        drawBackground(graphics);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawWorldPanel(graphics, modern, designMouseX, designMouseY, partialTick);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawBackground(GuiGraphics graphics) {
        ProjectYMenuArt.background(graphics, width, height);
    }

    private void drawWorldPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                double mouseX, double mouseY, float partialTick) {
        drawText(graphics, "PROJECT Y / ЛОКАЛЬНЫЙ КОНТУР", 90, 76, COLOR_ACCENT, 9);
        drawText(graphics, "ПЕРСОНАЖИ", 86, 110, COLOR_TEXT, 38);
        drawText(graphics, "Каждый выход в Зону начинается здесь.", 90, 163, COLOR_MUTED, 11);
        if (worldList != null) {
            // render() polls the asynchronous save loader. Suppress vanilla visuals,
            // then draw the same entries with matching scroll and hit coordinates.
            graphics.enableScissor(0, 0, 0, 0);
            graphics.pose().pushPose();
            graphics.pose().translate(LIST_LEFT, 0, 0);
            worldList.render(graphics, -1, -1, partialTick);
            graphics.pose().popPose();
            graphics.disableScissor();
            drawWorldRows(graphics, modern, mouseX, mouseY);
        }

        String selected = selectedWorldName();
        drawText(graphics, "ДОСЬЕ / ВЫХОД В ЗОНУ", 802, 210, COLOR_ACCENT, 9);
        drawText(graphics, selected == null ? "ВЫБЕРИТЕ" : "ПОЗЫВНОЙ", 802, 245, COLOR_DIM, 10);
        drawFittedText(graphics, selected == null ? "ПЕРСОНАЖА" : selected,
                800, 268, 388, COLOR_TEXT, 26);
        drawText(graphics, selected == null ? "Выберите сохранение в списке слева."
                : "Локальное сохранение готово к открытию.", 802, 318, COLOR_MUTED, 10);
        int hovered = buttonAt(mouseX, mouseY);
        for (int index = 0; index < BUTTONS.length; index++) {
            drawGlassButton(graphics, modern, BUTTONS[index],
                    hovered >= 0 ? index == hovered : focusActions && index == focusedButton, isEnabled(index));
        }
        drawText(graphics, "TAB / ДЕЙСТВИЯ    ENTER / ВЫБРАТЬ    ESC / НАЗАД", 800, 651, COLOR_DIM, 8);
    }

    private void drawWorldRows(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               double mouseX, double mouseY) {
        scrollAmount = Math.max(0, Math.min(scrollAmount, maxScroll()));
        int rowIndex = 0;
        boolean loading = false;
        // GuiGraphics scissors use screen coordinates, ignoring the pose matrix.
        // Transform design bounds explicitly, just as we transform mouse input.
        graphics.enableScissor((int) Math.floor(originX + LIST_LEFT * layoutScale),
                (int) Math.floor(originY + LIST_TOP * layoutScale),
                (int) Math.ceil(originX + (LIST_LEFT + LIST_WIDTH) * layoutScale),
                (int) Math.ceil(originY + LIST_BOTTOM * layoutScale));
        try {
            for (var entry : worldList.children()) {
                if (!(entry instanceof WorldSelectionList.WorldListEntry world)) {
                    loading = true;
                    continue;
                }
                int top = rowTop(rowIndex);
                int bottom = top + ROW_HEIGHT - 8;
                int right = LIST_LEFT + LIST_WIDTH - 12;
                boolean selected = worldList.getSelectedOpt().orElse(null) == world;
                boolean hovered = mouseY >= LIST_TOP && mouseY < LIST_BOTTOM
                        && inside(mouseX, mouseY, LIST_LEFT, top, right, bottom);
                if (bottom > LIST_TOP && top < LIST_BOTTOM) {
                    modern.setColor(selected ? 0xEB354643 : hovered ? 0xDB304140 : 0xBA172426);
                    modern.fillRoundRect(LIST_LEFT, top, right, bottom, 3);
                    if (selected) {
                        modern.setColor(COLOR_ACCENT);
                        modern.fillRoundRect(LIST_LEFT, top + 12, LIST_LEFT + 3, bottom - 12, 1);
                    }
                    drawText(graphics, String.format("%02d", rowIndex + 1), LIST_LEFT + 20,
                            top + 21, selected ? COLOR_ACCENT : COLOR_DIM, 10);
                    drawFittedText(graphics, world.getLevelName(), LIST_LEFT + 58, top + 11,
                            LIST_WIDTH - 110, selected || hovered ? COLOR_TEXT : COLOR_MUTED, 15);
                    drawText(graphics, selected ? "ВЫБРАН ДЛЯ ВЫХОДА" : "ЛОКАЛЬНОЕ СОХРАНЕНИЕ",
                            LIST_LEFT + 59, top + 36, selected ? COLOR_ACCENT : COLOR_DIM, 8);
                }
                rowIndex++;
            }
        } finally {
            graphics.disableScissor();
        }
        if (rowIndex == 0) {
            drawText(graphics, loading ? "СКАНИРОВАНИЕ АРХИВА..." : "ЗДЕСЬ НАЧНЁТСЯ ВАША ИСТОРИЯ",
                    LIST_LEFT + 22, LIST_TOP + 104, COLOR_TEXT, 13);
            drawText(graphics, "Создайте персонажа для первого выхода в Зону.",
                    LIST_LEFT + 22, LIST_TOP + 133, COLOR_DIM, 10);
        }
        int viewport = LIST_BOTTOM - LIST_TOP;
        int content = rowIndex * ROW_HEIGHT + 8;
        if (content > viewport) {
            int thumb = Math.max(24, viewport * viewport / content);
            int top = LIST_TOP + Math.round((float) scrollAmount
                    / Math.max(1, maxScroll()) * (viewport - thumb));
            modern.setColor(0x806D817D);
            modern.fillRoundRect(LIST_LEFT + LIST_WIDTH - 4, top,
                    LIST_LEFT + LIST_WIDTH - 1, top + thumb, 1);
        }
    }

    private int rowTop(int index) {
        return LIST_TOP + 8 + index * ROW_HEIGHT - (int) scrollAmount;
    }

    private void drawGlassButton(GuiGraphics graphics, ExtendedGuiGraphics modern, ButtonSpec button,
                                 boolean active, boolean enabled) {
        boolean primary = button.action() == ButtonAction.JOIN;
        ProjectYMenuArt.button(modern, button.left(), button.top(), button.right(), button.bottom(),
                primary, active, enabled);
        int color = !enabled ? 0xFF89979A : primary ? 0xFF172022 : COLOR_TEXT;
        drawText(graphics, button.label(), button.left() + 20,
                button.top() + (button.height() <= 36 ? 12 : 15), color, primary ? 17 : 11);
        if (!button.hint().isEmpty()) {
            drawText(graphics, button.hint(), button.left() + 21, button.bottom() - 18,
                    enabled ? 0xFF514936 : COLOR_DIM, 8);
        }
    }

    private void drawFittedText(GuiGraphics graphics, String text, int x, int y, int maxWidth,
                                int color, int size) {
        int limit = Math.round(maxWidth * 9.0F / size);
        String fitted = font.width(text) <= limit ? text
                : font.plainSubstrByWidth(text, Math.max(0, limit - font.width("…"))) + "…";
        drawText(graphics, fitted, x, y, color, size);
    }

    private void activate(int index) {
        if (index < 0 || index >= BUTTONS.length || !isEnabled(index)) {
            return;
        }
        focusedButton = index;
        focusActions = true;
        ProjectYUiSounds.click();
        var selected = worldList == null ? null : worldList.getSelectedOpt().orElse(null);
        switch (BUTTONS[index].action()) {
            case JOIN -> {
                if (selected != null) {
                    selected.joinWorld();
                }
            }
            case CREATE -> minecraft.setScreen(new ProjectYCharacterCreationScreen(this));
            case BACK -> onClose();
            case RENAME -> selected.editWorld();
            case DELETE -> selected.deleteWorld();
            case RECREATE -> selected.recreateWorld();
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
        if (maxScroll() > 0 && inside(designMouseX, designMouseY,
                LIST_LEFT + LIST_WIDTH - 10, LIST_TOP, LIST_LEFT + LIST_WIDTH + 4, LIST_BOTTOM)) {
            draggingScroll = true;
            scrollToPointer(designMouseY);
            return true;
        }
        WorldSelectionList.WorldListEntry customRow = worldEntryAt(designMouseX, designMouseY);
        if (customRow != null) {
            focusActions = false;
            worldList.setSelected(customRow);
            ProjectYUiSounds.click();
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (inside(toDesignX(mouseX), toDesignY(mouseY),
                LIST_LEFT, LIST_TOP, LIST_LEFT + LIST_WIDTH, LIST_BOTTOM)) {
            scrollAmount = Math.max(0, Math.min(maxScroll(), scrollAmount - delta * ROW_HEIGHT * 0.75));
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingScroll && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            scrollToPointer(toDesignY(mouseY));
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingScroll = false;
        return true;
    }

    private int maxScroll() {
        return Math.max(0, worldEntries().size() * ROW_HEIGHT + 8 - (LIST_BOTTOM - LIST_TOP));
    }

    private java.util.List<WorldSelectionList.WorldListEntry> worldEntries() {
        return worldList == null ? java.util.List.of() : worldList.children().stream()
                .filter(WorldSelectionList.WorldListEntry.class::isInstance)
                .map(WorldSelectionList.WorldListEntry.class::cast).toList();
    }

    private void scrollToPointer(double y) {
        int viewport = LIST_BOTTOM - LIST_TOP;
        int content = worldEntries().size() * ROW_HEIGHT + 8;
        int thumb = Math.max(24, viewport * viewport / Math.max(1, content));
        scrollAmount = Math.max(0, Math.min(maxScroll(),
                (y - LIST_TOP - thumb / 2.0) / Math.max(1, viewport - thumb) * maxScroll()));
    }

    private void selectNextWorld(int direction) {
        var entries = worldEntries();
        if (entries.isEmpty()) {
            return;
        }
        int current = entries.indexOf(worldList.getSelectedOpt().orElse(null));
        int next = current < 0 ? direction > 0 ? 0 : entries.size() - 1
                : Math.max(0, Math.min(entries.size() - 1, current + direction));
        worldList.setSelected(entries.get(next));
        int top = LIST_TOP + 8 + next * ROW_HEIGHT;
        if (top - scrollAmount < LIST_TOP) {
            scrollAmount = top - LIST_TOP;
        } else if (top + ROW_HEIGHT - scrollAmount > LIST_BOTTOM) {
            scrollAmount = top + ROW_HEIGHT - LIST_BOTTOM;
        }
        scrollAmount = Math.max(0, Math.min(maxScroll(), scrollAmount));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            int direction = hasShiftDown() ? -1 : 1;
            int next = nextFocusable(focusedButton, direction);
            if (focusActions && (direction > 0 ? next <= focusedButton : next >= focusedButton)) {
                focusActions = false;
                if (!hasSelectedWorld()) {
                    selectNextWorld(1);
                }
            } else {
                focusedButton = focusActions ? next
                        : hasShiftDown() ? nextFocusable(0, -1) : hasSelectedWorld() ? 0 : 1;
                focusActions = true;
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DOWN || keyCode == GLFW.GLFW_KEY_RIGHT) {
            if (focusActions) {
                focusedButton = nextFocusable(focusedButton, 1);
            } else {
                selectNextWorld(1);
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_LEFT) {
            if (focusActions) {
                focusedButton = nextFocusable(focusedButton, -1);
            } else {
                selectNextWorld(-1);
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER
                || keyCode == GLFW.GLFW_KEY_SPACE) {
            activate(focusActions ? focusedButton : 0);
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

    @Override
    public void removed() {
        // worldList is the same instance owned by SelectWorldScreen. Let the
        // parent close its favicon textures once; closing entries here first
        // would make the parent hit "Icon already closed" on the same list.
        super.removed();
    }

    private boolean isEnabled(int index) {
        return switch (BUTTONS[index].action()) {
            case JOIN, RENAME, DELETE, RECREATE -> hasSelectedWorld();
            case CREATE, BACK -> true;
        };
    }

    private boolean hasSelectedWorld() {
        return worldList != null && worldList.getSelectedOpt().isPresent();
    }

    private String selectedWorldName() {
        return worldList == null ? null : worldList.getSelectedOpt()
                .map(WorldSelectionList.WorldListEntry::getLevelName).orElse(null);
    }

    private WorldSelectionList.WorldListEntry worldEntryAt(double mouseX, double mouseY) {
        if (worldList == null || mouseY < LIST_TOP || mouseY >= LIST_BOTTOM) {
            return null;
        }
        int rowIndex = 0;
        for (var entry : worldList.children()) {
            if (entry instanceof WorldSelectionList.WorldListEntry world) {
                int top = rowTop(rowIndex++);
                if (inside(mouseX, mouseY, LIST_LEFT, top,
                        LIST_LEFT + LIST_WIDTH - 12, top + ROW_HEIGHT - 8)) {
                    return world;
                }
            }
        }
        return null;
    }

    private int buttonAt(double mouseX, double mouseY) {
        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            if (inside(mouseX, mouseY, button.left(), button.top(), button.right(), button.bottom())) {
                return index;
            }
        }
        return -1;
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

    private void drawText(GuiGraphics graphics, String text, int x, int y, int color, int size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, Component.literal(text), Math.round(x / scale), Math.round(y / scale), color, false);
        graphics.pose().popPose();
    }

    private record ButtonSpec(String label, String hint, int left, int top, int width, int height,
                              ButtonAction action) {
        int right() {
            return left + width;
        }

        int bottom() {
            return top + height;
        }
    }

    private enum ButtonAction {
        JOIN, CREATE, BACK, RENAME, DELETE, RECREATE
    }
}
