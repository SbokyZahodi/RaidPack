package com.example.examplemod.client;

import com.example.examplemod.client.menu.ProjectYMenuVideo;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Character grid over the local saves. The vanilla world list stays the data
 * source; this screen only replaces its presentation.
 */
public final class ProjectYWorldSelectionScreen extends SelectWorldScreen {
    private static final int DESIGN_WIDTH = 1280;
    private static final int DESIGN_HEIGHT = 720;
    private static final int GRID_LEFT = 48;
    private static final int GRID_TOP = 138;
    private static final int GRID_BOTTOM = 598;
    private static final int COLS = 3;
    private static final int GAP = 12;
    private static final int CARD_W = 200;
    private static final int CARD_H = 224;
    private static final int DOSSIER_LEFT = 744;
    private static final int DOSSIER_RIGHT = 1232;
    private static final int COLOR_TEXT = ProjectYMenuArt.TEXT;
    private static final int COLOR_MUTED = ProjectYMenuArt.MUTED;
    private static final int COLOR_DIM = ProjectYMenuArt.DIM;
    private static final int COLOR_ACCENT = ProjectYMenuArt.AMBER;

    private static final ButtonSpec[] BUTTONS = {
            new ButtonSpec("ВОЙТИ В ЗОНУ", "", 748, 562, 484, 52, ButtonAction.JOIN),
            new ButtonSpec("ПЕРЕИМЕНОВАТЬ", "", 748, 626, 157, 38, ButtonAction.RENAME),
            new ButtonSpec("ПЕРЕСОЗДАТЬ", "", 913, 626, 157, 38, ButtonAction.RECREATE),
            new ButtonSpec("УДАЛИТЬ", "", 1078, 626, 154, 38, ButtonAction.DELETE),
            new ButtonSpec("←  НАЗАД", "", 48, 26, 108, 32, ButtonAction.BACK),
            new ButtonSpec("+  СОЗДАТЬ ПЕРСОНАЖА", "", 48, 628, 244, 46, ButtonAction.CREATE),
    };

    private final Screen lastScreen;
    private final ProjectYMenuVideo menuVideo = new ProjectYMenuVideo(this);
    private final ProjectYCharacterArmor characterArmor = new ProjectYCharacterArmor();
    private WorldSelectionList worldList;
    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private int focusedButton;
    private boolean focusActions;
    private double scrollAmount;
    private boolean draggingScroll;

    public ProjectYWorldSelectionScreen(Screen lastScreen) {
        super(lastScreen);
        this.lastScreen = lastScreen;
    }

    @Override
    protected void init() {
        updateLayout();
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
                : new WorldSelectionList(this, minecraft, CARD_W * COLS, DESIGN_HEIGHT,
                GRID_TOP, GRID_BOTTOM, 36, "", null);
        worldList.updateSize(CARD_W * COLS + GAP * (COLS - 1), DESIGN_HEIGHT, GRID_TOP, GRID_BOTTOM);
        worldList.setLeftPos(0);
        worldList.setRenderBackground(false);
        worldList.setRenderTopAndBottom(false);
        worldList.setRenderSelection(false);
        addRenderableWidget(worldList);
        focusedButton = indexOf(ButtonAction.CREATE);
        focusActions = false;
    }

    @Override
    public void updateButtonStatus(boolean hasSelection, boolean isSelectable) {
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);
        ensureSelection();

        if (menuVideo.draw(graphics, width, height)) {
            graphics.fillGradient(0, 0, width, height, 0x28080D10, 0x60060B0D);
        } else {
            ProjectYMenuArt.characterBackground(graphics, width, height);
        }
        graphics.flush();

        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            if (worldList != null) {
                graphics.enableScissor(0, 0, 0, 0);
                try {
                    worldList.render(graphics, -1, -1, partialTick);
                    graphics.flush();
                } finally {
                    graphics.disableScissor();
                }
            }
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawChrome(graphics, modern, designMouseX, designMouseY);
            graphics.flush();
            scissorDesign(graphics, GRID_LEFT, GRID_TOP, GRID_LEFT + gridWidth(), GRID_BOTTOM);
            try {
                drawCards(graphics, modern, designMouseX, designMouseY);
                graphics.flush();
            } finally {
                graphics.disableScissor();
            }
            drawFigures(graphics);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawChrome(GuiGraphics graphics, ExtendedGuiGraphics modern, double mouseX, double mouseY) {
        drawText(graphics, "ПЕРСОНАЖИ", 48, 80, COLOR_TEXT, 32);


        String selected = selectedWorldName();
        if (selected == null) {
            drawText(graphics, "ВЫБЕРИТЕ", 748, 150, COLOR_DIM, 12);
            drawText(graphics, "ПЕРСОНАЖА", 748, 176, COLOR_TEXT, 24);
        } else {
            drawWrapped(graphics, selected, 748, 146, 484, COLOR_TEXT, 24, 2);
            modern.setColor(0x50000000);
            modern.fillRoundRect(950, 518, 1040, 530, 6);
            var suit = characterArmor.suitId(selected) == null ? null
                    : com.example.examplemod.content.LegacyArmorBalance
                    .definition(characterArmor.suitId(selected));
            if (suit != null) {
                drawText(graphics, "Костюм: " + suit.displayName(), 748, 208, COLOR_MUTED, 10);
            }
        }

        int hovered = buttonAt(mouseX, mouseY);
        for (int index = 0; index < BUTTONS.length; index++) {
            drawAction(graphics, modern, BUTTONS[index],
                    hovered >= 0 ? index == hovered : focusActions && index == focusedButton,
                    isEnabled(index));
        }
        if (maxScroll() > 0) {
            drawScrollbar(modern);
        }
        var entries = worldEntries();
        if (entries.isEmpty()) {
            boolean loading = worldList != null && worldList.children().stream()
                    .anyMatch(entry -> !(entry instanceof WorldSelectionList.WorldListEntry));
            drawText(graphics, loading ? "ЗАГРУЗКА ПЕРСОНАЖЕЙ..." : "НЕТ ПЕРСОНАЖЕЙ",
                    GRID_LEFT + 8, GRID_TOP + 96, COLOR_TEXT, 13);
            drawText(graphics, "Создайте персонажа для первого выхода в Зону.",
                    GRID_LEFT + 8, GRID_TOP + 124, COLOR_DIM, 10);
        }
    }

    private void drawCards(GuiGraphics graphics, ExtendedGuiGraphics modern, double mouseX, double mouseY) {
        scrollAmount = Math.max(0, Math.min(scrollAmount, maxScroll()));
        var entries = worldEntries();
        var selected = worldList == null ? null : worldList.getSelectedOpt().orElse(null);
        for (int index = 0; index < entries.size(); index++) {
            int left = cardLeft(index);
            int top = cardTop(index);
            if (top + CARD_H <= GRID_TOP || top >= GRID_BOTTOM) {
                continue;
            }
            var world = entries.get(index);
            boolean isSelected = world == selected;
            boolean hovered = mouseY >= GRID_TOP && mouseY < GRID_BOTTOM
                    && inside(mouseX, mouseY, left, top, left + CARD_W, top + CARD_H);
            ProjectYMenuArt.characterCard(modern, left, top, left + CARD_W, top + CARD_H, isSelected, hovered);
            modern.setColor(0x50000000);
            modern.fillRoundRect(left + CARD_W / 2 - 28, top + CARD_H - 40,
                    left + CARD_W / 2 + 28, top + CARD_H - 32, 4);
            if (isSelected) {
                modern.setColor(COLOR_ACCENT);
                modern.fillRoundRect(left + CARD_W - 28, top + 10, left + CARD_W - 10, top + 28, 3);
                drawCheck(graphics, left + CARD_W - 24, top + 14);
            }
            int nameColor = isSelected || hovered ? COLOR_TEXT : COLOR_MUTED;
            drawFittedText(graphics, world.getLevelName(), left + 14, top + CARD_H - 26,
                    CARD_W - 28, nameColor, 13);
        }
    }

    private void drawFigures(GuiGraphics graphics) {
        float time = (System.currentTimeMillis() % 100000L) / 1000.0F;
        var entries = worldEntries();
        characterArmor.request(minecraft, entries.stream()
                .map(WorldSelectionList.WorldListEntry::getLevelName).toList());
        for (int index = 0; index < entries.size(); index++) {
            int top = cardTop(index);
            int portraitTop = Math.max(top + 8, GRID_TOP);
            int portraitBottom = Math.min(top + CARD_H - 40, GRID_BOTTOM);
            if (portraitBottom - portraitTop < 16) {
                continue;
            }
            int left = cardLeft(index);
            scissorDesign(graphics, left + 6, portraitTop, left + CARD_W - 6, portraitBottom);
            try {
                ProjectYMenuFigure.render(graphics, left + CARD_W / 2.0F, top + CARD_H - 42,
                        158, 14.0F, time + index * 0.55F,
                        characterArmor.suitId(entries.get(index).getLevelName()));
            } finally {
                graphics.disableScissor();
            }
        }
        String selected = selectedWorldName();
        if (selected != null) {
            scissorDesign(graphics, DOSSIER_LEFT + 16, 246, DOSSIER_RIGHT - 16, 542);
            try {
                ProjectYMenuFigure.render(graphics, (DOSSIER_LEFT + DOSSIER_RIGHT) / 2.0F, 530,
                        266, 10.0F, time, characterArmor.suitId(selected));
            } finally {
                graphics.disableScissor();
            }
        }
    }

    private void drawAction(GuiGraphics graphics, ExtendedGuiGraphics modern, ButtonSpec button,
                            boolean active, boolean enabled) {
        boolean primary = button.action() == ButtonAction.JOIN;
        if (primary) {
            ProjectYMenuArt.primaryButton(modern, button.left(), button.top(),
                    button.right(), button.bottom(), active, enabled);
        } else {
            ProjectYMenuArt.darkButton(modern, button.left(), button.top(),
                    button.right(), button.bottom(), active, enabled);
        }
        int color = !enabled ? 0xFF6E7C78 : button.action() == ButtonAction.DELETE ? 0xFFC96B5D : primary ? 0xFF1B241F
                : active ? COLOR_ACCENT : COLOR_TEXT;
        if (primary && enabled) {
            drawText(graphics, button.label(), button.left() + 20, button.top() + 17, color, 16);
            drawText(graphics, "→", button.right() - 36, button.top() + 16, color, 16);
            return;
        }
        int size = button.height() >= 42 ? 11 : 10;
        int x = button.left() + (button.width() - textWidth(button.label(), size)) / 2;
        int y = button.top() + (button.height() - size) / 2 - 1;
        drawText(graphics, button.label(), x, y, color, size);
    }

    private void drawScrollbar(ExtendedGuiGraphics modern) {
        int viewport = GRID_BOTTOM - GRID_TOP;
        int rows = (worldEntries().size() + COLS - 1) / COLS;
        int content = Math.max(viewport, rows * (CARD_H + GAP) - GAP);
        int thumb = Math.max(28, viewport * viewport / content);
        int top = GRID_TOP + (int) Math.round(scrollAmount / Math.max(1, maxScroll()) * (viewport - thumb));
        modern.setColor(COLOR_ACCENT);
        modern.fillRoundRect(684, top, 688, top + thumb, 1);
    }

    private void drawCheck(GuiGraphics graphics, int x, int y) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y + 6.0F, 0);
        graphics.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(45));
        graphics.fill(0, -1, 2, 4, 0xFF1B241F);
        graphics.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(-90));
        graphics.fill(0, -1, 8, 1, 0xFF1B241F);
        graphics.pose().popPose();
    }

    private int cardLeft(int index) {
        return GRID_LEFT + (index % COLS) * (CARD_W + GAP);
    }

    private int cardTop(int index) {
        return GRID_TOP + (index / COLS) * (CARD_H + GAP) - (int) scrollAmount;
    }

    private int gridWidth() {
        return COLS * CARD_W + (COLS - 1) * GAP;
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
        if (maxScroll() > 0 && inside(designMouseX, designMouseY,
                676, GRID_TOP, 696, GRID_BOTTOM)) {
            draggingScroll = true;
            scrollToPointer(designMouseY);
            return true;
        }
        int card = cardAt(designMouseX, designMouseY);
        if (card >= 0) {
            var entries = worldEntries();
            focusActions = false;
            worldList.setSelected(entries.get(card));
            scrollCardIntoView(card);
            ProjectYUiSounds.click();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (inside(toDesignX(mouseX), toDesignY(mouseY),
                GRID_LEFT, GRID_TOP, GRID_LEFT + gridWidth(), GRID_BOTTOM)) {
            scrollAmount = Math.max(0, Math.min(maxScroll(),
                    scrollAmount - delta * (CARD_H + GAP) * 0.65));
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
        int rows = (worldEntries().size() + COLS - 1) / COLS;
        int content = rows == 0 ? 0 : rows * (CARD_H + GAP) - GAP;
        return Math.max(0, content - (GRID_BOTTOM - GRID_TOP));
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

    private void scrollToPointer(double y) {
        int viewport = GRID_BOTTOM - GRID_TOP;
        int rows = (worldEntries().size() + COLS - 1) / COLS;
        int content = Math.max(1, rows * (CARD_H + GAP) - GAP);
        int thumb = Math.max(28, viewport * viewport / content);
        scrollAmount = Math.max(0, Math.min(maxScroll(),
                (y - GRID_TOP - thumb / 2.0) / Math.max(1, viewport - thumb) * maxScroll()));
    }

    private void scrollCardIntoView(int index) {
        int top = (index / COLS) * (CARD_H + GAP);
        int bottom = top + CARD_H;
        int view = GRID_BOTTOM - GRID_TOP;
        if (top < scrollAmount) {
            scrollAmount = top;
        } else if (bottom > scrollAmount + view) {
            scrollAmount = bottom - view;
        }
        scrollAmount = Math.max(0, Math.min(maxScroll(), scrollAmount));
    }

    private void moveSelection(int delta) {
        var entries = worldEntries();
        if (entries.isEmpty() || worldList == null) {
            return;
        }
        int current = entries.indexOf(worldList.getSelectedOpt().orElse(null));
        int next = current < 0 ? 0 : Math.max(0, Math.min(entries.size() - 1, current + delta));
        worldList.setSelected(entries.get(next));
        scrollCardIntoView(next);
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
                moveSelection(keyCode == GLFW.GLFW_KEY_DOWN ? COLS : 1);
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_UP) {
            if (focusActions) {
                focusedButton = nextFocusable(focusedButton, -1);
            } else {
                moveSelection(keyCode == GLFW.GLFW_KEY_UP ? -COLS : -1);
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

    @Override
    public void removed() {
        menuVideo.close();
        super.removed();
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

    private int cardAt(double mouseX, double mouseY) {
        if (worldList == null || mouseY < GRID_TOP || mouseY >= GRID_BOTTOM) {
            return -1;
        }
        var entries = worldEntries();
        for (int index = 0; index < entries.size(); index++) {
            int top = cardTop(index);
            if (top + CARD_H <= GRID_TOP || top >= GRID_BOTTOM) {
                continue;
            }
            if (inside(mouseX, mouseY, cardLeft(index), top, cardLeft(index) + CARD_W, top + CARD_H)) {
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

    private void scissorDesign(GuiGraphics graphics, int left, int top, int right, int bottom) {
        graphics.enableScissor(
                (int) Math.floor(originX + left * layoutScale),
                (int) Math.floor(originY + top * layoutScale),
                (int) Math.ceil(originX + right * layoutScale),
                (int) Math.ceil(originY + bottom * layoutScale));
    }

    private static boolean inside(double x, double y, int left, int top, int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    private void drawCentered(GuiGraphics graphics, String text, int centerX, int y, int color, int size) {
        drawText(graphics, text, centerX - textWidth(text, size) / 2, y, color, size);
    }

    private void drawFittedText(GuiGraphics graphics, String text, int x, int y, int maxWidth,
                                int color, int size) {
        int limit = Math.round(maxWidth * 9.0F / size);
        String fitted = font.width(text) <= limit ? text
                : font.plainSubstrByWidth(text, Math.max(0, limit - font.width("…"))) + "…";
        drawText(graphics, fitted, x, y, color, size);
    }

    private void drawWrapped(GuiGraphics graphics, String text, int x, int y, int maxWidth,
                             int color, int size, int maxLines) {
        int limit = Math.max(1, Math.round(maxWidth * 9.0F / size));
        List<String> lines = new ArrayList<>();
        String current = "";
        for (String word : text.split(" ")) {
            if (word.isEmpty()) {
                continue;
            }
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (font.width(candidate) <= limit) {
                current = candidate;
                continue;
            }
            if (!current.isEmpty()) {
                lines.add(current);
            }
            current = word;
            if (lines.size() == maxLines) {
                break;
            }
        }
        if (lines.size() < maxLines && !current.isEmpty()) {
            lines.add(current);
        }
        if (lines.isEmpty()) {
            lines.add(text);
        }
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (font.width(line) > limit) {
                line = font.plainSubstrByWidth(line, Math.max(0, limit - font.width("…"))) + "…";
            }
            drawText(graphics, line, x, y + i * (size + 2), color, size);
        }
    }

    private void drawText(GuiGraphics graphics, String text, int x, int y, int color, int size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, Component.literal(text), Math.round(x / scale), Math.round(y / scale), color, false);
        graphics.pose().popPose();
    }

    private int textWidth(String text, int size) {
        return Math.round(font.width(text) * (size / 9.0F));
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
