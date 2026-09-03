package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

/**
 * Project Y's glass world browser. The vanilla world list remains the data
 * and interaction source; this screen only replaces its presentation and
 * routes the familiar world-management actions through the selected entry.
 */
public final class ProjectYWorldSelectionScreen extends SelectWorldScreen {
    private static final ResourceLocation BACKGROUND = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/project_y_title_background.png");
    private static final int BACKGROUND_WIDTH = 1536;
    private static final int BACKGROUND_HEIGHT = 1024;

    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;
    private static final int PANEL_LEFT = 190;
    private static final int PANEL_TOP = 58;
    private static final int PANEL_RIGHT = 1090;
    private static final int PANEL_BOTTOM = 662;
    private static final int LIST_LEFT = 220;
    private static final int LIST_WIDTH = 840;
    private static final int LIST_TOP = 158;
    private static final int LIST_BOTTOM = 490;

    private static final int COLOR_TEXT = 0xFFF2EEE5;
    private static final int COLOR_MUTED = 0xFFB0B9B2;
    private static final int COLOR_DIM = 0xFF74817A;
    private static final int COLOR_ACCENT = 0xFFFFB347;
    private static final int COLOR_ACCENT_SOFT = 0xFF9A6A35;
    private static final int COLOR_PANEL = 0xC4111B1D;
    private static final int COLOR_BUTTON = 0xB31A292A;
    private static final int COLOR_BUTTON_HOVER = 0xDC35433D;
    private static final int COLOR_BUTTON_BORDER = 0x7A6C8176;
    private static final int COLOR_BUTTON_BORDER_HOVER = 0xD3FFB347;
    private static final int COLOR_BUTTON_DISABLED = 0x55141D1E;
    private static final int COLOR_BORDER_DISABLED = 0x3A46524E;

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("ВОЙТИ В ЗОНУ", "ОТКРЫТЬ ВЫБРАННЫЙ МИР", 218, 516, 260, 46,
                    ButtonAction.JOIN),
            new ButtonSpec("СОЗДАТЬ МИР", "НОВАЯ ЭКСПЕДИЦИЯ", 500, 516, 260, 46,
                    ButtonAction.CREATE),
            new ButtonSpec("НАЗАД", "ВЕРНУТЬСЯ К ПОДГОТОВКЕ", 782, 516, 280, 46,
                    ButtonAction.BACK),
            new ButtonSpec("ПЕРЕИМЕНОВАТЬ", "ИЗМЕНИТЬ ПОЗЫВНОЙ", 218, 574, 260, 38,
                    ButtonAction.RENAME),
            new ButtonSpec("УДАЛИТЬ", "УБРАТЬ ИЗ АРХИВА", 500, 574, 260, 38,
                    ButtonAction.DELETE),
            new ButtonSpec("ПЕРЕСОЗДАТЬ", "ЗАПУСТИТЬ КОПИЮ", 782, 574, 280, 38,
                    ButtonAction.RECREATE),
    };

    private final Screen lastScreen;
    private WorldSelectionList worldList;
    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private int focusedButton;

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
                LIST_TOP, LIST_BOTTOM, 44, "", null);
        worldList.updateSize(LIST_WIDTH, DESIGN_HEIGHT, LIST_TOP, LIST_BOTTOM);
        worldList.setLeftPos(0);
        // The glass frame behind the list is our background. The default
        // ObjectSelectionList background would otherwise paint an opaque
        // rectangle across the centre of the screen.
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
        graphics.fill(0, 0, width, height, 0xFF080D0E);

        float scale = Math.max(width / (float) BACKGROUND_WIDTH, height / (float) BACKGROUND_HEIGHT);
        graphics.pose().pushPose();
        graphics.pose().translate(width * 0.5F, height * 0.5F, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.blit(BACKGROUND, -BACKGROUND_WIDTH / 2, -BACKGROUND_HEIGHT / 2, 0,
                0, 0, BACKGROUND_WIDTH, BACKGROUND_HEIGHT, BACKGROUND_WIDTH, BACKGROUND_HEIGHT);
        graphics.pose().popPose();

        graphics.fill(0, 0, width, height, 0xA0071012);
        graphics.fill(0, 0, Math.round(width * 0.56F), height, 0x26101D1D);
        graphics.fill(0, Math.round(height * 0.72F), width, height, 0x32101617);
    }

    private void drawWorldPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                double mouseX, double mouseY, float partialTick) {
        drawGlassPanel(graphics, modern, PANEL_LEFT, PANEL_TOP, PANEL_RIGHT, PANEL_BOTTOM);
        drawText(graphics, "АРХИВ ЭКСПЕДИЦИЙ", PANEL_LEFT + 26, PANEL_TOP + 20, COLOR_TEXT, 16);
        drawText(graphics, "ВЫБЕРИТЕ МИР ДЛЯ ВЫХОДА В ЗОНУ", PANEL_LEFT + 27,
                PANEL_TOP + 43, COLOR_DIM, 9);
        graphics.fill(PANEL_LEFT + 26, PANEL_TOP + 61, PANEL_RIGHT - 26,
                PANEL_TOP + 62, COLOR_ACCENT_SOFT);
        drawText(graphics, "СОХРАНЕНИЯ // ЛОКАЛЬНЫЙ КОНТУР", PANEL_LEFT + 29,
                PANEL_TOP + 72, COLOR_ACCENT, 8);

        drawListFrame(graphics, modern);
        if (worldList != null) {
            graphics.pose().pushPose();
            graphics.pose().translate(LIST_LEFT, 0.0F, 0.0F);
            worldList.render(graphics, (int) Math.round(mouseX - LIST_LEFT),
                    (int) Math.round(mouseY), partialTick);
            graphics.pose().popPose();
            drawWorldRows(graphics, modern, mouseX, mouseY);
        }

        for (int index = 0; index < BUTTONS.length; index++) {
            ButtonSpec button = BUTTONS[index];
            drawGlassButton(graphics, modern, button, index == focusedButton,
                    inside(mouseX, mouseY, button.left(), button.top(), button.right(), button.bottom()),
                    isEnabled(index));
        }

        String selected = selectedWorldName();
        drawText(graphics, selected == null ? "МИР НЕ ВЫБРАН" : "ВЫБРАН: " + selected,
                PANEL_LEFT + 29, PANEL_BOTTOM - 23, selected == null ? COLOR_DIM : COLOR_MUTED, 8);
    }

    private void drawListFrame(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        modern.setColor(0x7A49625C);
        modern.fillRoundRect(LIST_LEFT - 4, LIST_TOP - 5, LIST_LEFT + LIST_WIDTH + 4,
                LIST_BOTTOM + 5, 7.0F);
        modern.setColor(0x30111C1D);
        modern.fillRoundRect(LIST_LEFT, LIST_TOP, LIST_LEFT + LIST_WIDTH, LIST_BOTTOM, 5.0F);
        graphics.fill(LIST_LEFT + 12, LIST_TOP + 1, LIST_LEFT + LIST_WIDTH - 12,
                LIST_TOP + 2, 0x5F789087);
    }

    /** Draw readable Project Y rows over the data-backed vanilla list. */
    private void drawWorldRows(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               double mouseX, double mouseY) {
        int rowIndex = 0;
        boolean drewLoading = false;
        for (var entry : worldList.children()) {
            if (!(entry instanceof WorldSelectionList.WorldListEntry world)) {
                drewLoading = true;
                continue;
            }

            int top = LIST_TOP + 8 + rowIndex * 50;
            int bottom = top + 42;
            int left = LIST_LEFT + 24;
            int right = LIST_LEFT + LIST_WIDTH - 24;
            boolean selected = worldList.getSelectedOpt().orElse(null) == world;
            boolean hovered = inside(mouseX, mouseY, left, top, right, bottom);
            boolean active = selected || hovered;

            modern.setColor(active ? 0xB66C8176 : 0x70485D57);
            modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, 6.0F);
            modern.setColor(active ? 0xC92F403D : 0xA71A292A);
            modern.fillRoundRect(left, top, right, bottom, 5.0F);
            modern.setColor(active ? 0x8CFFF0C4 : 0x405A7068);
            modern.fillRoundRect(left + 2, top + 2, right - 2, top + 4, 2.0F);
            graphics.fill(left + 10, top + 9, left + 13, bottom - 9,
                    active ? COLOR_ACCENT : COLOR_ACCENT_SOFT);

            drawText(graphics, world.getLevelName(), left + 28, top + 9,
                    active ? COLOR_TEXT : COLOR_MUTED, 12);
            drawText(graphics, "СОХРАНЕНИЕ // ЛОКАЛЬНЫЙ КОНТУР", left + 29,
                    top + 28, active ? COLOR_ACCENT : COLOR_DIM, 7);
            drawText(graphics, String.format("%02d", rowIndex + 1), right - 28,
                    top + 14, active ? COLOR_ACCENT : COLOR_DIM, 8);
            rowIndex++;
        }

        if (drewLoading && rowIndex == 0) {
            drawTextCentered(graphics, "СКАНИРОВАНИЕ АРХИВА...", LIST_LEFT,
                    LIST_LEFT + LIST_WIDTH, LIST_TOP + 150, COLOR_DIM, 10);
        } else if (rowIndex == 0) {
            drawTextCentered(graphics, "СОХРАНЕНИЙ НЕ ОБНАРУЖЕНО", LIST_LEFT,
                    LIST_LEFT + LIST_WIDTH, LIST_TOP + 150, COLOR_DIM, 10);
        }
    }

    private void drawGlassButton(GuiGraphics graphics, ExtendedGuiGraphics modern, ButtonSpec button,
                                 boolean focused, boolean hovered, boolean enabled) {
        boolean active = enabled && (focused || hovered);
        int outer = !enabled ? COLOR_BORDER_DISABLED
                : active ? COLOR_BUTTON_BORDER_HOVER : COLOR_BUTTON_BORDER;
        int inner = !enabled ? COLOR_BUTTON_DISABLED : active ? COLOR_BUTTON_HOVER : COLOR_BUTTON;
        modern.setColor(outer);
        modern.fillRoundRect(button.left() - 1, button.top() - 1, button.right() + 1,
                button.bottom() + 1, 6.0F);
        modern.setColor(inner);
        modern.fillRoundRect(button.left(), button.top(), button.right(), button.bottom(), 5.0F);
        modern.setColor(!enabled ? 0x251E2B2A : active ? 0xA9FFF0C4 : 0x505A7068);
        modern.fillRoundRect(button.left() + 2, button.top() + 2, button.right() - 2,
                button.top() + 4, 2.0F);
        graphics.fill(button.left() + 8, button.top() + 8, button.left() + 10,
                button.bottom() - 8, !enabled ? 0x303F4843 : active ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
        int textColor = !enabled ? COLOR_DIM : active ? COLOR_TEXT : COLOR_MUTED;
        int labelSize = button.height() >= 45 ? 12 : 10;
        drawTextCentered(graphics, button.label(), button.left(), button.right(),
                button.height() >= 45 ? button.top() + 10 : button.top() + 8, textColor, labelSize);
        drawTextCentered(graphics, button.hint(), button.left(), button.right(),
                button.bottom() - 12, !enabled ? COLOR_DIM : active ? COLOR_ACCENT : COLOR_DIM, 7);
    }

    private void drawGlassPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                int left, int top, int right, int bottom) {
        modern.setColor(0x604F6761);
        modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, 10.0F);
        modern.setColor(COLOR_PANEL);
        modern.fillRoundRect(left, top, right, bottom, 9.0F);
        modern.setColor(0x5F789087);
        modern.fillRoundRect(left + 2, top + 2, right - 2, top + 5, 3.0F);
        graphics.fill(left + 17, top + 6, left + 19, bottom - 7, 0x263E504A);
        graphics.fill(right - 19, top + 7, right - 17, bottom - 8, 0x182C3B37);
    }

    private void activate(int index) {
        if (index < 0 || index >= BUTTONS.length || !isEnabled(index)) {
            return;
        }
        focusedButton = index;
        var selected = worldList == null ? null : worldList.getSelectedOpt().orElse(null);
        switch (BUTTONS[index].action()) {
            case JOIN -> {
                if (selected != null) {
                    selected.joinWorld();
                }
            }
            case CREATE -> CreateWorldScreen.openFresh(minecraft, this);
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
        WorldSelectionList.WorldListEntry customRow = worldEntryAt(designMouseX, designMouseY);
        if (customRow != null) {
            worldList.setSelected(customRow);
            return true;
        }
        if (worldList != null && worldList.mouseClicked(designMouseX - LIST_LEFT, designMouseY, button)) {
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (worldList != null) {
            return worldList.mouseScrolled(toDesignX(mouseX) - LIST_LEFT, toDesignY(mouseY), delta);
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (worldList != null && worldList.mouseDragged(toDesignX(mouseX) - LIST_LEFT,
                toDesignY(mouseY), button, dragX / layoutScale, dragY / layoutScale)) {
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (worldList != null && worldList.mouseReleased(toDesignX(mouseX) - LIST_LEFT,
                toDesignY(mouseY), button)) {
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (worldList != null && worldList.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DOWN || keyCode == GLFW.GLFW_KEY_RIGHT) {
            focusedButton = nextFocusable(focusedButton, 1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_LEFT) {
            focusedButton = nextFocusable(focusedButton, -1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER
                || keyCode == GLFW.GLFW_KEY_SPACE) {
            activate(focusedButton);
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
        if (worldList == null) {
            return null;
        }
        int rowIndex = 0;
        for (var entry : worldList.children()) {
            if (entry instanceof WorldSelectionList.WorldListEntry world) {
                int top = LIST_TOP + 8 + rowIndex * 50;
                if (inside(mouseX, mouseY, LIST_LEFT + 24, top,
                        LIST_LEFT + LIST_WIDTH - 24, top + 42)) {
                    return world;
                }
                rowIndex++;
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
        graphics.drawString(font, Component.literal(text), Math.round(x / scale), Math.round(y / scale), color, true);
        graphics.pose().popPose();
    }

    private void drawTextCentered(GuiGraphics graphics, String text, int left, int right,
                                  int y, int color, int size) {
        int textWidth = Math.round(font.width(text) * (size / 9.0F));
        drawText(graphics, text, left + (right - left - textWidth) / 2, y, color, size);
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
