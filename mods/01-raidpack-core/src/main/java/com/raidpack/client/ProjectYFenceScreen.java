package com.raidpack.client;

import com.raidpack.inventory.InventoryItemSize;
import com.raidpack.inventory.ProjectYInventoryLayout;
import com.raidpack.medical.MedicalItem;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.SellFenceItemsPacket;
import com.raidpack.network.SetInventoryGridPositionPacket;
import com.raidpack.network.SortInventoryPacket;
import com.raidpack.trade.ProjectYFenceCatalog;
import com.raidpack.trade.ProjectYFenceMenu;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IGun;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fence staging and sale screen.
 *
 * <p>Left panel holds the compact obsidian checkout column (header, balance +
 * payout preview, scrollable open staging tray with amber price tags, stage-all
 * / clear controls and primary amber sell CTA). Right panel mirrors the
 * cell-less square-grid backpack with standard filters and inline sell price
 * pills on eligible items.</p>
 */
public final class ProjectYFenceScreen extends AbstractContainerScreen<ProjectYFenceMenu> {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = 16;
    private static final int SHELL_RIGHT = 944;
    private static final int PANEL_TOP = 90;
    private static final int PANEL_BOTTOM = 476;

    // Left panel: compact Fence checkout column.
    private static final int SELL_PANEL_LEFT = SHELL_LEFT;
    private static final int SELL_PANEL_RIGHT = 310;
    private static final int SELL_PAD = 12;
    private static final int SELL_TRAY_LEFT = SELL_PANEL_LEFT + SELL_PAD;
    private static final int SELL_TRAY_RIGHT = SELL_PANEL_RIGHT - SELL_PAD;
    private static final int CLOSE_RIGHT = SELL_PANEL_RIGHT - 10;
    private static final int CLOSE_LEFT = CLOSE_RIGHT - 24;
    private static final int CLOSE_TOP = PANEL_TOP + 10;
    private static final int CLOSE_BOTTOM = CLOSE_TOP + 24;
    private static final int BALANCE_TOP = PANEL_TOP + 38;
    private static final int BALANCE_BOTTOM = BALANCE_TOP + 26;
    private static final int SELL_TRAY_TOP = BALANCE_BOTTOM + 8;
    private static final int SELL_TRAY_BOTTOM = 386;
    private static final int SELL_COLUMNS = 4;
    private static final int SELL_TOTAL_ROWS = (ProjectYFenceMenu.SELL_SLOT_COUNT + SELL_COLUMNS - 1) / SELL_COLUMNS;
    private static final int SELL_CELL = 59;
    private static final int SELL_GAP = 6;
    private static final int SELL_STRIDE = SELL_CELL + SELL_GAP;
    private static final int SELL_GRID_LEFT = SELL_TRAY_LEFT + (SELL_TRAY_RIGHT - SELL_TRAY_LEFT
            - (SELL_COLUMNS * SELL_CELL + (SELL_COLUMNS - 1) * SELL_GAP)) / 2;
    private static final int SELL_GRID_TOP = SELL_TRAY_TOP + 8;
    private static final int UTIL_TOP = 394;
    private static final int UTIL_BOTTOM = 420;
    private static final int UTIL_GAP = 6;
    private static final int UTIL_MID = (SELL_TRAY_LEFT + SELL_TRAY_RIGHT) / 2;
    private static final int STAGE_ALL_LEFT = SELL_TRAY_LEFT;
    private static final int STAGE_ALL_RIGHT = UTIL_MID - UTIL_GAP / 2;
    private static final int CLEAR_LEFT = UTIL_MID + UTIL_GAP / 2;
    private static final int CLEAR_RIGHT = SELL_TRAY_RIGHT;
    private static final int SELL_BUTTON_LEFT = SELL_TRAY_LEFT;
    private static final int SELL_BUTTON_RIGHT = SELL_TRAY_RIGHT;
    private static final int SELL_BUTTON_TOP = 428;
    private static final int SELL_BUTTON_BOTTOM = 464;

    // Right panel: cell-less square-grid backpack aligned with inventory toolbar.
    private static final int BACK_PANEL_LEFT = 322;
    private static final int BACK_PANEL_RIGHT = SHELL_RIGHT;
    private static final int BACK_TRAY_PAD = 10;
    private static final int BACK_TRAY_LEFT = BACK_PANEL_LEFT + BACK_TRAY_PAD;
    private static final int BACK_TRAY_RIGHT = BACK_PANEL_RIGHT - BACK_TRAY_PAD;
    private static final int TOOLBAR_TOP = PANEL_TOP + 12;
    private static final int TOOLBAR_HEIGHT = 26;
    private static final int BACK_TRAY_TOP = TOOLBAR_TOP + TOOLBAR_HEIGHT + 10;
    private static final int BACK_TRAY_BOTTOM = PANEL_BOTTOM - 12;
    private static final int BACK_CELL = 54;
    private static final int BACK_GAP = 5;
    private static final int BACK_STRIDE = BACK_CELL + BACK_GAP;
    private static final int BACK_GRID_WIDTH = ProjectYInventoryLayout.COLUMNS * BACK_CELL
            + (ProjectYInventoryLayout.COLUMNS - 1) * BACK_GAP;
    private static final int BACK_GRID_HEIGHT = ProjectYInventoryLayout.ROWS * BACK_CELL
            + (ProjectYInventoryLayout.ROWS - 1) * BACK_GAP;
    private static final int BACK_GRID_LEFT = BACK_TRAY_LEFT
            + (BACK_TRAY_RIGHT - BACK_TRAY_LEFT - BACK_GRID_WIDTH) / 2;
    private static final int BACK_GRID_TOP = BACK_TRAY_TOP
            + (BACK_TRAY_BOTTOM - BACK_TRAY_TOP - BACK_GRID_HEIGHT) / 2;
    private static final int BACK_GRID_BOTTOM = BACK_GRID_TOP + BACK_GRID_HEIGHT;

    private static final int PRICE_PILL_HEIGHT = 13;
    private static final int COLOR_CTA_INK = 0xFF14120E;
    private static final int COLOR_TEXT = FieldInventoryTheme.TEXT;
    private static final int COLOR_MUTED = FieldInventoryTheme.MUTED;
    private static final int COLOR_DIM = FieldInventoryTheme.DIM;
    private static final int COLOR_ACCENT = FieldInventoryTheme.ACCENT;
    private static final int COLOR_ACCENT_SOFT = FieldInventoryTheme.ACCENT_SOFT;
    private static final int COLOR_ACCENT_BRIGHT = FieldInventoryTheme.ACCENT_BRIGHT;
    private static final String SORT_KEY = "R";
    private static final String SORT_LABEL = "menu.raidpack.fence.sort";

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private int sellScroll;
    private float visualSellScroll;
    private float displayedRoubles;
    private float displayedPayout;
    private int lastKnownRoubles = -1;
    private float sellPulseElapsed = 1.0F;
    private static final float SELL_PULSE_SEC = 0.24F;
    private final UiAnim.FrameClock frameClock = new UiAnim.FrameClock();
    private final UiAnim.HoverMap<Integer> sellCardHover = new UiAnim.HoverMap<>();
    private final UiAnim.HoverMap<Integer> backpackCardHover = new UiAnim.HoverMap<>();
    private final float[] filterHover = new float[BackpackFilter.values().length];
    private final float[] slotFilterDim = new float[ProjectYFenceMenu.PLAYER_SLOT_COUNT];
    private float closeHover, stageAllHover, clearHover, sellCtaHover, sortHover;
    private boolean placementActive;
    private float previewLeft, previewTop, previewRight, previewBottom, previewValidMix = 1.0F;
    private List<BackpackEntry> backpackEntries = List.of();
    private BackpackFilter backpackFilter = BackpackFilter.ALL;

    private enum BackpackFilter {
        ALL("menu.raidpack.fence.all", InventoryUiIcons.Icon.ALL),
        AMMO("menu.raidpack.fence.ammo", InventoryUiIcons.Icon.AMMO),
        MEDICAL("menu.raidpack.fence.medical", InventoryUiIcons.Icon.MEDICAL),
        OTHER("menu.raidpack.fence.other", InventoryUiIcons.Icon.CRATE);

        private final String label;
        private final InventoryUiIcons.Icon icon;

        BackpackFilter(String label, InventoryUiIcons.Icon icon) {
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

    private record BackpackEntry(int slot, ItemStack stack, int x, int y, int width, int height) { }

    public static void applyServerLayout(int containerId, Map<Integer, ProjectYInventoryLayout.Placement> layout) {
        if (Minecraft.getInstance().screen instanceof ProjectYFenceScreen screen
                && screen.menu.containerId == containerId) {
            screen.menu.applyLayout(layout);
            screen.updateBackpackEntries();
        }
    }

    public ProjectYFenceScreen(ProjectYFenceMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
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
            if (position != null) {
                entries.add(new BackpackEntry(slot, menu.slots.get(slot).getItem(),
                        position.x(), position.y(), size.width(), size.height()));
            }
        }
        backpackEntries = List.copyOf(entries);
    }

    private int[] backpackRect(BackpackEntry entry) {
        int left = BACK_GRID_LEFT + entry.x() * BACK_STRIDE;
        int top = BACK_GRID_TOP + entry.y() * BACK_STRIDE;
        return new int[]{left, top, left + entry.width() * BACK_STRIDE - BACK_GAP,
                top + entry.height() * BACK_STRIDE - BACK_GAP};
    }

    @Override
    protected void init() {
        imageWidth = DESIGN_WIDTH;
        imageHeight = DESIGN_HEIGHT;
        frameClock.reset();
        displayedRoubles = menu.getRoubles();
        lastKnownRoubles = menu.getRoubles();
        displayedPayout = payout();
        updateLayout();
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        // Rendered cleanly in design space inside render().
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        updateBackpackEntries();
        if (!menu.getCarried().isEmpty()) {
            backpackFilter = BackpackFilter.ALL;
        }
        sellScroll = clampSellScroll(sellScroll);
        float dt = frameClock.step();
        visualSellScroll = UiAnim.approach(visualSellScroll, sellScroll, dt, 22.0F, 0.25F);
        int liveRoubles = menu.getRoubles();
        if (lastKnownRoubles < 0) {
            displayedRoubles = liveRoubles;
            lastKnownRoubles = liveRoubles;
        } else if (liveRoubles != lastKnownRoubles) {
            if (liveRoubles > lastKnownRoubles) {
                sellPulseElapsed = 0.0F;
            }
            lastKnownRoubles = liveRoubles;
        }
        displayedRoubles = UiAnim.approach(displayedRoubles, liveRoubles, dt, 16.0F, 0.5F);
        displayedPayout = UiAnim.approach(displayedPayout, payout(), dt, 18.0F, 0.5F);
        if (sellPulseElapsed < SELL_PULSE_SEC) {
            sellPulseElapsed = Math.min(SELL_PULSE_SEC, sellPulseElapsed + dt);
        }

        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);
        stepHoverStates(designMouseX, designMouseY, dt);

        FieldInventoryTheme.drawBackdrop(graphics, width, height);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawSellPanel(graphics, modern, designMouseX, designMouseY);
            drawBackpackPanel(graphics, modern, designMouseX, designMouseY, dt);
            renderFloatingStack(graphics, modern, designMouseX, designMouseY);

            ItemStack hovered = menu.getCarried().isEmpty() ? stackAt(designMouseX, designMouseY) : ItemStack.EMPTY;
            if (!hovered.isEmpty()) {
                GlassHoverCard.drawField(graphics, modern, font, GlassHoverCard.ofItem(hovered),
                        designMouseX, designMouseY, SHELL_LEFT, PANEL_TOP, SHELL_RIGHT, PANEL_BOTTOM,
                        COLOR_ACCENT, COLOR_ACCENT_SOFT);
            } else {
                GlassHoverCard.drawIdle(graphics, modern, font, designMouseX, designMouseY);
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    private void stepHoverStates(double mouseX, double mouseY, float dt) {
        boolean carrying = !menu.getCarried().isEmpty();
        closeHover = UiAnim.approach(closeHover, inside(mouseX, mouseY, CLOSE_LEFT, CLOSE_TOP, CLOSE_RIGHT, CLOSE_BOTTOM) ? 1.0F : 0.0F, dt, 18.0F);
        stageAllHover = UiAnim.approach(stageAllHover, (hasBulkSellable() && inside(mouseX, mouseY, STAGE_ALL_LEFT, UTIL_TOP, STAGE_ALL_RIGHT, UTIL_BOTTOM)) ? 1.0F : 0.0F, dt, 18.0F);
        clearHover = UiAnim.approach(clearHover, (hasStagedItems() && inside(mouseX, mouseY, CLEAR_LEFT, UTIL_TOP, CLEAR_RIGHT, UTIL_BOTTOM)) ? 1.0F : 0.0F, dt, 18.0F);
        sellCtaHover = UiAnim.approach(sellCtaHover, (payout() > 0 && inside(mouseX, mouseY, SELL_BUTTON_LEFT, SELL_BUTTON_TOP, SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM)) ? 1.0F : 0.0F, dt, 18.0F);
        sortHover = UiAnim.approach(sortHover, (!carrying && isInsideRect(mouseX, mouseY, sortButtonRect())) ? 1.0F : 0.0F, dt, 18.0F);

        int hoveredFilter = -1;
        if (!carrying) {
            BackpackFilter[] filters = BackpackFilter.values();
            for (int i = 0; i < filters.length; i++) {
                if (isInsideRect(mouseX, mouseY, filterRect(filters[i]))) {
                    hoveredFilter = i;
                    break;
                }
            }
        }
        UiAnim.stepHoverArray(filterHover, hoveredFilter, dt, 20.0F);

        Integer hoveredSellIdx = null;
        if (!carrying && inside(mouseX, mouseY, SELL_TRAY_LEFT, SELL_TRAY_TOP, SELL_TRAY_RIGHT, SELL_TRAY_BOTTOM)) {
            int curScroll = Math.round(visualSellScroll);
            int visibleRows = activeSellRows();
            outer:
            for (int row = 0; row < visibleRows; row++) {
                int top = SELL_GRID_TOP + row * SELL_STRIDE - curScroll;
                if (top + SELL_CELL <= SELL_TRAY_TOP || top >= SELL_TRAY_BOTTOM) continue;
                for (int col = 0; col < SELL_COLUMNS; col++) {
                    int index = row * SELL_COLUMNS + col;
                    if (index >= ProjectYFenceMenu.SELL_SLOT_COUNT) continue;
                    int left = SELL_GRID_LEFT + col * SELL_STRIDE;
                    if (inside(mouseX, mouseY, left, top, left + SELL_CELL, top + SELL_CELL)
                            && !menu.getSellContainer().getItem(index).isEmpty()) {
                        hoveredSellIdx = index;
                        break outer;
                    }
                }
            }
        }
        sellCardHover.step(dt, 20.0F, hoveredSellIdx);

        Integer hoveredBackSlot = null;
        if (!carrying) {
            for (BackpackEntry entry : backpackEntries) {
                if (!backpackFilter.matches(entry.stack())) continue;
                int[] rect = backpackRect(entry);
                if (inside(mouseX, mouseY, rect[0], rect[1], rect[2], rect[3])) {
                    hoveredBackSlot = entry.slot();
                    break;
                }
            }
        }
        backpackCardHover.step(dt, 20.0F, hoveredBackSlot);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 && button != 1) {
            return true;
        }
        double designX = toDesignX(mouseX);
        double designY = toDesignY(mouseY);
        updateBackpackEntries();
        sellScroll = clampSellScroll(sellScroll);

        if (button == 0 && inside(designX, designY, CLOSE_LEFT, CLOSE_TOP, CLOSE_RIGHT, CLOSE_BOTTOM)) {
            ProjectYUiSounds.click();
            onClose();
            return true;
        }

        if (button == 0 && menu.getCarried().isEmpty()) {
            for (BackpackFilter filter : BackpackFilter.values()) {
                int[] rect = filterRect(filter);
                if (inside(designX, designY, rect[0], rect[1], rect[2], rect[3])) {
                    if (backpackFilter != filter) {
                        ProjectYUiSounds.click();
                    }
                    backpackFilter = filter;
                    return true;
                }
            }
            int[] sortRect = sortButtonRect();
            if (inside(designX, designY, sortRect[0], sortRect[1], sortRect[2], sortRect[3])) {
                requestSort();
                return true;
            }
        }

        if (button == 0 && inside(designX, designY, SELL_BUTTON_LEFT, SELL_BUTTON_TOP,
                SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM) && payout() > 0) {
            ProjectYUiSounds.coin();
            ModNetworking.sendToServer(new SellFenceItemsPacket());
            return true;
        }

        if (button == 0 && hasBulkSellable()
                && inside(designX, designY, STAGE_ALL_LEFT, UTIL_TOP, STAGE_ALL_RIGHT, UTIL_BOTTOM)
                && minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, 0);
            ProjectYUiSounds.itemPlace();
            return true;
        }

        if (button == 0 && hasStagedItems()
                && inside(designX, designY, CLEAR_LEFT, UTIL_TOP, CLEAR_RIGHT, UTIL_BOTTOM)
                && minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, 1);
            ProjectYUiSounds.itemPickup();
            return true;
        }

        int slot = slotAt(designX, designY);
        if (slot >= 0 && minecraft != null && minecraft.gameMode != null && minecraft.player != null) {
            ItemStack carriedBefore = menu.getCarried().copy();
            ItemStack slotBefore = menu.slots.get(slot).getItem().copy();
            ClickType clickType = hasShiftDown() ? ClickType.QUICK_MOVE : ClickType.PICKUP;
            if (slot >= ProjectYFenceMenu.SELL_SLOT_START && !carriedBefore.isEmpty()
                    && !ProjectYFenceCatalog.isSellable(carriedBefore)) {
                ProjectYUiSounds.itemDeny();
                return true;
            }
            minecraft.gameMode.handleInventoryMouseClick(
                    menu.containerId, slot, button, clickType, minecraft.player);
            if (slot < ProjectYFenceMenu.PLAYER_SLOT_COUNT && !carriedBefore.isEmpty()
                    && slotBefore.isEmpty() && clickType == ClickType.PICKUP) {
                int column = (int) ((designX - BACK_GRID_LEFT) / BACK_STRIDE);
                int row = (int) ((designY - BACK_GRID_TOP) / BACK_STRIDE);
                ModNetworking.sendToServer(new SetInventoryGridPositionPacket(slot, column, row));
            }
            if (clickType == ClickType.QUICK_MOVE || !carriedBefore.isEmpty()) {
                ProjectYUiSounds.itemPlace(carriedBefore.isEmpty() ? slotBefore : carriedBefore);
            } else if (!slotBefore.isEmpty()) {
                ProjectYUiSounds.itemPickup(slotBefore);
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollDelta) {
        double designX = toDesignX(mouseX);
        double designY = toDesignY(mouseY);
        if (inside(designX, designY, SELL_TRAY_LEFT, SELL_TRAY_TOP, SELL_TRAY_RIGHT, SELL_TRAY_BOTTOM)
                && maxSellScroll() > 0) {
            sellScroll = clampSellScroll(sellScroll - (int) Math.signum(scrollDelta) * (SELL_STRIDE / 2));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollDelta);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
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

    private int payout() {
        int total = 0;
        for (int slot = 0; slot < ProjectYFenceMenu.SELL_SLOT_COUNT; slot++) {
            total += ProjectYFenceCatalog.priceFor(menu.getSellContainer().getItem(slot));
        }
        return total;
    }

    private boolean hasStagedItems() {
        for (int slot = 0; slot < ProjectYFenceMenu.SELL_SLOT_COUNT; slot++) {
            if (!menu.getSellContainer().getItem(slot).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private boolean hasBulkSellable() {
        for (BackpackEntry entry : backpackEntries) {
            if (ProjectYFenceCatalog.isBulkSellable(entry.stack())) {
                return true;
            }
        }
        return false;
    }

    private int activeSellRows() {
        int highestRow = 2;
        for (int slot = 0; slot < ProjectYFenceMenu.SELL_SLOT_COUNT; slot++) {
            if (!menu.getSellContainer().getItem(slot).isEmpty()) {
                highestRow = Math.max(highestRow, slot / SELL_COLUMNS + 1);
            }
        }
        if (!menu.getCarried().isEmpty()) {
            highestRow = Math.max(highestRow, SELL_TOTAL_ROWS - 1);
        }
        return Math.min(SELL_TOTAL_ROWS, highestRow + 1);
    }

    private int maxSellScroll() {
        int rows = activeSellRows();
        int contentHeight = rows * SELL_STRIDE - SELL_GAP + 16;
        int viewHeight = SELL_TRAY_BOTTOM - SELL_TRAY_TOP;
        return Math.max(0, contentHeight - viewHeight);
    }

    private int clampSellScroll(int value) {
        return Math.max(0, Math.min(maxSellScroll(), value));
    }

    private int firstEmptySellSlot() {
        for (int slot = 0; slot < ProjectYFenceMenu.SELL_SLOT_COUNT; slot++) {
            if (menu.getSellContainer().getItem(slot).isEmpty()) {
                return ProjectYFenceMenu.SELL_SLOT_START + slot;
            }
        }
        return -1;
    }

    private int slotAt(double x, double y) {
        if (inside(x, y, SELL_TRAY_LEFT, SELL_TRAY_TOP, SELL_TRAY_RIGHT, SELL_TRAY_BOTTOM)) {
            int visibleRows = activeSellRows();
            int curScroll = Math.round(visualSellScroll);
            for (int row = 0; row < visibleRows; row++) {
                int top = SELL_GRID_TOP + row * SELL_STRIDE - curScroll;
                if (top + SELL_CELL <= SELL_TRAY_TOP || top >= SELL_TRAY_BOTTOM) {
                    continue;
                }
                for (int col = 0; col < SELL_COLUMNS; col++) {
                    int index = row * SELL_COLUMNS + col;
                    if (index >= ProjectYFenceMenu.SELL_SLOT_COUNT) {
                        continue;
                    }
                    int left = SELL_GRID_LEFT + col * SELL_STRIDE;
                    if (inside(x, y, left, top, left + SELL_CELL, top + SELL_CELL)) {
                        return ProjectYFenceMenu.SELL_SLOT_START + index;
                    }
                }
            }
            if (!menu.getCarried().isEmpty()) {
                return firstEmptySellSlot();
            }
        }

        for (BackpackEntry entry : backpackEntries) {
            int[] rect = backpackRect(entry);
            if (inside(x, y, rect[0], rect[1], rect[2], rect[3])) {
                return backpackFilter.matches(entry.stack()) ? entry.slot() : -1;
            }
        }
        if (!menu.getCarried().isEmpty() && inside(x, y, BACK_GRID_LEFT, BACK_GRID_TOP,
                BACK_GRID_LEFT + BACK_GRID_WIDTH, BACK_GRID_BOTTOM)) {
            Map<Integer, ProjectYInventoryLayout.Placement> positions = new HashMap<>();
            Map<Integer, InventoryItemSize> sizes = new HashMap<>();
            for (BackpackEntry entry : backpackEntries) {
                positions.put(entry.slot(), new ProjectYInventoryLayout.Placement(entry.x(), entry.y()));
                sizes.put(entry.slot(), new InventoryItemSize(entry.width(), entry.height()));
            }
            var requested = new ProjectYInventoryLayout.Placement(
                    (int) ((x - BACK_GRID_LEFT) / BACK_STRIDE),
                    (int) ((y - BACK_GRID_TOP) / BACK_STRIDE));
            if (!ProjectYInventoryLayout.canPlaceAt(positions, sizes, -1, requested,
                    InventoryItemSize.resolve(menu.getCarried()))) {
                return -1;
            }
            for (int slot = 0; slot < ProjectYFenceMenu.PLAYER_SLOT_COUNT; slot++) {
                if (slot != menu.getActiveInventorySlot() && minecraft != null && minecraft.player != null
                        && slot != minecraft.player.getInventory().selected
                        && menu.slots.get(slot).getItem().isEmpty()) {
                    return slot;
                }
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
        FieldInventoryTheme.panel(graphics, modern, SELL_PANEL_LEFT, PANEL_TOP, SELL_PANEL_RIGHT, PANEL_BOTTOM);

        // Header: Fence title left + clean close cross right.
        drawScaledText(graphics, tr("fence.raidpack.title"), SELL_TRAY_LEFT + 2, PANEL_TOP + 15, 1.15F, COLOR_TEXT);
        drawCloseButton(modern, mouseX, mouseY);

        int payout = payout();
        drawBalanceBar(graphics, modern, payout);

        FieldInventoryTheme.openTray(modern, SELL_TRAY_LEFT, SELL_TRAY_TOP, SELL_TRAY_RIGHT, SELL_TRAY_BOTTOM);
        drawSellTrayContents(graphics, modern, mouseX, mouseY);
        drawSellScrollbar(modern);

        // Utility buttons: stage all bulk loot + clear counter.
        boolean canStageAll = hasBulkSellable();
        FieldInventoryTheme.control(modern, STAGE_ALL_LEFT, UTIL_TOP, STAGE_ALL_RIGHT, UTIL_BOTTOM,
                false, stageAllHover, canStageAll);
        drawTextFittedCentered(graphics, Component.translatable("fence.raidpack.stage_all"),
                STAGE_ALL_LEFT + 6, STAGE_ALL_RIGHT - 6, UTIL_TOP + 9,
                canStageAll ? UiAnim.lerpArgb(COLOR_MUTED, COLOR_TEXT, stageAllHover) : COLOR_DIM, 0.92F);

        boolean canClear = hasStagedItems();
        FieldInventoryTheme.control(modern, CLEAR_LEFT, UTIL_TOP, CLEAR_RIGHT, UTIL_BOTTOM,
                false, clearHover, canClear);
        drawTextFittedCentered(graphics, Component.translatable("fence.raidpack.clear"),
                CLEAR_LEFT + 6, CLEAR_RIGHT - 6, UTIL_TOP + 9,
                canClear ? UiAnim.lerpArgb(COLOR_MUTED, COLOR_TEXT, clearHover) : COLOR_DIM, 0.92F);

        // Primary amber CTA: unmistakable sell confirmation with payout.
        boolean active = payout > 0;
        if (active) {
            ProjectYMenuArt.primaryButton(graphics, SELL_BUTTON_LEFT, SELL_BUTTON_TOP,
                    SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM, sellCtaHover, false, true, 1.0F);
            graphics.flush();
            Component ctaLabel = Component.translatable("fence.raidpack.sell_with_payout",
                    formatRoubles(Math.max(1, Math.round(displayedPayout))));
            drawTextFittedCentered(graphics, ctaLabel,
                    SELL_BUTTON_LEFT + 10, SELL_BUTTON_RIGHT - 10, SELL_BUTTON_TOP + 14,
                    COLOR_CTA_INK, 1.0F);
        } else {
            FieldInventoryTheme.control(modern, SELL_BUTTON_LEFT, SELL_BUTTON_TOP,
                    SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM, false, false, false);
            drawTextFittedCentered(graphics, Component.translatable("fence.raidpack.sell"),
                    SELL_BUTTON_LEFT + 10, SELL_BUTTON_RIGHT - 10, SELL_BUTTON_TOP + 14,
                    COLOR_DIM, 1.0F);
        }
    }

    private void drawCloseButton(ExtendedGuiGraphics modern, double mouseX, double mouseY) {
        if (closeHover > 0.01F) {
            roundRect(modern, CLOSE_LEFT, CLOSE_TOP, CLOSE_RIGHT, CLOSE_BOTTOM,
                    UiAnim.scaleAlpha(FieldInventoryTheme.CELL_HOVER, closeHover), 3.0F);
        }
        int color = UiAnim.lerpArgb(COLOR_MUTED, COLOR_ACCENT, closeHover);
        FieldHudArt.line(modern, CLOSE_LEFT + 7, CLOSE_TOP + 7,
                CLOSE_RIGHT - 7, CLOSE_BOTTOM - 7, 1.4F, color);
        FieldHudArt.line(modern, CLOSE_RIGHT - 7, CLOSE_TOP + 7,
                CLOSE_LEFT + 7, CLOSE_BOTTOM - 7, 1.4F, color);
    }

    private void drawBalanceBar(GuiGraphics graphics, ExtendedGuiGraphics modern, int payout) {
        float sellPulse = UiAnim.pulse(sellPulseElapsed, SELL_PULSE_SEC);
        int barFill = UiAnim.lerpArgb(0x7A090A0C, 0x9229200F, sellPulse);
        int barBorder = UiAnim.lerpArgb(FieldInventoryTheme.TRAY_BORDER, COLOR_ACCENT, sellPulse);
        roundRect(modern, SELL_TRAY_LEFT, BALANCE_TOP, SELL_TRAY_RIGHT, BALANCE_BOTTOM, barFill, 4.0F);
        modern.setColor(barBorder);
        modern.setStrokeWidth(UiAnim.lerp(0.65F, 0.95F, sellPulse));
        modern.strokeRoundRect(SELL_TRAY_LEFT + 0.5F, BALANCE_TOP + 0.5F,
                SELL_TRAY_RIGHT - 0.5F, BALANCE_BOTTOM - 0.5F, 4.0F);

        String label = tr("fence.raidpack.balance");
        drawScaledText(graphics, label, SELL_TRAY_LEFT + 9, BALANCE_TOP + 9, 0.85F, COLOR_MUTED);

        int shownPayout = payout > 0 ? Math.max(1, Math.round(displayedPayout)) : 0;
        String walletText = formatRoubles(Math.round(displayedRoubles)) + " \u20bd";
        String deltaText = shownPayout > 0 ? ("+" + formatRoubles(shownPayout) + " \u20bd") : "";
        int labelEnd = SELL_TRAY_LEFT + 9 + Math.round(font.width(label) * 0.85F) + 10;
        int availWidth = Math.max(40, (SELL_TRAY_RIGHT - 9) - labelEnd);
        int rawTotal = font.width(walletText) + (deltaText.isEmpty() ? 0 : 7 + font.width(deltaText));
        float scale = Math.min(0.95F, availWidth / (float) Math.max(1, rawTotal));

        int rightCursor = SELL_TRAY_RIGHT - 9;
        int valueY = BALANCE_TOP + Math.round((BALANCE_BOTTOM - BALANCE_TOP - font.lineHeight * scale) * 0.5F) + 1;
        if (!deltaText.isEmpty()) {
            int deltaWidth = Math.round(font.width(deltaText) * scale);
            drawScaledText(graphics, deltaText, rightCursor - deltaWidth, valueY, scale, COLOR_ACCENT_BRIGHT);
            rightCursor -= deltaWidth + Math.round(7 * scale);
        }
        int walletWidth = Math.round(font.width(walletText) * scale);
        drawScaledText(graphics, walletText, rightCursor - walletWidth, valueY, scale,
                UiAnim.lerpArgb(COLOR_TEXT, COLOR_ACCENT_BRIGHT, sellPulse));
    }

    private void drawSellTrayContents(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                      double mouseX, double mouseY) {
        boolean carrying = !menu.getCarried().isEmpty();
        boolean carriedSellable = carrying && ProjectYFenceCatalog.isSellable(menu.getCarried());
        boolean inTray = inside(mouseX, mouseY, SELL_TRAY_LEFT, SELL_TRAY_TOP, SELL_TRAY_RIGHT, SELL_TRAY_BOTTOM);
        int visibleRows = activeSellRows();
        int curScroll = Math.round(visualSellScroll);

        graphics.flush();
        graphics.enableScissor(
                (int) Math.floor(originX + (SELL_TRAY_LEFT + 1) * layoutScale),
                (int) Math.floor(originY + (SELL_TRAY_TOP + 1) * layoutScale),
                (int) Math.ceil(originX + (SELL_TRAY_RIGHT - 1) * layoutScale),
                (int) Math.ceil(originY + (SELL_TRAY_BOTTOM - 1) * layoutScale));
        try {
            if (carrying) {
                modern.setColor(0x3C686E78);
                for (int row = 0; row < visibleRows; row++) {
                    int top = SELL_GRID_TOP + row * SELL_STRIDE - curScroll;
                    if (top + SELL_CELL <= SELL_TRAY_TOP || top >= SELL_TRAY_BOTTOM) {
                        continue;
                    }
                    float cy = top + SELL_CELL * 0.5F;
                    for (int col = 0; col < SELL_COLUMNS; col++) {
                        int index = row * SELL_COLUMNS + col;
                        if (index >= ProjectYFenceMenu.SELL_SLOT_COUNT
                                || !menu.getSellContainer().getItem(index).isEmpty()) {
                            continue;
                        }
                        float cx = SELL_GRID_LEFT + col * SELL_STRIDE + SELL_CELL * 0.5F;
                        modern.fillRoundRect(cx - 1.0F, cy - 1.0F, cx + 1.0F, cy + 1.0F, 0.8F);
                    }
                }
            }

            boolean drewBracket = false;
            for (int row = 0; row < visibleRows; row++) {
                int top = SELL_GRID_TOP + row * SELL_STRIDE - curScroll;
                if (top + SELL_CELL <= SELL_TRAY_TOP || top >= SELL_TRAY_BOTTOM) {
                    continue;
                }
                for (int col = 0; col < SELL_COLUMNS; col++) {
                    int index = row * SELL_COLUMNS + col;
                    if (index >= ProjectYFenceMenu.SELL_SLOT_COUNT) {
                        continue;
                    }
                    int left = SELL_GRID_LEFT + col * SELL_STRIDE;
                    int right = left + SELL_CELL;
                    int bottom = top + SELL_CELL;
                    boolean hovered = inTray && inside(mouseX, mouseY, left, top, right, bottom);
                    float hoverWeight = carrying ? 0.0F : sellCardHover.get(index);
                    ItemStack stack = menu.getSellContainer().getItem(index);
                    if (!stack.isEmpty()) {
                        FieldInventoryTheme.itemCard(graphics, modern, left, top, right, bottom,
                                hoverWeight, false);
                        int price = ProjectYFenceCatalog.priceFor(stack);
                        drawGridStack(graphics, modern, stack, left, top, right, bottom,
                                price, true, !carrying && hovered);
                        ContractItemMarker.drawBadge(graphics, stack, left, top, right, bottom);
                    } else if (carrying && hovered) {
                        drawPlacementBracket(modern, left, top, right, bottom, carriedSellable);
                        drewBracket = true;
                    }
                }
            }

            if (carrying && inTray && !drewBracket) {
                int fallback = firstEmptySellSlot();
                if (fallback >= ProjectYFenceMenu.SELL_SLOT_START) {
                    int idx = fallback - ProjectYFenceMenu.SELL_SLOT_START;
                    int left = SELL_GRID_LEFT + (idx % SELL_COLUMNS) * SELL_STRIDE;
                    int top = SELL_GRID_TOP + (idx / SELL_COLUMNS) * SELL_STRIDE - curScroll;
                    if (top + SELL_CELL > SELL_TRAY_TOP && top < SELL_TRAY_BOTTOM) {
                        drawPlacementBracket(modern, left, top, left + SELL_CELL, top + SELL_CELL, carriedSellable);
                    }
                }
            }
        } finally {
            graphics.flush();
            graphics.disableScissor();
        }
    }

    private void drawSellScrollbar(ExtendedGuiGraphics modern) {
        int max = maxSellScroll();
        if (max <= 0) {
            return;
        }
        int trackLeft = SELL_TRAY_RIGHT - 5;
        int trackRight = SELL_TRAY_RIGHT - 2;
        int trackTop = SELL_TRAY_TOP + 6;
        int trackBottom = SELL_TRAY_BOTTOM - 6;
        int trackHeight = Math.max(1, trackBottom - trackTop);
        int viewHeight = SELL_TRAY_BOTTOM - SELL_TRAY_TOP;
        int thumbHeight = Math.max(20, trackHeight * viewHeight / (viewHeight + max));
        int thumbTop = trackTop + Math.round((trackHeight - thumbHeight) * (UiAnim.clamp(visualSellScroll, 0.0F, max) / max));
        modern.setColor(FieldInventoryTheme.CHIP);
        modern.fillRoundRect(trackLeft, trackTop, trackRight, trackBottom, 1.5F);
        modern.setColor(COLOR_ACCENT_SOFT);
        modern.fillRoundRect(trackLeft, thumbTop, trackRight, thumbTop + thumbHeight, 1.5F);
    }

    private void drawBackpackPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   double mouseX, double mouseY, float dt) {
        FieldInventoryTheme.panel(graphics, modern, BACK_PANEL_LEFT, PANEL_TOP, BACK_PANEL_RIGHT, PANEL_BOTTOM);
        drawFilters(graphics, modern, mouseX, mouseY);
        drawSortButton(graphics, modern, mouseX, mouseY);
        FieldInventoryTheme.openTray(modern, BACK_TRAY_LEFT, BACK_TRAY_TOP, BACK_TRAY_RIGHT, BACK_TRAY_BOTTOM);

        boolean carrying = !menu.getCarried().isEmpty();
        if (carrying) {
            modern.setColor(0x3C686E78);
            for (int row = 0; row < ProjectYInventoryLayout.ROWS; row++) {
                float cy = BACK_GRID_TOP + row * BACK_STRIDE + BACK_CELL * 0.5F;
                for (int col = 0; col < ProjectYInventoryLayout.COLUMNS; col++) {
                    if (occupiedBackpackCell(col, row)) {
                        continue;
                    }
                    float cx = BACK_GRID_LEFT + col * BACK_STRIDE + BACK_CELL * 0.5F;
                    modern.fillRoundRect(cx - 1.0F, cy - 1.0F, cx + 1.0F, cy + 1.0F, 0.8F);
                }
            }
        }

        for (BackpackEntry entry : backpackEntries) {
            int[] rect = backpackRect(entry);
            boolean matches = backpackFilter.matches(entry.stack());
            float hoverWeight = (!carrying && matches) ? backpackCardHover.get(entry.slot()) : 0.0F;
            FieldInventoryTheme.itemCard(graphics, modern, rect[0], rect[1], rect[2], rect[3], hoverWeight, false);
            int price = ProjectYFenceCatalog.priceFor(entry.stack());
            drawGridStack(graphics, modern, entry.stack(), rect[0], rect[1], rect[2], rect[3],
                    price, false, hoverWeight > 0.35F);
            ContractItemMarker.drawBadge(graphics, entry.stack(), rect[0], rect[1], rect[2], rect[3]);
            int slot = entry.slot();
            float dim = (slot >= 0 && slot < slotFilterDim.length)
                    ? (slotFilterDim[slot] = UiAnim.approach(slotFilterDim[slot], matches ? 0.0F : 1.0F, dt, 20.0F))
                    : (matches ? 0.0F : 1.0F);
            if (dim > 0.01F) {
                graphics.pose().pushPose();
                graphics.pose().translate(0.0F, 0.0F, 250.0F);
                roundRect(modern, rect[0], rect[1], rect[2], rect[3], UiAnim.scaleAlpha(0xD60C0D0F, dim), 4.0F);
                graphics.pose().popPose();
            }
        }

        if (carrying && inside(mouseX, mouseY, BACK_GRID_LEFT, BACK_GRID_TOP,
                BACK_GRID_LEFT + BACK_GRID_WIDTH, BACK_GRID_BOTTOM)) {
            int col = (int) ((mouseX - BACK_GRID_LEFT) / BACK_STRIDE);
            int row = (int) ((mouseY - BACK_GRID_TOP) / BACK_STRIDE);
            InventoryItemSize size = InventoryItemSize.resolve(menu.getCarried());
            Map<Integer, ProjectYInventoryLayout.Placement> positions = new HashMap<>();
            Map<Integer, InventoryItemSize> sizes = new HashMap<>();
            for (BackpackEntry entry : backpackEntries) {
                positions.put(entry.slot(), new ProjectYInventoryLayout.Placement(entry.x(), entry.y()));
                sizes.put(entry.slot(), new InventoryItemSize(entry.width(), entry.height()));
            }
            boolean valid = ProjectYInventoryLayout.canPlaceAt(positions, sizes, -1,
                    new ProjectYInventoryLayout.Placement(col, row), size);
            float tLeft = BACK_GRID_LEFT + col * BACK_STRIDE;
            float tTop = BACK_GRID_TOP + row * BACK_STRIDE;
            float tRight = tLeft + size.width() * BACK_STRIDE - BACK_GAP;
            float tBottom = tTop + size.height() * BACK_STRIDE - BACK_GAP;
            if (!placementActive) {
                previewLeft = tLeft;
                previewTop = tTop;
                previewRight = tRight;
                previewBottom = tBottom;
                previewValidMix = valid ? 1.0F : 0.0F;
                placementActive = true;
            } else {
                previewLeft = UiAnim.approach(previewLeft, tLeft, dt, 30.0F, 0.25F);
                previewTop = UiAnim.approach(previewTop, tTop, dt, 30.0F, 0.25F);
                previewRight = UiAnim.approach(previewRight, tRight, dt, 30.0F, 0.25F);
                previewBottom = UiAnim.approach(previewBottom, tBottom, dt, 30.0F, 0.25F);
                previewValidMix = UiAnim.approach(previewValidMix, valid ? 1.0F : 0.0F, dt, 22.0F);
            }
            drawPlacementBracketBlended(modern, previewLeft, previewTop, previewRight, previewBottom, previewValidMix);
        } else {
            placementActive = false;
        }
    }

    private void drawPlacementBracketBlended(ExtendedGuiGraphics modern,
                                             float left, float top, float right, float bottom, float validMix) {
        int fill = UiAnim.lerpArgb(0x32D94038, 0x2AFFAF32, validMix);
        int rim = UiAnim.lerpArgb(0xB8D94038, 0x98FFAF32, validMix);
        int brackets = UiAnim.lerpArgb(0xFFFF6E66, COLOR_ACCENT_BRIGHT, validMix);
        roundRect(modern, Math.round(left) + 1, Math.round(top) + 1, Math.round(right) - 1, Math.round(bottom) - 1, fill, 3.5F);
        modern.setColor(rim);
        modern.setStrokeWidth(0.85F);
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, 4.0F);
        FieldInventoryTheme.cornerBrackets(modern, left, top, right, bottom, 4.0F, 8.0F, brackets, 1.3F);
    }

    private void drawPlacementBracket(ExtendedGuiGraphics modern,
                                      int left, int top, int right, int bottom, boolean valid) {
        int fill = valid ? 0x2AFFAF32 : 0x32D94038;
        int rim = valid ? 0x98FFAF32 : 0xB8D94038;
        int brackets = valid ? COLOR_ACCENT_BRIGHT : 0xFFFF6E66;
        roundRect(modern, left + 1, top + 1, right - 1, bottom - 1, fill, 3.5F);
        modern.setColor(rim);
        modern.setStrokeWidth(0.85F);
        modern.strokeRoundRect(left + 0.5F, top + 0.5F, right - 0.5F, bottom - 0.5F, 4.0F);
        FieldInventoryTheme.cornerBrackets(modern, left, top, right, bottom, 4.0F, 8.0F, brackets, 1.3F);
    }

    private boolean occupiedBackpackCell(int column, int row) {
        for (BackpackEntry entry : backpackEntries) {
            if (column >= entry.x() && column < entry.x() + entry.width()
                    && row >= entry.y() && row < entry.y() + entry.height()) {
                return true;
            }
        }
        return false;
    }

    private float cellIconScale(int cellSize) {
        return Math.max(1.0F, (cellSize - 12) / 16.0F);
    }

    private void renderFloatingStack(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                     double designMouseX, double designMouseY) {
        ItemStack carried = menu.getCarried();
        if (carried.isEmpty()) {
            return;
        }
        int cx = (int) Math.round(designMouseX);
        int cy = (int) Math.round(designMouseY);
        int half = 20;
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 260.0F);
        try {
            roundRect(modern, cx - half - 1, cy - half + 1, cx + half + 1, cy + half + 2, 0x58000000, 4.5F);
            FieldInventoryTheme.itemCard(graphics, modern, cx - half, cy - half, cx + half, cy + half, true, true);
            ItemStack iconStack = carried.getCount() > 1 ? carried.copyWithCount(1) : carried;
            if (IGun.getIGunOrNull(carried) != null) {
                GlassItemIcons.renderModel(graphics, font, iconStack, cx, cy, 32, 26);
            } else {
                GlassItemIcons.renderScaled(graphics, font, iconStack, cx, cy, 1.6F);
            }
            if (carried.getCount() > 1) {
                drawCountBadge(graphics, carried, cx + half, cy + half, false);
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawGridStack(GuiGraphics graphics, ExtendedGuiGraphics modern, ItemStack stack,
                               int left, int top, int right, int bottom,
                               int price, boolean stagedCard, boolean hovered) {
        boolean showPrice = price > 0;
        String caliber = showPrice ? "" : AmmoLabels.of(stack);
        int width = right - left;
        int height = bottom - top;
        int iconTop = top + (caliber.isEmpty() ? (showPrice ? 4 : 6) : 15);
        int iconBottom = bottom - (showPrice ? PRICE_PILL_HEIGHT + 4 : 6);
        int iconX = (left + right) / 2;
        int iconY = (iconTop + iconBottom) / 2;
        ItemStack iconStack = stack.getCount() > 1 ? stack.copyWithCount(1) : stack;

        InventoryItemSize footprint = InventoryItemSize.resolve(stack);
        boolean useModel = IGun.getIGunOrNull(stack) != null
                || width > BACK_CELL + 2 || height > BACK_CELL + 2
                || (stagedCard && (footprint.width() > 1 || footprint.height() > 1));

        if (!caliber.isEmpty()) {
            int badgeBottom = top + 14;
            int iconSize = Math.max(16, Math.min(width - 12, bottom - badgeBottom - 4));
            GlassItemIcons.renderScaled(graphics, font, iconStack,
                    iconX, (badgeBottom + bottom - 2) / 2, iconSize / 16.0F);
        } else if (useModel) {
            int boxW = Math.max(12, width - 12);
            int boxH = Math.max(12, iconBottom - iconTop);
            GlassItemIcons.renderModel(graphics, font, iconStack, iconX, iconY, boxW, boxH);
        } else {
            int avail = Math.min(width - 4, (iconBottom - iconTop) + 8);
            GlassItemIcons.renderScaled(graphics, font, iconStack, iconX, iconY, cellIconScale(avail));
        }

        ArmorUpgradeIcon.drawCellBadge(graphics, stack, left, top, right, bottom);
        ArmorUpgradeIcon.drawUniqueBadge(graphics, stack, left, top, right, bottom);

        if (!caliber.isEmpty()) {
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 210.0F);
            fillPill(graphics, left + 3, top + 3, right - 3, top + 13, 0xD80D0E10);
            float textScale = Math.min(0.82F, (width - 10) / (float) Math.max(1, font.width(caliber)));
            graphics.pose().translate(iconX, top + 5.0F, 1.0F);
            graphics.pose().scale(textScale, textScale, 1.0F);
            drawText(graphics, caliber, -font.width(caliber) / 2, 0, COLOR_TEXT);
            graphics.pose().popPose();
        }

        if (stack.getCount() > 1) {
            drawCountBadge(graphics, stack, right, showPrice ? top : bottom, showPrice);
        }

        if (showPrice) {
            String priceText = formatRoubles(price) + " \u20bd";
            int pillLeft = left + 3;
            int pillRight = right - 3;
            int pillBottom = bottom - 2;
            int pillTop = pillBottom - PRICE_PILL_HEIGHT;
            int pillFill = stagedCard ? 0xA82E200C : 0xC60A0B0D;
            int textColor = stagedCard ? COLOR_ACCENT_BRIGHT : (hovered ? COLOR_ACCENT_BRIGHT : COLOR_TEXT);
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 220.0F);
            fillPill(graphics, pillLeft, pillTop, pillRight, pillBottom, pillFill);
            float textScale = Math.min(0.74F, (pillRight - pillLeft - 6) / (float) Math.max(1, font.width(priceText)));
            float textY = pillTop + (PRICE_PILL_HEIGHT - font.lineHeight * textScale) * 0.5F + 0.5F;
            graphics.pose().translate((pillLeft + pillRight) * 0.5F, textY, 1.0F);
            graphics.pose().scale(textScale, textScale, 1.0F);
            drawText(graphics, priceText, -font.width(priceText) / 2, 0, textColor);
            graphics.pose().popPose();
        }
    }

    private void drawCountBadge(GuiGraphics graphics, ItemStack stack, int right, int anchorY, boolean topAligned) {
        String text = String.valueOf(stack.getCount());
        int textWidth = font.width(text);
        int x = right - 4 - textWidth;
        int y = topAligned ? anchorY + 3 : anchorY - 11;
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 225.0F);
        fillPill(graphics, x - 3, y - 1, right - 2, y + 9, 0xCC0B0C0E);
        drawText(graphics, text, x, y, COLOR_TEXT);
        graphics.pose().popPose();
    }

    private static void fillPill(GuiGraphics graphics, int left, int top, int right, int bottom, int color) {
        if (right - left <= 2 || bottom - top <= 2) {
            graphics.fill(left, top, right, bottom, color);
            return;
        }
        graphics.fill(left + 1, top, right - 1, top + 1, color);
        graphics.fill(left, top + 1, right, bottom - 1, color);
        graphics.fill(left + 1, bottom - 1, right - 1, bottom, color);
    }

    private int[] filterRect(BackpackFilter target) {
        int left = BACK_TRAY_LEFT;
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
        return font.width(tr(filter.label)) + 20 + (filter.icon == null ? 0 : 18);
    }

    private void drawFilters(GuiGraphics graphics, ExtendedGuiGraphics modern, double mouseX, double mouseY) {
        boolean disabled = !menu.getCarried().isEmpty();
        BackpackFilter[] filters = BackpackFilter.values();
        for (int i = 0; i < filters.length; i++) {
            BackpackFilter filter = filters[i];
            int[] rect = filterRect(filter);
            boolean selected = backpackFilter == filter;
            float hover = disabled ? 0.0F : filterHover[i];
            FieldInventoryTheme.control(modern, rect[0], rect[1], rect[2], rect[3],
                    selected, hover, !disabled);
            int color = disabled ? COLOR_DIM : selected ? COLOR_TEXT : UiAnim.lerpArgb(COLOR_MUTED, COLOR_TEXT, hover);
            int textLeft = rect[0] + 10;
            if (filter.icon != null) {
                InventoryUiIcons.draw(graphics, filter.icon, textLeft, rect[1] + 6, 14, color);
                textLeft += 18;
            }
            drawText(graphics, fitText(tr(filter.label), rect[2] - textLeft - 10),
                    textLeft, rect[1] + 9, color);
        }
    }

    private int[] sortButtonRect() {
        int top = TOOLBAR_TOP;
        int keyWidth = font.width(SORT_KEY) + 6;
        int width = 6 + keyWidth + 6 + 14 + 5 + font.width(tr(SORT_LABEL)) + 10;
        int right = BACK_TRAY_RIGHT;
        return new int[]{right - width, top, right, top + TOOLBAR_HEIGHT};
    }

    private void drawSortButton(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                double mouseX, double mouseY) {
        int[] rect = sortButtonRect();
        boolean disabled = !menu.getCarried().isEmpty();
        float hover = disabled ? 0.0F : sortHover;
        FieldInventoryTheme.control(modern, rect[0], rect[1], rect[2], rect[3],
                false, hover, !disabled);
        int keyLeft = rect[0] + 6;
        int keyWidth = font.width(SORT_KEY) + 6;
        int textY = rect[1] + 9;
        FieldInventoryTheme.control(modern, keyLeft, rect[1] + 5,
                keyLeft + keyWidth, rect[3] - 5, false, false, !disabled);
        drawText(graphics, SORT_KEY, keyLeft + 3, textY,
                disabled ? COLOR_DIM : COLOR_ACCENT);
        int iconLeft = keyLeft + keyWidth + 6;
        int labelColor = disabled ? COLOR_DIM : UiAnim.lerpArgb(COLOR_MUTED, COLOR_TEXT, hover);
        InventoryUiIcons.draw(graphics, InventoryUiIcons.Icon.SORT, iconLeft, rect[1] + 6, 14, labelColor);
        drawText(graphics, tr(SORT_LABEL), iconLeft + 19, textY, labelColor);
    }

    private void requestSort() {
        if (!menu.getCarried().isEmpty()) {
            return;
        }
        ModNetworking.sendToServer(new SortInventoryPacket());
    }

    private void roundRect(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                           int color, float radius) {
        GlassTheme.fillRoundRect(modern, left, top, right, bottom, color, radius);
    }

    private boolean isInsideRect(double x, double y, int[] rect) {
        return inside(x, y, rect[0], rect[1], rect[2], rect[3]);
    }

    private String fitText(String text, int width) {
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, Math.max(0, width - font.width("\u2026"))) + "\u2026";
    }

    private static String tr(String key, Object... args) {
        return I18n.get(key, args);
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

    private void drawText(GuiGraphics graphics, String text, int x, int y, int color) {
        drawText(graphics, Component.literal(text), x, y, color);
    }

    private void drawText(GuiGraphics graphics, Component text, int x, int y, int color) {
        graphics.drawString(font, text, x, y, color, false);
    }

    private void drawScaledText(GuiGraphics graphics, String text, int x, int y, float scale, int color) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0.0F);
            graphics.pose().scale(scale, scale, 1.0F);
            drawText(graphics, text, 0, 0, color);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawTextFittedCentered(GuiGraphics graphics, Component text, int left, int right,
                                        int y, int color, float maxScale) {
        int rawWidth = Math.max(1, font.width(text));
        float scale = Math.min(maxScale, Math.max(1, right - left) / (float) rawWidth);
        int centerX = (left + right) / 2;
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(centerX, y, 0.0F);
            graphics.pose().scale(scale, scale, 1.0F);
            drawText(graphics, text, -rawWidth / 2, 0, color);
        } finally {
            graphics.pose().popPose();
        }
    }
}
