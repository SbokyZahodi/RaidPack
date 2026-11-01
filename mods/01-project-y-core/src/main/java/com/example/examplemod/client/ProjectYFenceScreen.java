package com.example.examplemod.client;

import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.SellFenceItemsPacket;
import com.example.examplemod.network.SortInventoryPacket;
import com.example.examplemod.medical.MedicalItem;
import com.tacz.guns.api.item.IAmmo;
import com.example.examplemod.network.SetInventoryGridPositionPacket;
import com.example.examplemod.inventory.InventoryItemSize;
import com.example.examplemod.inventory.ProjectYInventoryLayout;
import net.minecraft.client.Minecraft;
import com.example.examplemod.trade.ProjectYFenceCatalog;
import com.example.examplemod.trade.ProjectYFenceMenu;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;

/** Fence staging and sale screen. */
public final class ProjectYFenceScreen extends AbstractContainerScreen<ProjectYFenceMenu> {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = 28;
    private static final int SHELL_TOP = 22;
    private static final int SHELL_RIGHT = 932;
    private static final int SHELL_BOTTOM = 530;
    private static final int HEADER_TITLE_Y = SHELL_TOP + 22;
    private static final int HEADER_LINE = SHELL_TOP + 56;
    private static final int FOOTER_LINE = SHELL_BOTTOM - 31;

    private static final int SELL_PANEL_LEFT = 28;
    private static final int SELL_PANEL_RIGHT = 356;
    private static final int BACK_PANEL_LEFT = 372;
    private static final int BACK_PANEL_RIGHT = 932;
    private static final int PANEL_TOP = 76;
    private static final int PANEL_BOTTOM = 492;
    private static final int SELL_COLUMNS = 6;
    private static final int SELL_ROWS = 5;
    private static final int SELL_CELL = 44;
    private static final int SELL_GAP = 6;
    private static final int BACK_CELL = 45;
    private static final int BACK_GAP = 6;
    private static final int SELL_GRID_LEFT = SELL_PANEL_LEFT + (SELL_PANEL_RIGHT
            - SELL_PANEL_LEFT - sellGridWidth()) / 2;
    private static final int SELL_GRID_TOP = 152;
    private static final int BACK_GRID_LEFT = BACK_PANEL_LEFT + (BACK_PANEL_RIGHT
            - BACK_PANEL_LEFT - (ProjectYInventoryLayout.COLUMNS * BACK_CELL
                    + (ProjectYInventoryLayout.COLUMNS - 1) * BACK_GAP)) / 2;
    private static final int BACK_GRID_TOP = 152;
    private static final int BACK_GRID_BOTTOM = BACK_GRID_TOP
            + ProjectYInventoryLayout.ROWS * (BACK_CELL + BACK_GAP) - BACK_GAP;
    private static final int SELL_BUTTON_LEFT = SELL_PANEL_LEFT + 16;
    private static final int SELL_BUTTON_RIGHT = SELL_PANEL_RIGHT - 16;
    private static final int SELL_BUTTON_TOP = 446;
    private static final int SELL_BUTTON_BOTTOM = 474;
    private static final int TRANSFER_LEFT = BACK_PANEL_LEFT + 16;
    private static final int TRANSFER_RIGHT = BACK_PANEL_RIGHT - 16;
    private static final int TRANSFER_TOP = 446;
    private static final int TRANSFER_BOTTOM = 474;

    private static final int COLOR_BACKDROP = GlassTheme.BACKDROP;
    private static final int COLOR_SHELL = GlassTheme.SHELL;
    private static final int COLOR_SHELL_BORDER = GlassTheme.SHELL_BORDER;
    private static final int COLOR_SHELL_SHADOW = GlassTheme.SHELL_SHADOW;
    private static final int COLOR_PANEL = 0xD9101518;
    private static final int COLOR_PANEL_BORDER = 0x99626A6C;
    private static final int TOOLBAR_TOP = 118;
    private static final int TOOLBAR_HEIGHT = 26;
    private static final int LOOT_MAX_CELL = 54;
    private static final int COLOR_CELL = 0x6610171A;
    private static final int COLOR_CELL_BORDER = 0x70414B4D;
    private static final int COLOR_CELL_HOVER = 0xE82C3536;
    private static final int COLOR_ITEM_CARD = 0xDA212A2C;
    private static final int COLOR_CHIP = 0xC4182023;
    private static final int COLOR_TEXT = GlassTheme.TEXT;
    private static final int COLOR_MUTED = GlassTheme.MUTED;
    private static final int COLOR_DIM = GlassTheme.DIM;
    private static final int COLOR_ACCENT = GlassTheme.ACCENT;
    private static final int COLOR_ACCENT_SOFT = GlassTheme.ACCENT_SOFT;
    private static final int COLOR_ACCENT_GLOW = GlassTheme.ACCENT_GLOW;
    private static final int COLOR_GOLD = GlassTheme.GOLD;

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private List<BackpackEntry> backpackEntries = List.of();

    private BackpackFilter backpackFilter = BackpackFilter.ALL;
    private enum BackpackFilter {
        ALL("ВСЕ", PdaGlyphs.Icon.ALL_ITEMS), AMMO("БОЕПРИПАСЫ", PdaGlyphs.Icon.AMMUNITION),
        MEDICAL("МЕДИЦИНА", PdaGlyphs.Icon.MEDICAL), OTHER("ПРОЧЕЕ", PdaGlyphs.Icon.CRATE);

        private final String label;
        private final PdaGlyphs.Icon icon;

        BackpackFilter(String label, PdaGlyphs.Icon icon) {
            this.label = label;
            this.icon = icon;
        }

        boolean matches(ItemStack stack) {
            boolean ammo = IAmmo.getIAmmoOrNull(stack) != null;
            boolean medical = stack.getItem() instanceof MedicalItem;
            return switch (this) {
                case ALL -> true;
                case AMMO -> ammo;
                case MEDICAL -> medical;
                case OTHER -> !ammo && !medical;
            };
        }
    }

    private record BackpackEntry(int slot, ItemStack stack, int x, int y, int width, int height) {}

    public static void applyServerLayout(int containerId, Map<Integer, ProjectYInventoryLayout.Placement> layout) {
        if (Minecraft.getInstance().screen instanceof ProjectYFenceScreen screen
                && screen.menu.containerId == containerId) {
            screen.menu.applyLayout(layout);
            screen.updateBackpackEntries();
        }
    }

    private void updateBackpackEntries() {
        List<Integer> order = new ArrayList<>();
        Map<Integer, InventoryItemSize> sizes = new HashMap<>();
        for (int slot = 0; slot < ProjectYFenceMenu.PLAYER_SLOT_COUNT; slot++) {
            ItemStack stack = menu.slots.get(slot).getItem();
            if (slot != menu.getActiveInventorySlot() && !stack.isEmpty()) {
                order.add(slot);
                sizes.put(slot, InventoryItemSize.resolve(stack));
            }
        }
        var positions = ProjectYInventoryLayout.normalizeLayout(order, sizes, menu.getLayout());
        List<BackpackEntry> entries = new ArrayList<>();
        for (int slot : order) {
            var position = positions.get(slot);
            var size = sizes.get(slot);
            if (position != null) entries.add(new BackpackEntry(slot, menu.slots.get(slot).getItem(),
                    position.x(), position.y(), size.width(), size.height()));
        }
        backpackEntries = List.copyOf(entries);
    }

    private int[] backpackRect(BackpackEntry entry) {
        int left = BACK_GRID_LEFT + entry.x() * (BACK_CELL + BACK_GAP);
        int top = BACK_GRID_TOP + entry.y() * (BACK_CELL + BACK_GAP);
        return new int[]{left, top, left + entry.width() * (BACK_CELL + BACK_GAP) - BACK_GAP,
                top + entry.height() * (BACK_CELL + BACK_GAP) - BACK_GAP};
    }

    public ProjectYFenceScreen(ProjectYFenceMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    private static int sellGridWidth() {
        return SELL_COLUMNS * SELL_CELL + (SELL_COLUMNS - 1) * SELL_GAP;
    }

    @Override
    protected void init() {
        imageWidth = DESIGN_WIDTH;
        imageHeight = DESIGN_HEIGHT;
        updateLayout();
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        // The full background is drawn in render() because this screen uses a
        // responsive design-space transform instead of AbstractContainerScreen's
        // fixed vanilla image rectangle.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        updateBackpackEntries();
        if (!menu.getCarried().isEmpty()) backpackFilter = BackpackFilter.ALL;
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        GlassTheme.drawBackdrop(graphics, width, height);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawSellPanel(graphics, modern, designMouseX, designMouseY);
            drawBackpackPanel(graphics, modern, designMouseX, designMouseY);
            renderFloatingStack(graphics, designMouseX, designMouseY);
            ItemStack hovered = stackAt(designMouseX, designMouseY);
            if (!hovered.isEmpty()) {
                GlassHoverCard.draw(graphics, modern, font, GlassHoverCard.ofItem(hovered),
                        designMouseX, designMouseY, SHELL_LEFT, PANEL_TOP, SHELL_RIGHT, FOOTER_LINE,
                        GlassHoverCard.AMBER, GlassHoverCard.AMBER_SOFT);

            }
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 && button != 1) {
            return true;
        }
        double designX = toDesignX(mouseX);
        double designY = toDesignY(mouseY);
        updateBackpackEntries();

        if (button == 0 && menu.getCarried().isEmpty()) {
            for (BackpackFilter filter : BackpackFilter.values()) {
                int[] rect = filterRect(filter);
                if (inside(designX, designY, rect[0], rect[1], rect[2], rect[3])) {
                    backpackFilter = filter;
                    return true;
                }
            }
            int[] rect = sortButtonRect();
            if (inside(designX, designY, rect[0], rect[1], rect[2], rect[3])) {
                requestSort();
                return true;
            }
        }

        if (inside(designX, designY, SELL_BUTTON_LEFT, SELL_BUTTON_TOP,
                SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM) && payout() > 0) {
            ProjectYUiSounds.coin();
            ModNetworking.sendToServer(new SellFenceItemsPacket());
            return true;
        }

        if (button == 0 && backpackEntries.stream().anyMatch(entry -> ProjectYFenceCatalog.isSellable(entry.stack()))
                && inside(designX, designY, TRANSFER_LEFT, TRANSFER_TOP, TRANSFER_RIGHT, TRANSFER_BOTTOM)
                && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, 0);
            ProjectYUiSounds.itemPlace();
            return true;
        }

        int slot = slotAt(designX, designY);
        if (slot >= 0 && minecraft.gameMode != null && minecraft.player != null) {
            ItemStack carriedBefore = menu.getCarried().copy();
            ItemStack slotBefore = menu.slots.get(slot).getItem();
            ClickType clickType = hasShiftDown() ? ClickType.QUICK_MOVE : ClickType.PICKUP;
            minecraft.gameMode.handleInventoryMouseClick(
                    menu.containerId, slot, button, clickType, minecraft.player);
            if (slot < ProjectYFenceMenu.PLAYER_SLOT_COUNT && !carriedBefore.isEmpty()
                    && slotBefore.isEmpty() && clickType == ClickType.PICKUP) {
                int column = (int) ((designX - BACK_GRID_LEFT) / (BACK_CELL + BACK_GAP));
                int row = (int) ((designY - BACK_GRID_TOP) / (BACK_CELL + BACK_GAP));
                ModNetworking.sendToServer(new SetInventoryGridPositionPacket(slot, column, row));
            }
            if (clickType == ClickType.QUICK_MOVE || !carriedBefore.isEmpty()) {
                ProjectYUiSounds.itemPlace();
            } else if (!slotBefore.isEmpty()) {
                ProjectYUiSounds.itemPickup();
            }
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        // Slot positions are neutral, so vanilla's drag-paint bookkeeping has
        // nothing to hold on to; pick up and place with clicks instead.
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_E) {
            onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_R) {
            requestSort();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Total payout the fence would pay for the staged stacks right now. */
    private int payout() {
        int total = 0;
        for (int slot = 0; slot < ProjectYFenceMenu.SELL_SLOT_COUNT; slot++) {
            total += ProjectYFenceCatalog.priceFor(
                    menu.getSellContainer().getItem(slot));
        }
        return total;
    }

    private int slotAt(double x, double y) {
        for (int row = 0; row < SELL_ROWS; row++) {
            for (int col = 0; col < SELL_COLUMNS; col++) {
                int left = SELL_GRID_LEFT + col * (SELL_CELL + SELL_GAP);
                int top = SELL_GRID_TOP + row * (SELL_CELL + SELL_GAP);
                if (inside(x, y, left, top, left + SELL_CELL, top + SELL_CELL)) {
                    return ProjectYFenceMenu.SELL_SLOT_START + row * SELL_COLUMNS + col;
                }
            }
        }
        for (BackpackEntry entry : backpackEntries) {
            int[] rect = backpackRect(entry);
            if (inside(x, y, rect[0], rect[1], rect[2], rect[3])) return backpackFilter.matches(entry.stack()) ? entry.slot() : -1;
        }
        if (!menu.getCarried().isEmpty() && inside(x, y, BACK_GRID_LEFT, BACK_GRID_TOP,
                BACK_GRID_LEFT + ProjectYInventoryLayout.COLUMNS * (BACK_CELL + BACK_GAP) - BACK_GAP,
                BACK_GRID_BOTTOM)) {
            Map<Integer, ProjectYInventoryLayout.Placement> positions = new HashMap<>();
            Map<Integer, InventoryItemSize> sizes = new HashMap<>();
            for (BackpackEntry entry : backpackEntries) {
                positions.put(entry.slot(), new ProjectYInventoryLayout.Placement(entry.x(), entry.y()));
                sizes.put(entry.slot(), new InventoryItemSize(entry.width(), entry.height()));
            }
            var requested = new ProjectYInventoryLayout.Placement(
                    (int) ((x - BACK_GRID_LEFT) / (BACK_CELL + BACK_GAP)),
                    (int) ((y - BACK_GRID_TOP) / (BACK_CELL + BACK_GAP)));
            if (!ProjectYInventoryLayout.canPlaceAt(positions, sizes, -1, requested,
                    InventoryItemSize.resolve(menu.getCarried()))) return -1;
            for (int slot = 0; slot < ProjectYFenceMenu.PLAYER_SLOT_COUNT; slot++) {
                if (slot != menu.getActiveInventorySlot() && minecraft.player != null
                        && slot != minecraft.player.getInventory().selected
                        && menu.slots.get(slot).getItem().isEmpty()) return slot;
            }
        }
        return -1;
    }

    private ItemStack stackAt(double x, double y) {
        int slot = slotAt(x, y);
        return slot >= 0 ? menu.slots.get(slot).getItem() : ItemStack.EMPTY;
    }

    private void drawSellPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               double mouseX, double mouseY) {
        drawPanel(modern, SELL_PANEL_LEFT, PANEL_TOP, SELL_PANEL_RIGHT, PANEL_BOTTOM);

        for (int row = 0; row < SELL_ROWS; row++) {
            for (int col = 0; col < SELL_COLUMNS; col++) {
                int left = SELL_GRID_LEFT + col * (SELL_CELL + SELL_GAP);
                int top = SELL_GRID_TOP + row * (SELL_CELL + SELL_GAP);
                boolean hovered = inside(mouseX, mouseY, left, top,
                        left + SELL_CELL, top + SELL_CELL);
                ItemStack stack = menu.getSellContainer().getItem(row * SELL_COLUMNS + col);
                drawFlatCell(modern, left, top, left + SELL_CELL, top + SELL_CELL,
                        hovered, !stack.isEmpty());
                if (!stack.isEmpty()) {
                    drawGridStack(graphics, modern, stack, left, top, left + SELL_CELL, top + SELL_CELL, 1.0F);
                }
            }
        }

        int payout = payout();
        boolean sellHover = inside(mouseX, mouseY, SELL_BUTTON_LEFT, SELL_BUTTON_TOP,
                SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM);
        boolean active = payout > 0;
        roundRect(modern, SELL_BUTTON_LEFT, SELL_BUTTON_TOP, SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM,
                active ? sellHover ? COLOR_GOLD : COLOR_ACCENT : COLOR_CELL_BORDER, 4.0F);
        roundRect(modern, SELL_BUTTON_LEFT + 1, SELL_BUTTON_TOP + 1,
                SELL_BUTTON_RIGHT - 1, SELL_BUTTON_BOTTOM - 1,
                active ? sellHover ? 0xEB49371E : 0xDE352B19 : COLOR_CELL, 3.0F);
        drawTextCentered(graphics, Component.literal(formatRoubles(payout) + " \u20bd"),
                SELL_BUTTON_LEFT, SELL_BUTTON_RIGHT, SELL_BUTTON_TOP + 10,
                active ? sellHover ? COLOR_GOLD : COLOR_ACCENT : COLOR_DIM);
    }

    private void drawBackpackPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   double mouseX, double mouseY) {
        drawPanel(modern, BACK_PANEL_LEFT, PANEL_TOP, BACK_PANEL_RIGHT, PANEL_BOTTOM);
        String title = Component.translatable("fence.examplemod.backpack").getString();
        drawPanelHeader(graphics, BACK_PANEL_LEFT, BACK_PANEL_RIGHT, PANEL_TOP, title);
        String balance = Component.translatable("fence.examplemod.balance").getString();
        int balanceX = BACK_PANEL_LEFT + 16 + font.width(title) + 24;
        drawText(graphics, balance, balanceX, PANEL_TOP + 13, COLOR_MUTED);
        drawText(graphics, formatRoubles(menu.getRoubles()) + " \u20bd", balanceX + font.width(balance) + 6,
                PANEL_TOP + 13, COLOR_ACCENT);
        drawFilters(graphics, modern, mouseX, mouseY);
        drawSortButton(graphics, modern, mouseX, mouseY);

        for (int row = 0; row < ProjectYInventoryLayout.ROWS; row++) {
            for (int col = 0; col < ProjectYInventoryLayout.COLUMNS; col++) {
                drawBackCell(graphics, modern, mouseX, mouseY, col,
                        BACK_GRID_TOP + row * (BACK_CELL + BACK_GAP),
                        ItemStack.EMPTY);
            }
        }
        for (BackpackEntry entry : backpackEntries) {
            int[] rect = backpackRect(entry);
            boolean matches = backpackFilter.matches(entry.stack());
            boolean hovered = matches && inside(mouseX, mouseY, rect[0], rect[1], rect[2], rect[3]);
            drawFlatCell(modern, rect[0], rect[1], rect[2], rect[3], hovered, true);
            drawGridStack(graphics, modern, entry.stack(), rect[0], rect[1], rect[2], rect[3], 1.0F);
            if (!matches) {
                graphics.pose().pushPose();
                graphics.pose().translate(0.0F, 0.0F, 250.0F);
                roundRect(modern, rect[0], rect[1], rect[2], rect[3], 0xD6101518, 4.0F);
                graphics.pose().popPose();
            }
        }

        boolean available = backpackEntries.stream().anyMatch(entry -> ProjectYFenceCatalog.isSellable(entry.stack()));
        boolean hovered = inside(mouseX, mouseY, TRANSFER_LEFT, TRANSFER_TOP, TRANSFER_RIGHT, TRANSFER_BOTTOM);
        drawActionButton(modern, TRANSFER_LEFT, TRANSFER_TOP,
                TRANSFER_RIGHT, TRANSFER_BOTTOM, available && hovered);
        drawTextCentered(graphics, Component.translatable("fence.examplemod.stage_all"), TRANSFER_LEFT, TRANSFER_RIGHT,
                TRANSFER_TOP + 10, available ? COLOR_TEXT : COLOR_DIM);
    }

    private void drawBackCell(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY, int col, int top, ItemStack stack) {
        int left = BACK_GRID_LEFT + col * (BACK_CELL + BACK_GAP);
        boolean hovered = inside(mouseX, mouseY, left, top, left + BACK_CELL, top + BACK_CELL);
        drawFlatCell(modern, left, top, left + BACK_CELL, top + BACK_CELL,
                hovered, !stack.isEmpty());
        if (!stack.isEmpty()) {
            GlassItemIcons.renderScaled(graphics, font, stack,
                    left + BACK_CELL / 2, top + BACK_CELL / 2 + 1,
                    cellIconScale(BACK_CELL));
        }
    }

    private float cellIconScale(int cellSize) {
        return Math.max(1.0F, (cellSize - 12) / 16.0F);
    }

    private void renderFloatingStack(GuiGraphics graphics, double designMouseX, double designMouseY) {
        ItemStack carried = menu.getCarried();
        if (carried.isEmpty()) {
            return;
        }
        int x = (int) designMouseX;
        int y = (int) designMouseY;
        float scale = 2.0F;
        int half = Math.round(8.0F * scale);
        graphics.fill(x - 1, y + 1, x + 19, y + 20, COLOR_SHELL_SHADOW);
        graphics.fill(x - 2, y - 2, x + 18, y + 18, COLOR_ACCENT_GLOW);
        GlassItemIcons.withSmoothFiltering(graphics, carried, () -> {
            graphics.pose().pushPose();
            graphics.pose().translate(x + 8, y + 8, 0.0F);
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.renderItem(carried, -8, -8);
            graphics.pose().popPose();
        });
        graphics.renderItemDecorations(font, carried, x + half * 2 - 16, y + half * 2 - 16);
    }

    private void roundRect(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                           int color, float radius) {
        GlassTheme.fillRoundRect(modern, left, top, right, bottom, color, radius);
    }
    private void drawPanel(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        roundRect(modern, left - 1, top - 1, right + 1, bottom + 1, COLOR_PANEL_BORDER, 8.0F);
        roundRect(modern, left, top, right, bottom, COLOR_PANEL, 7.0F);
    }
    private void drawFlatCell(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                              boolean hovered, boolean occupied) {
        if (hovered || occupied) {
            roundRect(modern, left, top, right, bottom, hovered ? (occupied ? COLOR_ACCENT : COLOR_ACCENT_SOFT) : COLOR_PANEL_BORDER, 4.0F);
            roundRect(modern, left + 1, top + 1, right - 1, bottom - 1, hovered ? COLOR_CELL_HOVER : COLOR_ITEM_CARD, 3.0F);
        } else {
            drawEmptyCell(modern, left, top, right, bottom);
        }
    }
    private void drawPanelHeader(GuiGraphics graphics, int left, int right, int top, String title) {
        drawText(graphics, title, left + 16, top + 14, COLOR_TEXT);
    }
    private void drawActionButton(ExtendedGuiGraphics modern, int left, int top, int right, int bottom, boolean hovered) {
        roundRect(modern, left, top, right, bottom, hovered ? COLOR_ACCENT_SOFT : COLOR_CELL_BORDER, 4.0F);
        roundRect(modern, left + 1, top + 1, right - 1, bottom - 1, hovered ? COLOR_CELL_HOVER : COLOR_CELL, 3.0F);
    }
    private int gridLeft() { return BACK_GRID_LEFT; }
    private int gridWidth() { return ProjectYInventoryLayout.COLUMNS * BACK_CELL + (ProjectYInventoryLayout.COLUMNS - 1) * BACK_GAP; }
    private boolean isInsideRect(double x, double y, int[] rect) { return inside(x, y, rect[0], rect[1], rect[2], rect[3]); }
    private String fitText(String text, int width) {
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, Math.max(0, width - font.width("\u2026"))) + "\u2026";
    }
    private void drawText(GuiGraphics graphics, String text, int x, int y, int color) {
        drawText(graphics, Component.literal(text), x, y, color);
    }
    private void drawEmptyCell(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        roundRect(modern, left + 1, top + 1, right - 1, bottom - 1, COLOR_CELL, 3.0F);
        modern.setColor(COLOR_CELL_BORDER);
        modern.setStrokeWidth(0.6F);
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, 4.0F);
    }

    private int[] filterRect(BackpackFilter target) {
        int left = gridLeft();
        int naturalWidth = 0;
        for (BackpackFilter filter : BackpackFilter.values()) {
            naturalWidth += filterWidth(filter);
        }
        int availableWidth = sortButtonRect()[0] - left - 8 - 18;
        float scale = Math.min(1.0F, availableWidth / (float) naturalWidth);
        for (BackpackFilter filter : BackpackFilter.values()) {
            int width = Math.round(filterWidth(filter) * scale);
            if (filter == target) {
                return new int[]{left, TOOLBAR_TOP, left + width, TOOLBAR_TOP + TOOLBAR_HEIGHT};
            }
            left += width + 6;
        }
        throw new IllegalArgumentException("Unknown backpack filter");
    }

    private int filterWidth(BackpackFilter filter) {
        return font.width(filter.label) + 20 + (filter.icon == null ? 0 : 18);
    }

    private void drawFilters(GuiGraphics graphics, ExtendedGuiGraphics modern, double mouseX, double mouseY) {
        boolean disabled = !menu.getCarried().isEmpty();
        for (BackpackFilter filter : BackpackFilter.values()) {
            int[] rect = filterRect(filter);
            boolean selected = backpackFilter == filter;
            boolean hovered = !disabled && isInsideRect(mouseX, mouseY, rect);
            roundRect(modern, rect[0], rect[1], rect[2], rect[3],
                    selected ? COLOR_ACCENT : hovered ? COLOR_PANEL_BORDER : COLOR_CELL_BORDER, 4.0F);
            roundRect(modern, rect[0] + 1, rect[1] + 1, rect[2] - 1, rect[3] - 1,
                    selected ? 0xDE352B19 : hovered ? COLOR_CELL_HOVER : COLOR_CHIP, 3.0F);
            int color = disabled ? COLOR_DIM : selected ? COLOR_ACCENT : COLOR_MUTED;
            int textLeft = rect[0] + 10;
            if (filter.icon != null) {
                PdaGlyphs.draw(modern, filter.icon, textLeft, rect[1] + 6, 14, color);
                textLeft += 18;
            }
            drawText(graphics, fitText(filter.label, rect[2] - textLeft - 10),
                    textLeft, rect[1] + 9, color);
        }
    }

    private void drawGridStack(GuiGraphics graphics, ExtendedGuiGraphics modern, ItemStack stack,
                               int left, int top, int right, int bottom, float popScale) {
        String caliber = AmmoLabels.of(stack);
        int iconTop = top + (caliber.isEmpty() ? 7 : 16);
        int iconBottom = bottom - 7;
        int iconX = (left + right) / 2;
        int iconY = (iconTop + iconBottom) / 2;
        if (!caliber.isEmpty()) {
            // Reserve the top stripe for the caliber and the lower corner for count.
            GlassItemIcons.renderScaled(graphics, font, stack.copyWithCount(1), iconX, iconY,
                    Math.max(1.0F, Math.min(right - left - 12, iconBottom - iconTop) / 16.0F) * popScale);
            graphics.renderItemDecorations(font, stack, right - 20, bottom - 20);
        } else if (right - left <= LOOT_MAX_CELL && bottom - top <= LOOT_MAX_CELL) {
            GlassItemIcons.renderScaled(graphics, font, stack, iconX, iconY,
                    cellIconScale(Math.min(right - left, bottom - top)) * popScale);
        } else {
            GlassItemIcons.renderModel(graphics, font, stack, iconX, iconY,
                    Math.max(1, Math.round((right - left - 14) * popScale)),
                    Math.max(1, Math.round((iconBottom - iconTop) * popScale)));
        }
        if (!caliber.isEmpty()) {
            roundRect(modern, left + 3, top + 3, right - 3, top + 14, 0xF0182025, 3.0F);
            float textScale = Math.min(1.0F, (right - left - 10) / (float) Math.max(1, font.width(caliber)));
            graphics.pose().pushPose();
            graphics.pose().translate(iconX, top + 5, 200.0F);
            graphics.pose().scale(textScale, textScale, 1.0F);
            drawText(graphics, caliber, -font.width(caliber) / 2, 0, COLOR_TEXT);
            graphics.pose().popPose();
        }
    }

    private static final String SORT_KEY = "R";
    private static final String SORT_LABEL = "СОРТИРОВАТЬ";

    private int[] sortButtonRect() {
        int top = TOOLBAR_TOP;
        int width = 6 + font.width(SORT_KEY) + 12 + 11 + font.width(SORT_LABEL) + 14;
        int right = gridLeft() + gridWidth();
        return new int[]{right - width, top, right, top + TOOLBAR_HEIGHT};
    }

    private void drawSortButton(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                double mouseX, double mouseY) {
        int[] rect = sortButtonRect();
        boolean disabled = !menu.getCarried().isEmpty();
        boolean hovered = !disabled && isInsideRect(mouseX, mouseY, rect);
        roundRect(modern, rect[0], rect[1], rect[2], rect[3],
                hovered ? COLOR_ACCENT_SOFT : COLOR_CELL_BORDER, 4.0F);
        roundRect(modern, rect[0] + 1, rect[1] + 1, rect[2] - 1, rect[3] - 1,
                hovered ? COLOR_CELL_HOVER : COLOR_CELL, 3.0F);
        int keyX = rect[0] + 7;
        int textY = rect[1] + 9;
        roundRect(modern, keyX - 3, rect[1] + 5, keyX + font.width(SORT_KEY) + 3,
                rect[3] - 5, disabled ? COLOR_CELL_BORDER : COLOR_ACCENT_SOFT, 2.0F);
        roundRect(modern, keyX - 2, rect[1] + 6, keyX + font.width(SORT_KEY) + 2,
                rect[3] - 6, COLOR_CHIP, 1.0F);
        drawText(graphics, SORT_KEY, keyX, textY,
                disabled ? COLOR_DIM : COLOR_ACCENT);
        drawText(graphics, SORT_LABEL, keyX + font.width(SORT_KEY) + 11, textY,
                disabled ? COLOR_DIM : hovered ? COLOR_TEXT : COLOR_MUTED);
    }

    private void requestSort() {
        if (!menu.getCarried().isEmpty()) {
            return;
        }
        ModNetworking.sendToServer(new SortInventoryPacket());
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

    private static String formatRoubles(int value) {
        return String.format(Locale.ROOT, "%,d", value).replace(',', ' ');
    }

    private void drawText(GuiGraphics graphics, Component text, int x, int y, int color) {
        graphics.drawString(font, text, x, y, color, false);
    }

    private void drawTextRight(GuiGraphics graphics, Component text, int right, int y,
                               int color) {
        drawText(graphics, text, right - font.width(text), y, color);
    }

    private void drawTextCentered(GuiGraphics graphics, Component text, int left, int right,
                                  int y, int color) {
        int textWidth = font.width(text);
        drawText(graphics, text, left + (right - left - textWidth) / 2, y, color);
    }

    private void drawBigTextCentered(GuiGraphics graphics, Component text,
                                     int centerX, int y, float scale, int color) {
        int scaledWidth = Math.round(font.width(text) * scale);
        graphics.pose().pushPose();
        graphics.pose().translate(centerX - scaledWidth / 2.0F, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text, 0, 0, color, true);
        graphics.pose().popPose();
    }
}
