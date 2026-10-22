package com.example.examplemod.client;

import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.SellFenceItemsPacket;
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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;

/**
 * Fence (Скупщик) sell window.
 *
 * <p>Drawn in the shared 960x540 design space with the same amber glass kit
 * as the PDA ({@link GlassTheme}): shell, flat borderless surfaces, amber
 * ticks and a footer row of key chips. The left panel is the sell staging
 * grid: only items listed in {@link ProjectYFenceCatalog} are accepted, the
 * staged stacks sum into one large centered payout figure, and the sell
 * button sends an authoritative request that deletes the items and credits
 * the wallet. The right panel is the combined backpack grid plus the
 * fence's scrollable price list. Clicks go through the vanilla container
 * click machinery, so client and server stay in sync without extra
 * packets.</p>
 */
public final class ProjectYFenceScreen extends AbstractContainerScreen<ProjectYFenceMenu> {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = 24;
    private static final int SHELL_TOP = 22;
    private static final int SHELL_RIGHT = 936;
    private static final int SHELL_BOTTOM = 518;
    private static final int HEADER_TITLE_Y = SHELL_TOP + 22;
    private static final int HEADER_LINE = SHELL_TOP + 56;
    private static final int FOOTER_LINE = SHELL_BOTTOM - 31;

    private static final int SELL_PANEL_LEFT = 40;
    private static final int SELL_PANEL_RIGHT = 470;
    private static final int BACK_PANEL_LEFT = 486;
    private static final int BACK_PANEL_RIGHT = 920;
    private static final int PANEL_TOP = 92;
    private static final int PANEL_BOTTOM = 486;

    private static final int SELL_CELL = 44;
    private static final int SELL_GAP = 6;
    private static final int BACK_CELL = 36;
    private static final int BACK_GAP = 4;
    private static final int SELL_GRID_LEFT = SELL_PANEL_LEFT + (SELL_PANEL_RIGHT
            - SELL_PANEL_LEFT - sellGridWidth()) / 2;
    private static final int SELL_GRID_TOP = 158;

    private static final int BACK_GRID_LEFT = BACK_PANEL_LEFT + (BACK_PANEL_RIGHT
            - BACK_PANEL_LEFT - (ProjectYInventoryLayout.COLUMNS * BACK_CELL
                    + (ProjectYInventoryLayout.COLUMNS - 1) * BACK_GAP)) / 2;
    private static final int BACK_GRID_TOP = 142;
    private static final int BACK_GRID_BOTTOM = BACK_GRID_TOP
            + ProjectYInventoryLayout.ROWS * (BACK_CELL + BACK_GAP) - BACK_GAP;
    private static final int PRICE_HEADER_TOP = BACK_GRID_BOTTOM + 18;
    private static final int PRICE_VIEW_TOP = PRICE_HEADER_TOP + 22;
    private static final int PRICE_VIEW_BOTTOM = PANEL_BOTTOM - 12;
    private static final int PRICE_ROW_HEIGHT = 30;
    private static final int PRICE_ROW_GAP = 4;

    private static final int SELL_BUTTON_LEFT = SELL_PANEL_LEFT + 24;
    private static final int SELL_BUTTON_RIGHT = SELL_PANEL_RIGHT - 24;
    private static final int SELL_BUTTON_TOP = 418;
    private static final int SELL_BUTTON_BOTTOM = 452;

    private static final int COLOR_BACKDROP = GlassTheme.BACKDROP;
    private static final int COLOR_SHELL = GlassTheme.SHELL;
    private static final int COLOR_SHELL_BORDER = GlassTheme.SHELL_BORDER;
    private static final int COLOR_SHELL_SHADOW = GlassTheme.SHELL_SHADOW;
    private static final int COLOR_PANEL = GlassTheme.PANEL;
    private static final int COLOR_CELL = GlassTheme.CELL;
    private static final int COLOR_CELL_BORDER = GlassTheme.CELL_BORDER;
    private static final int COLOR_CELL_HOVER = GlassTheme.CELL_HOVER;
    private static final int COLOR_ITEM_CARD = GlassTheme.ITEM_CARD;
    private static final int COLOR_CHIP = GlassTheme.CHIP;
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
    private int scrollPixels;
    private List<BackpackEntry> backpackEntries = List.of();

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
        return 3 * SELL_CELL + 2 * SELL_GAP;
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
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        GlassTheme.drawBackdrop(graphics, width, height);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawShell(graphics, modern);
            drawHeader(graphics, modern, designMouseX, designMouseY);
            drawSellPanel(graphics, modern, designMouseX, designMouseY);
            drawBackpackPanel(graphics, modern, designMouseX, designMouseY);
            drawFooter(graphics, modern);
            renderFloatingStack(graphics, designMouseX, designMouseY);
            ItemStack hovered = stackAt(designMouseX, designMouseY);
            if (!hovered.isEmpty()) {
                List<GlassHoverCard.Row> extra = new ArrayList<>();
                int payout = ProjectYFenceCatalog.priceFor(hovered);
                if (payout > 0) {
                    extra.add(GlassHoverCard.row("ui.examplemod.hover.buyback",
                            GlassHoverCard.roubles(payout), GlassTheme.GOLD));
                }
                GlassHoverCard.draw(graphics, modern, font,
                        GlassHoverCard.ofItem(hovered).withLeadingRows(extra),
                        designMouseX, designMouseY, SHELL_LEFT, PANEL_TOP, SHELL_RIGHT, FOOTER_LINE,
                        GlassHoverCard.AMBER, GlassHoverCard.AMBER_SOFT);
            } else {
                Item hoveredPrice = priceItemAt(designMouseX, designMouseY);
                if (hoveredPrice != null) {
                    ItemStack stack = new ItemStack(hoveredPrice);
                    List<GlassHoverCard.Row> extra = List.of(GlassHoverCard.row(
                            "ui.examplemod.hover.buyback",
                            GlassHoverCard.roubles(ProjectYFenceCatalog.unitPrice(hoveredPrice)),
                            GlassTheme.GOLD));
                    GlassHoverCard.draw(graphics, modern, font,
                            GlassHoverCard.ofItem(stack).withLeadingRows(extra),
                            designMouseX, designMouseY, SHELL_LEFT, PANEL_TOP, SHELL_RIGHT, FOOTER_LINE,
                            GlassHoverCard.AMBER, GlassHoverCard.AMBER_SOFT);
                }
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

        int[] closeButton = closeButtonRect();
        if (inside(designX, designY, closeButton[0], closeButton[1], closeButton[2], closeButton[3])) {
            onClose();
            return true;
        }

        if (inside(designX, designY, SELL_BUTTON_LEFT, SELL_BUTTON_TOP,
                SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM) && payout() > 0) {
            ProjectYUiSounds.coin();
            ModNetworking.sendToServer(new SellFenceItemsPacket());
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
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollDelta) {
        double designX = toDesignX(mouseX);
        double designY = toDesignY(mouseY);
        if (designX >= BACK_PANEL_LEFT && designX < BACK_PANEL_RIGHT
                && designY >= PRICE_VIEW_TOP && designY < PRICE_VIEW_BOTTOM
                && maxScroll() > 0) {
            scrollPixels = clampScroll(scrollPixels
                    - (int) Math.signum(scrollDelta) * (PRICE_ROW_HEIGHT + PRICE_ROW_GAP));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollDelta);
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
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                int left = SELL_GRID_LEFT + col * (SELL_CELL + SELL_GAP);
                int top = SELL_GRID_TOP + row * (SELL_CELL + SELL_GAP);
                if (inside(x, y, left, top, left + SELL_CELL, top + SELL_CELL)) {
                    return ProjectYFenceMenu.SELL_SLOT_START + row * 3 + col;
                }
            }
        }
        for (BackpackEntry entry : backpackEntries) {
            int[] rect = backpackRect(entry);
            if (inside(x, y, rect[0], rect[1], rect[2], rect[3])) return entry.slot();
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

    private void drawShell(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        GlassTheme.drawShell(modern, graphics, SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM);

    }

    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("fence.examplemod.title"),
                SHELL_LEFT + 22, HEADER_TITLE_Y + 7, COLOR_TEXT);

        String money = formatRoubles(menu.getRoubles()) + " ₽";
        int moneyRight = closeButtonRect()[0] - 28;
        Component balanceLabel = Component.translatable("fence.examplemod.balance");
        drawText(graphics, balanceLabel,
                moneyRight - font.width(balanceLabel),
                HEADER_TITLE_Y - 2, COLOR_MUTED);
        drawText(graphics, Component.literal(money),
                moneyRight - font.width(money), HEADER_TITLE_Y + 13, COLOR_ACCENT);

        drawKeyChip(graphics, modern, "E", "ЗАКРЫТЬ",
                SHELL_RIGHT - 14 - closeButtonWidth(), SHELL_TOP + 25);
    }

    private void drawSellPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               double mouseX, double mouseY) {
        drawPanel(modern, SELL_PANEL_LEFT, PANEL_TOP, SELL_PANEL_RIGHT, PANEL_BOTTOM);
        drawPanelHeader(graphics, SELL_PANEL_LEFT, SELL_PANEL_RIGHT, PANEL_TOP,
                Component.translatable("fence.examplemod.goods").getString());

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                int left = SELL_GRID_LEFT + col * (SELL_CELL + SELL_GAP);
                int top = SELL_GRID_TOP + row * (SELL_CELL + SELL_GAP);
                boolean hovered = inside(mouseX, mouseY, left, top,
                        left + SELL_CELL, top + SELL_CELL);
                ItemStack stack = menu.getSellContainer().getItem(row * 3 + col);
                drawFlatCell(modern, left, top, left + SELL_CELL, top + SELL_CELL,
                        hovered, !stack.isEmpty());
                if (!stack.isEmpty()) {
                    GlassItemIcons.renderScaled(graphics, font, stack,
                            left + SELL_CELL / 2, top + SELL_CELL / 2 + 1,
                            cellIconScale(SELL_CELL));
                }
            }
        }

        int payout = payout();
        drawBigTextCentered(graphics, Component.literal(formatRoubles(payout) + " ₽"),
                (SELL_PANEL_LEFT + SELL_PANEL_RIGHT) / 2, 351, 2.0F,
                payout > 0 ? COLOR_ACCENT : COLOR_DIM);

        boolean sellHover = inside(mouseX, mouseY, SELL_BUTTON_LEFT, SELL_BUTTON_TOP,
                SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM);
        boolean active = payout > 0;
        GlassTheme.drawMenuButton(modern, graphics, SELL_BUTTON_LEFT, SELL_BUTTON_TOP,
                SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM, active && sellHover, active,
                COLOR_ACCENT, COLOR_ACCENT_SOFT);
        drawTextCentered(graphics, Component.translatable("fence.examplemod.sell"),
                SELL_BUTTON_LEFT, SELL_BUTTON_RIGHT,
                (SELL_BUTTON_TOP + SELL_BUTTON_BOTTOM) / 2 - 4,
                active ? COLOR_TEXT : COLOR_DIM);
    }

    private void drawBackpackPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   double mouseX, double mouseY) {
        drawPanel(modern, BACK_PANEL_LEFT, PANEL_TOP, BACK_PANEL_RIGHT, PANEL_BOTTOM);
        drawPanelHeader(graphics, BACK_PANEL_LEFT, BACK_PANEL_RIGHT, PANEL_TOP,
                Component.translatable("fence.examplemod.backpack").getString());

        for (int row = 0; row < ProjectYInventoryLayout.ROWS; row++) {
            for (int col = 0; col < ProjectYInventoryLayout.COLUMNS; col++) {
                drawBackCell(graphics, modern, mouseX, mouseY, col,
                        BACK_GRID_TOP + row * (BACK_CELL + BACK_GAP),
                        ItemStack.EMPTY);
            }
        }
        for (BackpackEntry entry : backpackEntries) {
            int[] rect = backpackRect(entry);
            boolean hovered = inside(mouseX, mouseY, rect[0], rect[1], rect[2], rect[3]);
            drawFlatCell(modern, rect[0], rect[1], rect[2], rect[3], hovered, true);
            GlassItemIcons.renderModel(graphics, font, entry.stack(),
                    (rect[0] + rect[2]) / 2, (rect[1] + rect[3]) / 2,
                    rect[2] - rect[0] - 10, rect[3] - rect[1] - 10);
        }

        drawPriceList(graphics, modern, mouseX, mouseY);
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

    /** The fence's buy-back list, so the player sees what has value. */
    private void drawPriceList(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("fence.examplemod.price_list"),
                BACK_PANEL_LEFT + 26, PRICE_HEADER_TOP, COLOR_MUTED);

        List<Item> items = ProjectYFenceCatalog.sellableItems();
        scrollPixels = clampScroll(scrollPixels);
        int clipLeft = Math.round(originX + (BACK_PANEL_LEFT + 8) * layoutScale);
        int clipTop = Math.round(originY + PRICE_VIEW_TOP * layoutScale);
        int clipRight = Math.round(originX + (BACK_PANEL_RIGHT - 8) * layoutScale);
        int clipBottom = Math.round(originY + PRICE_VIEW_BOTTOM * layoutScale);
        graphics.enableScissor(clipLeft, clipTop, clipRight, clipBottom);
        try {
            int row = PRICE_VIEW_TOP - scrollPixels;
            for (Item item : items) {
                if (row + PRICE_ROW_HEIGHT > PRICE_VIEW_TOP && row < PRICE_VIEW_BOTTOM) {
                    drawPriceRow(graphics, modern, item, row, mouseX, mouseY);
                }
                row += PRICE_ROW_HEIGHT + PRICE_ROW_GAP;
            }
        } finally {
            graphics.disableScissor();
        }
        drawPriceScrollbar(modern);
    }

    private void drawPriceRow(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              Item item, int top, double mouseX, double mouseY) {
        int left = BACK_PANEL_LEFT + 12;
        int right = BACK_PANEL_RIGHT - 22;
        boolean hovered = inside(mouseX, mouseY, left, top, right, top + PRICE_ROW_HEIGHT);
        modern.setColor(hovered ? COLOR_CELL_HOVER : COLOR_CELL);
        modern.fillRoundRect(left, top, right, top + PRICE_ROW_HEIGHT, 4.0F);

        ItemStack stack = new ItemStack(item);
        int iconLeft = left + 8;
        int iconTop = top + (PRICE_ROW_HEIGHT - 16) / 2;
        modern.setColor(COLOR_CHIP);
        modern.fillRoundRect(iconLeft - 2, iconTop - 2, iconLeft + 18, iconTop + 18, 3.0F);
        GlassItemIcons.withSmoothFiltering(graphics, stack,
                () -> graphics.renderItem(stack, iconLeft, iconTop));

        drawText(graphics, stack.getHoverName(), left + 34, top + 11, COLOR_MUTED);
        drawTextRight(graphics, Component.literal(
                        formatRoubles(ProjectYFenceCatalog.unitPrice(item)) + " ₽"),
                right - 10, top + 11, COLOR_GOLD);
    }

    private void drawPriceScrollbar(ExtendedGuiGraphics modern) {
        int max = maxScroll();
        if (max <= 0) {
            return;
        }
        int trackLeft = BACK_PANEL_RIGHT - 14;
        int trackRight = BACK_PANEL_RIGHT - 8;
        modern.setColor(COLOR_CHIP);
        modern.fillRoundRect(trackLeft, PRICE_VIEW_TOP, trackRight, PRICE_VIEW_BOTTOM, 3.0F);
        int viewHeight = PRICE_VIEW_BOTTOM - PRICE_VIEW_TOP;
        int thumbHeight = Math.max(24, viewHeight * viewHeight / (viewHeight + max));
        int thumbTop = PRICE_VIEW_TOP + (viewHeight - thumbHeight) * scrollPixels / max;
        modern.setColor(COLOR_ACCENT_SOFT);
        modern.fillRoundRect(trackLeft, thumbTop, trackRight, thumbTop + thumbHeight, 3.0F);
    }

    private int maxScroll() {
        int count = ProjectYFenceCatalog.sellableItems().size();
        if (count == 0) {
            return 0;
        }
        int totalHeight = count * (PRICE_ROW_HEIGHT + PRICE_ROW_GAP) - PRICE_ROW_GAP;
        return Math.max(0, totalHeight - (PRICE_VIEW_BOTTOM - PRICE_VIEW_TOP));
    }

    private int clampScroll(int value) {
        return Math.max(0, Math.min(maxScroll(), value));
    }

    private Item priceItemAt(double x, double y) {
        if (x < BACK_PANEL_LEFT + 12 || x >= BACK_PANEL_RIGHT - 22
                || y < PRICE_VIEW_TOP || y >= PRICE_VIEW_BOTTOM) {
            return null;
        }
        List<Item> items = ProjectYFenceCatalog.sellableItems();
        int row = PRICE_VIEW_TOP - scrollPixels;
        for (Item item : items) {
            if (y >= row && y < row + PRICE_ROW_HEIGHT) {
                return item;
            }
            row += PRICE_ROW_HEIGHT + PRICE_ROW_GAP;
        }
        return null;
    }

    private void drawFooter(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        int y = SHELL_BOTTOM - 18;
        int x = SHELL_LEFT + 22;
        x = drawKeyChip(graphics, modern, "ЛКМ", "ВЗЯТЬ / ПОЛОЖИТЬ", x, y) + 22;
        drawKeyChip(graphics, modern, "SHIFT+ЛКМ", "БЫСТРЫЙ ПЕРЕНОС", x, y);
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

    private void drawPanel(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        modern.setColor(COLOR_PANEL);
        modern.fillRoundRect(left, top, right, bottom, 8.0F);
    }

    /** Flat slot: a plain glass tile, no border, so panels read like the PDA. */
    private void drawFlatCell(ExtendedGuiGraphics modern,
                              int left, int top, int right, int bottom,
                              boolean hovered, boolean occupied) {
        modern.setColor(hovered ? COLOR_CELL_HOVER : occupied ? COLOR_ITEM_CARD : COLOR_CELL);
        modern.fillRoundRect(left, top, right, bottom, 4.0F);
        if (hovered) {
            modern.setColor(0x1EFFB347);
            modern.fillRoundRect(left, top, right, bottom, 4.0F);
        }
    }

    private void drawPanelHeader(GuiGraphics graphics, int left, int right, int top, String title) {
        drawText(graphics, Component.literal(title), left + 16, top + 14, COLOR_TEXT);
    }

    private int drawKeyChip(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            String key, String label, int x, int y) {
        int keyWidth = font.width(key);
        modern.setColor(COLOR_CELL_BORDER);
        modern.fillRoundRect(x - 6, y - 4, x + keyWidth + 6, y + 13, 4.0F);
        modern.setColor(COLOR_CHIP);
        modern.fillRoundRect(x - 5, y - 3, x + keyWidth + 5, y + 12, 3.0F);
        drawText(graphics, Component.literal(key), x, y, COLOR_ACCENT);
        int labelX = x + keyWidth + 11;
        drawText(graphics, Component.literal(label), labelX, y, COLOR_DIM);
        return labelX + font.width(label);
    }

    private int closeButtonWidth() {
        return font.width("E") + 10 + 6 + font.width("ЗАКРЫТЬ");
    }

    private int[] closeButtonRect() {
        int right = SHELL_RIGHT - 14;
        int top = SHELL_TOP + 25;
        return new int[]{right - closeButtonWidth() - 6, top - 4, right + 1, top + 13};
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
        graphics.drawString(font, text, x, y, color, true);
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
