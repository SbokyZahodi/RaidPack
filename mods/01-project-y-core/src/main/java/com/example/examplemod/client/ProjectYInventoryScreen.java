package com.example.examplemod.client;

import com.example.examplemod.inventory.InventoryItemSize;
import com.example.examplemod.inventory.ProjectYInventoryLayout;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.DrawWeaponPacket;
import com.example.examplemod.network.DropInventoryItemPacket;
import com.example.examplemod.network.EquipInventoryItemPacket;
import com.example.examplemod.network.SetInventoryGridPositionPacket;
import com.example.examplemod.network.TransferInventoryItemPacket;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Modern UI-styled inventory screen for Project Y.
 *
 * Modern UI supplies the rounded geometry and text rendering layer. Forge's
 * GuiGraphics still renders the actual Minecraft item icons, so every icon
 * remains compatible with vanilla, TaCZ and future content modules.
 */
public final class ProjectYInventoryScreen extends AbstractContainerScreen<ProjectYInventoryMenu> {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;
    private static final int GRID_COLUMNS = ProjectYInventoryLayout.COLUMNS;
    private static final int GRID_ROWS = 5;
    private static final int GRID_CELL = 45;
    private static final int GRID_GAP = 4;
    private static final int GRID_LEFT = 384;
    private static final int GRID_TOP = 154;

    private static final int SHELL_LEFT = 24;
    private static final int SHELL_TOP = 22;
    private static final int SHELL_RIGHT = 936;
    private static final int SHELL_BOTTOM = 518;

    private static final int EQUIPMENT_LEFT = 40;
    private static final int EQUIPMENT_TOP = 92;
    private static final int EQUIPMENT_RIGHT = 270;
    private static final int EQUIPMENT_BOTTOM = 486;
    private static final int WEAPON_SLOT_HEIGHT = 58;
    private static final int PRIMARY_WEAPON_TOP = 190;
    private static final int SECONDARY_WEAPON_TOP = 254;
    private static final int ARMOR_CARD_LEFT = EQUIPMENT_LEFT + 18;
    private static final int ARMOR_CARD_TOP = EQUIPMENT_TOP + 48;
    private static final int ARMOR_CARD_SIZE = 58;

    private static final int LOOT_LEFT = 58;
    private static final int LOOT_TOP = 154;
    private static final int LOOT_COLUMNS = 3;
    private static final int LOOT_CELL = 54;
    private static final int LOOT_GAP = 5;
    // Compact layout for full crates (27 slots): the same 3-column panel
    // squeezes 9 rows into the equipment panel height.
    private static final int LOOT_COMPACT_CELL = 28;
    private static final int LOOT_COMPACT_GAP = 4;

    private static final int GRID_PANEL_LEFT = 286;
    private static final int GRID_PANEL_TOP = 92;
    private static final int GRID_PANEL_RIGHT = 920;
    private static final int GRID_PANEL_BOTTOM = 486;

    private static final int COLOR_BACKDROP = 0xC915191B;
    private static final int COLOR_SHELL = 0xF0131719;
    private static final int COLOR_PANEL = 0xEE171D20;
    private static final int COLOR_PANEL_ALT = 0xE21C2427;
    private static final int COLOR_CELL = 0xF021282A;
    private static final int COLOR_CELL_HOVER = 0xF0313C3C;
    private static final int COLOR_TEXT = 0xFFF1EEE5;
    private static final int COLOR_MUTED = 0xFFA7B0AC;
    private static final int COLOR_DIM = 0xFF68736F;
    private static final int COLOR_ACCENT = 0xFFFFB347;
    private static final int COLOR_ACCENT_SOFT = 0xFF8E6B3D;
    private static final int COLOR_ACCENT_GLOW = 0x553D3020;
    private static final int CONTEXT_MENU_WIDTH = 156;
    private static final int CONTEXT_MENU_HEIGHT = 62;
    private static final int CONTEXT_ACTION_TOP = 25;
    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private List<GridEntry> entries = List.of();
    private int heldMenuSlot = -1;
    private int heldCellOffsetX;
    private int heldCellOffsetY;
    private boolean draggingGridItem;
    private boolean gridItemDragged;
    private double dragStartX;
    private double dragStartY;
    private int contextMenuSlot = -1;
    private int contextMenuX;
    private int contextMenuY;

    public ProjectYInventoryScreen(ProjectYInventoryMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = DESIGN_WIDTH;
        imageHeight = DESIGN_HEIGHT;
        titleLabelX = 0;
        titleLabelY = 0;
        inventoryLabelX = 0;
        inventoryLabelY = 0;
    }

    public static void applyServerLayout(Map<Integer, ProjectYInventoryLayout.Placement> layout) {
        if (Minecraft.getInstance().screen instanceof ProjectYInventoryScreen screen) {
            screen.menu.applyLayout(layout);
            screen.entries = screen.buildEntries();
        }
    }

    @Override
    protected void init() {
        super.init();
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
        entries = buildEntries();

        graphics.fill(0, 0, width, height, COLOR_BACKDROP);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawShell(graphics, modern);
            drawHeader(graphics);
            if (menu.hasLootContainer()) {
                drawLootContainer(graphics, modern, mouseX, mouseY);
            } else {
                drawEquipment(graphics, modern, mouseX, mouseY);
            }
            drawInventoryGrid(graphics, modern, mouseX, mouseY);
            drawFooter(graphics);
            renderFloatingStack(graphics, mouseX, mouseY);
            drawContextMenu(graphics, modern, mouseX, mouseY);
        } finally {
            graphics.pose().popPose();
        }

        GridEntry hovered = entryAt(mouseX, mouseY);
        ItemStack tooltipStack;
        if (hovered != null) {
            tooltipStack = hovered.stack();
        } else if (menu.hasLootContainer()) {
            tooltipStack = lootStackAt(mouseX, mouseY);
        } else {
            tooltipStack = equipmentStackAt(mouseX, mouseY);
        }
        if (contextMenuSlot < 0 && !tooltipStack.isEmpty()) {
            List<Component> tooltip = new ArrayList<>();
            tooltip.add(tooltipStack.getHoverName());
            if (tooltipStack.getCount() > 1) {
                tooltip.add(Component.literal("КОЛИЧЕСТВО  " + tooltipStack.getCount()));
            }
            graphics.renderTooltip(font, tooltip, Optional.empty(), mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 && button != 1) {
            return true;
        }

        if (contextMenuSlot >= 0) {
            if (button == 0 && isInside(mouseX, mouseY,
                    contextMenuX + 5, contextMenuY + CONTEXT_ACTION_TOP,
                    contextMenuX + CONTEXT_MENU_WIDTH - 5, contextMenuY + CONTEXT_MENU_HEIGHT - 5)) {
                ModNetworking.sendToServer(new DropInventoryItemPacket(contextMenuSlot));
                closeContextMenu();
                return true;
            }
            closeContextMenu();
            if (button == 0) {
                return true;
            }
        }

        if (button == 1 && heldMenuSlot >= 0) {
            clearHeldItem();
            return true;
        }

        if (isInside(mouseX, mouseY, SHELL_RIGHT - 58, SHELL_TOP + 15, SHELL_RIGHT - 14, SHELL_TOP + 43)) {
            onClose();
            return true;
        }

        GridEntry targetEntry = entryAt(mouseX, mouseY);
        int[] targetCell = gridCellAt(mouseX, mouseY);
        int targetEquipmentSlot = equipmentSlotAt(mouseX, mouseY);
        int targetLootSlot = lootSlotAt(mouseX, mouseY);

        if (button == 1 && targetEntry != null) {
            openContextMenu(targetEntry.menuSlot(), mouseX, mouseY);
            return true;
        }
        if (button == 1 && !menu.hasLootContainer() && targetEquipmentSlot >= 0
                && !contextStackAt(targetEquipmentSlot).isEmpty()) {
            openContextMenu(targetEquipmentSlot, mouseX, mouseY);
            return true;
        }

        if (button == 0 && heldMenuSlot >= 0 && targetLootSlot >= 0) {
            ModNetworking.sendToServer(new TransferInventoryItemPacket(
                    heldMenuSlot, targetLootSlot));
            clearHeldItem();
            return true;
        }

        if (targetLootSlot >= 0) {
            if (minecraft.gameMode != null && minecraft.player != null) {
                ClickType clickType = hasShiftDown() ? ClickType.QUICK_MOVE : ClickType.PICKUP;
                minecraft.gameMode.handleInventoryMouseClick(
                        menu.containerId, targetLootSlot, button, clickType, minecraft.player);
            }
            return true;
        }

        if (button == 0 && heldMenuSlot >= 0 && targetCell != null) {
            requestGridMove(targetCell);
            clearHeldItem();
            return true;
        }

        if (button == 0 && heldMenuSlot >= 0 && targetEquipmentSlot >= 0) {
            ModNetworking.sendToServer(new EquipInventoryItemPacket(
                    heldMenuSlot, targetEquipmentSlot));
            clearHeldItem();
            return true;
        }

        if (button == 0 && menu.getCarried().isEmpty() && targetEntry != null) {
            beginHolding(targetEntry, mouseX, mouseY);
            return true;
        }

        // Equipment and loadout slots retain their specialised container
        // rules. Grid-to-grid movement never enters vanilla's carried-stack
        // state, which removes the hidden-hotbar and packet-order races.
        ItemStack carriedBefore = menu.getCarried().copy();
        int menuSlot = targetEquipmentSlot;
        if (menuSlot < 0 && !menu.getCarried().isEmpty() && targetCell != null) {
            menuSlot = firstEmptyPlayerSlot();
        }
        if (menuSlot >= 0) {
            ClickType clickType = hasShiftDown() ? ClickType.QUICK_MOVE : ClickType.PICKUP;
            if (minecraft.gameMode != null && minecraft.player != null) {
                minecraft.gameMode.handleInventoryMouseClick(
                        menu.containerId, menuSlot, button, clickType, minecraft.player);

                // A normal pickup click changes the vanilla stack location;
                // this second server request pins that stack to the cell the
                // player actually clicked instead of repacking it to the top.
                if (button == 0 && clickType == ClickType.PICKUP && !carriedBefore.isEmpty()) {
                    if (targetCell != null && isPlacementAvailable(
                            targetCell[0], targetCell[1], carriedBefore, menuSlot)) {
                        ModNetworking.sendToServer(new SetInventoryGridPositionPacket(
                                menuSlot, targetCell[0], targetCell[1]));
                    }
                }
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && draggingGridItem) {
            if (gridItemDragged) {
                int[] targetCell = gridCellAt(mouseX, mouseY);
                if (targetCell != null) {
                    requestGridMove(targetCell);
                }
                clearHeldItem();
            }
            draggingGridItem = false;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && draggingGridItem
                && Math.abs(mouseX - dragStartX) + Math.abs(mouseY - dragStartY) > 3.0D) {
            gridItemDragged = true;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollDelta) {
        if (scrollDelta != 0.0D) {
            int active = menu.getWeaponLoadout().getActiveSlot();
            int direction = scrollDelta < 0.0D ? 1 : -1;
            int firstChoice = active < 0 ? (direction > 0 ? 0 : 1) : Math.floorMod(active + direction, 2);
            int secondChoice = 1 - firstChoice;
            int target = !displayedWeaponAt(ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT + firstChoice).isEmpty()
                    ? firstChoice
                    : !displayedWeaponAt(ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT + secondChoice).isEmpty()
                    ? secondChoice : -1;
            if (target >= 0 && target != active) {
                ModNetworking.sendToServer(new DrawWeaponPacket(target));
            }
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && contextMenuSlot >= 0) {
            closeContextMenu();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && heldMenuSlot >= 0) {
            clearHeldItem();
            return true;
        }
        int weaponSlot = InventoryClient.weaponSlotForKey(keyCode);
        if (weaponSlot >= 0) {
            ModNetworking.sendToServer(new DrawWeaponPacket(weaponSlot));
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_I && minecraft.player != null) {
            onClose();
            minecraft.setScreen(new InventoryScreen(minecraft.player));
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || InventoryClient.matchesOpenKey(keyCode, scanCode)
                || minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void updateLayout() {
        layoutScale = Math.min(width / (float) DESIGN_WIDTH, height / (float) DESIGN_HEIGHT);
        originX = (width - DESIGN_WIDTH * layoutScale) * 0.5F;
        originY = (height - DESIGN_HEIGHT * layoutScale) * 0.5F;
    }

    private void drawShell(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        roundRect(modern, SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM, COLOR_SHELL, 10.0F);
        graphics.fill(SHELL_LEFT + 18, SHELL_TOP + 52, SHELL_RIGHT - 18, SHELL_TOP + 53, COLOR_ACCENT_SOFT);
        graphics.fill(SHELL_LEFT + 18, SHELL_BOTTOM - 31, SHELL_RIGHT - 18, SHELL_BOTTOM - 30, COLOR_ACCENT_GLOW);
        graphics.fill(SHELL_LEFT + 18, SHELL_TOP + 53, SHELL_LEFT + 20, SHELL_BOTTOM - 31, 0x331F2929);
        graphics.fill(SHELL_RIGHT - 20, SHELL_TOP + 53, SHELL_RIGHT - 18, SHELL_BOTTOM - 31, 0x331F2929);
    }

    private void drawHeader(GuiGraphics graphics) {
        drawText(graphics, "СЧЁТ", SHELL_RIGHT - 170, SHELL_TOP + 13, COLOR_MUTED);
        drawText(graphics, formatRoubles(menu.getRoubles()) + " ₽", SHELL_RIGHT - 170, SHELL_TOP + 29, COLOR_ACCENT);
        drawText(graphics, "E", SHELL_RIGHT - 48, SHELL_TOP + 19, COLOR_ACCENT);
        drawText(graphics, "ЗАКРЫТЬ", SHELL_RIGHT - 38, SHELL_TOP + 19, COLOR_DIM);
    }

    private void drawEquipment(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        drawPanel(modern, EQUIPMENT_LEFT, EQUIPMENT_TOP, EQUIPMENT_RIGHT, EQUIPMENT_BOTTOM);
        drawText(graphics, "ЭКИПИРОВКА", EQUIPMENT_LEFT + 16, EQUIPMENT_TOP + 15, COLOR_TEXT);
        drawText(graphics, "БРОНЯ", ARMOR_CARD_LEFT + 72, ARMOR_CARD_TOP + 22, COLOR_MUTED);
        drawEquipmentSlot(graphics, modern, ProjectYInventoryMenu.ARMOR_SLOT, EquipmentSlot.CHEST,
                ARMOR_CARD_LEFT, ARMOR_CARD_TOP, ARMOR_CARD_SIZE, ARMOR_CARD_SIZE, mouseX, mouseY);

        drawWeaponLoadoutSlot(graphics, modern, ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT,
                "1  ОСНОВНОЕ ОРУЖИЕ", EQUIPMENT_LEFT + 18, EQUIPMENT_TOP + PRIMARY_WEAPON_TOP,
                194, WEAPON_SLOT_HEIGHT, mouseX, mouseY);
        drawWeaponLoadoutSlot(graphics, modern, ProjectYInventoryMenu.SECONDARY_WEAPON_SLOT,
                "2  ВТОРОСТЕПЕННОЕ", EQUIPMENT_LEFT + 18, EQUIPMENT_TOP + SECONDARY_WEAPON_TOP,
                194, WEAPON_SLOT_HEIGHT, mouseX, mouseY);
    }

    private void drawLootContainer(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   int mouseX, int mouseY) {
        drawPanel(modern, EQUIPMENT_LEFT, EQUIPMENT_TOP, EQUIPMENT_RIGHT, EQUIPMENT_BOTTOM);
        drawText(graphics, "КОНТЕЙНЕР", EQUIPMENT_LEFT + 16, EQUIPMENT_TOP + 15, COLOR_TEXT);
        String subtitle = menu.getLootTitle().getString();
        if (subtitle.length() > 26) {
            subtitle = subtitle.substring(0, 25) + "…";
        }
        drawText(graphics, subtitle, EQUIPMENT_LEFT + 16, EQUIPMENT_TOP + 32, COLOR_ACCENT);
        graphics.fill(EQUIPMENT_LEFT + 16, EQUIPMENT_TOP + 48, EQUIPMENT_RIGHT - 16,
                EQUIPMENT_TOP + 49, COLOR_ACCENT_GLOW);

        for (int slot = 0; slot < menu.getLootSlotCount(); slot++) {
            int column = slot % LOOT_COLUMNS;
            int row = slot / LOOT_COLUMNS;
            int left = lootCellLeft(column);
            int top = lootCellTop(row);
            int size = lootCellSize();
            boolean hovered = isInside(mouseX, mouseY, left, top, left + size, top + size);
            roundRect(modern, left, top, left + size, top + size,
                    hovered ? COLOR_CELL_HOVER : COLOR_CELL, 5.0F);
            graphics.fill(left, top, left + size, top + 2,
                    hovered ? COLOR_ACCENT : COLOR_ACCENT_GLOW);

            ItemStack stack = stackAt(menu.getLootSlotStart() + slot);
            if (!stack.isEmpty()) {
                int iconX = left + (size - 16) / 2;
                int iconY = top + (size - 16) / 2;
                graphics.renderItem(stack, iconX, iconY);
                graphics.renderItemDecorations(font, stack, iconX, iconY);
            }
        }

        drawText(graphics, "ЛКМ  ВЗЯТЬ     SHIFT+ЛКМ  ЗАБРАТЬ",
                EQUIPMENT_LEFT + 16, EQUIPMENT_BOTTOM - 31, COLOR_MUTED);
        drawText(graphics, "Перенесите добычу в рюкзак перед выходом",
                EQUIPMENT_LEFT + 16, EQUIPMENT_BOTTOM - 16, COLOR_DIM);
    }

    private void drawEquipmentSlot(GuiGraphics graphics, ExtendedGuiGraphics modern, int menuSlot,
                                   EquipmentSlot equipmentSlot, int left, int top, int slotWidth,
                                   int slotHeight, int mouseX, int mouseY) {
        boolean hovered = isInside(mouseX, mouseY, left, top, left + slotWidth, top + slotHeight);
        roundRect(modern, left, top, left + slotWidth, top + slotHeight,
                hovered ? COLOR_CELL_HOVER : COLOR_CELL, 5.0F);
        graphics.fill(left, top, left + slotWidth, top + 2, hovered ? COLOR_ACCENT : COLOR_ACCENT_GLOW);

        ItemStack stack = stackAt(menuSlot);
        if (stack.isEmpty()) {
            drawEquipmentGlyph(graphics, left + slotWidth / 2, top + slotHeight / 2 + 4,
                    equipmentSlot, hovered ? COLOR_ACCENT : COLOR_DIM);
            return;
        }

        int iconX = left + (slotWidth - 16) / 2;
        int iconY = top + (slotHeight - 16) / 2 + 3;
        graphics.renderItem(stack, iconX, iconY);
        graphics.renderItemDecorations(font, stack, iconX, iconY);
    }

    private void drawWeaponLoadoutSlot(GuiGraphics graphics, ExtendedGuiGraphics modern, int menuSlot,
                                       String label, int left, int top, int slotWidth, int slotHeight,
                                       int mouseX, int mouseY) {
        boolean hovered = isInside(mouseX, mouseY, left, top, left + slotWidth, top + slotHeight);
        roundRect(modern, left, top, left + slotWidth, top + slotHeight,
                hovered ? COLOR_CELL_HOVER : COLOR_CELL, 5.0F);
        graphics.fill(left, top, left + slotWidth, top + 2,
                hovered ? COLOR_ACCENT : COLOR_ACCENT_GLOW);
        drawText(graphics, label, left + 12, top + 9, COLOR_MUTED);

        ItemStack stack = displayedWeaponAt(menuSlot);
        int centerX = left + slotWidth / 2;
        int centerY = top + 39;
        if (stack.isEmpty()) {
            drawEmptyWeaponSlot(graphics, centerX, centerY, hovered ? COLOR_ACCENT : COLOR_DIM);
        } else {
            renderModelItem(graphics, stack, centerX, centerY, 70, 38);
        }
    }

    private void drawInventoryGrid(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        drawPanel(modern, GRID_PANEL_LEFT, GRID_PANEL_TOP, GRID_PANEL_RIGHT, GRID_PANEL_BOTTOM);
        drawText(graphics, "РЮКЗАК", GRID_PANEL_LEFT + 16, GRID_PANEL_TOP + 15, COLOR_TEXT);
        drawText(graphics, occupiedCellCount() + " / " + (GRID_COLUMNS * GRID_ROWS) + " КЛЕТОК",
                GRID_PANEL_RIGHT - 133, GRID_PANEL_TOP + 15, COLOR_MUTED);
        graphics.fill(GRID_PANEL_LEFT + 16, GRID_PANEL_TOP + 31, GRID_PANEL_RIGHT - 16,
                GRID_PANEL_TOP + 32, COLOR_ACCENT_GLOW);

        for (int row = 0; row < GRID_ROWS; row++) {
            for (int column = 0; column < GRID_COLUMNS; column++) {
                int x = cellLeft(column);
                int y = cellTop(row);
                boolean hovered = isInside(mouseX, mouseY, x, y, x + GRID_CELL, y + GRID_CELL);
                roundRect(modern, x, y, x + GRID_CELL, y + GRID_CELL,
                        hovered ? COLOR_CELL_HOVER : COLOR_CELL, 4.0F);
            }
        }

        for (GridEntry entry : entries) {
            int left = cellLeft(entry.x());
            int top = cellTop(entry.y());
            int right = cellLeft(entry.x() + entry.width() - 1) + GRID_CELL;
            int bottom = cellTop(entry.y() + entry.height() - 1) + GRID_CELL;
            boolean hovered = entryAt(mouseX, mouseY) == entry;
            boolean held = entry.menuSlot() == heldMenuSlot;
            int color = held ? 0xAA473922 : hovered ? COLOR_ACCENT_GLOW : COLOR_PANEL_ALT;
            roundRect(modern, left + 2, top + 2, right - 2, bottom - 2, color, 4.0F);
            graphics.fill(left + 2, top + 2, right - 2, top + 4,
                    held || hovered ? COLOR_ACCENT : COLOR_ACCENT_SOFT);

            int iconX = left + (right - left) / 2;
            int iconY = top + (bottom - top) / 2;
            if (entry.width() > 1 || entry.height() > 1) {
                renderModelItem(graphics, entry.stack(), iconX, iconY,
                        right - left - 12, bottom - top - 12);
            } else {
                graphics.renderItem(entry.stack(), iconX - 8, iconY - 8);
                graphics.renderItemDecorations(font, entry.stack(), iconX - 8, iconY - 8);
            }
        }

        drawHeldPlacementPreview(graphics, mouseX, mouseY);
    }

    private void drawFooter(GuiGraphics graphics) {
        drawText(graphics, "E", SHELL_LEFT + 22, SHELL_BOTTOM - 21, COLOR_ACCENT);
        drawText(graphics, "ЗАКРЫТЬ", SHELL_LEFT + 38, SHELL_BOTTOM - 21, COLOR_MUTED);
        drawText(graphics, "ЛКМ  ВЗЯТЬ / ПЕРЕМЕСТИТЬ     ПКМ  МЕНЮ / ОТМЕНА     1–2 / КОЛЕСО  ОРУЖИЕ",
                SHELL_LEFT + 164, SHELL_BOTTOM - 21, COLOR_DIM);
    }

    private void drawContextMenu(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                 int mouseX, int mouseY) {
        ItemStack stack = contextStackAt(contextMenuSlot);
        if (contextMenuSlot < 0 || stack.isEmpty()) {
            return;
        }

        // Item renderers (especially TaCZ's large 3D models) use their own
        // positive Z offset. Put the complete popup above the item layer so
        // depth testing cannot let an icon punch through its background.
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 500.0F);
        try {
            roundRect(modern, contextMenuX, contextMenuY,
                    contextMenuX + CONTEXT_MENU_WIDTH, contextMenuY + CONTEXT_MENU_HEIGHT,
                    0xFA111719, 5.0F);
            graphics.fill(contextMenuX + 1, contextMenuY + 1,
                    contextMenuX + CONTEXT_MENU_WIDTH - 1, contextMenuY + 3, COLOR_ACCENT);
            drawText(graphics, "ДЕЙСТВИЯ", contextMenuX + 9, contextMenuY + 9, COLOR_MUTED);

            boolean hovered = isInside(mouseX, mouseY,
                    contextMenuX + 5, contextMenuY + CONTEXT_ACTION_TOP,
                    contextMenuX + CONTEXT_MENU_WIDTH - 5, contextMenuY + CONTEXT_MENU_HEIGHT - 5);
            roundRect(modern, contextMenuX + 5, contextMenuY + CONTEXT_ACTION_TOP,
                    contextMenuX + CONTEXT_MENU_WIDTH - 5, contextMenuY + CONTEXT_MENU_HEIGHT - 5,
                    hovered ? 0xFF55302D : 0xFF2B2423, 3.0F);
            drawText(graphics, stack.getCount() > 1 ? "ВЫБРОСИТЬ СТАК" : "ВЫБРОСИТЬ",
                    contextMenuX + 14, contextMenuY + 37, hovered ? 0xFFFFC0B8 : 0xFFE69A91);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void renderFloatingStack(GuiGraphics graphics, int mouseX, int mouseY) {
        ItemStack floating = heldMenuSlot >= 0 ? stackAt(heldMenuSlot) : menu.getCarried();
        if (!floating.isEmpty()) {
            int x = Math.round((mouseX - originX) / layoutScale);
            int y = Math.round((mouseY - originY) / layoutScale);
            graphics.fill(x - 2, y - 2, x + 18, y + 18, COLOR_ACCENT_GLOW);
            graphics.renderItem(floating, x, y);
            graphics.renderItemDecorations(font, floating, x, y);
        }
    }

    private void drawHeldPlacementPreview(GuiGraphics graphics, int mouseX, int mouseY) {
        int[] placement = heldPlacementAt(mouseX, mouseY);
        ItemStack held = stackAt(heldMenuSlot);
        if (placement == null || held.isEmpty()) {
            return;
        }
        InventoryItemSize size = InventoryItemSize.resolve(held);
        boolean valid = canPlaceOrSwap(placement[0], placement[1], heldMenuSlot);
        int color = valid ? 0xCCFFB347 : 0xCCB84B45;
        int left = cellLeft(placement[0]);
        int top = cellTop(placement[1]);
        int right = cellLeft(placement[0] + size.width() - 1) + GRID_CELL;
        int bottom = cellTop(placement[1] + size.height() - 1) + GRID_CELL;
        graphics.fill(left, top, right, top + 2, color);
        graphics.fill(left, bottom - 2, right, bottom, color);
        graphics.fill(left, top, left + 2, bottom, color);
        graphics.fill(right - 2, top, right, bottom, color);
    }

    private void drawPanel(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        roundRect(modern, left, top, right, bottom, COLOR_PANEL, 7.0F);
        modern.setColor(COLOR_ACCENT_GLOW);
        modern.fillRoundRect(left + 1, top + 1, right - 1, top + 3, 2.0F);
    }

    private void drawEquipmentGlyph(GuiGraphics graphics, int centerX, int centerY,
                                    EquipmentSlot slot, int color) {
        ResourceLocation spriteId = switch (slot) {
            case HEAD -> InventoryMenu.EMPTY_ARMOR_SLOT_HELMET;
            case CHEST -> InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE;
            case LEGS -> InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS;
            case FEET -> InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS;
            default -> InventoryMenu.EMPTY_ARMOR_SLOT_HELMET;
        };
        TextureAtlasSprite sprite = minecraft.getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(spriteId);
        graphics.blit(centerX - 8, centerY - 8, 0, 16, 16, sprite);
    }

    /**
     * GuiGraphics delegates to Minecraft's ItemRenderer, so TaCZ's custom
     * item/model renderer remains active instead of drawing a copied bitmap.
     * TaCZ guns get a horizontal fit so a 4x2 footprint reads as a long gun.
     */
    private void renderModelItem(GuiGraphics graphics, ItemStack stack, int centerX, int centerY,
                                 int maxWidth, int maxHeight) {
        if (stack.isEmpty()) {
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(centerX, centerY, 0.0F);
        // Keep the baked model's proportions. The model itself already has a
        // horizontal silhouette for TaCZ guns, so only its uniform size needs
        // to grow to fit the long 4x2 footprint.
        float scale = Math.min(maxWidth, maxHeight) / 16.0F * 0.68F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.renderItem(stack, -8, -8);
        graphics.pose().popPose();
        graphics.renderItemDecorations(font, stack, centerX - 8, centerY - 8);
    }

    private void drawEmptyWeaponSlot(GuiGraphics graphics, int centerX, int centerY, int color) {
        graphics.fill(centerX - 15, centerY - 10, centerX + 15, centerY - 8, color);
        graphics.fill(centerX - 15, centerY + 8, centerX + 15, centerY + 10, color);
        graphics.fill(centerX - 15, centerY - 8, centerX - 13, centerY + 8, color);
        graphics.fill(centerX + 13, centerY - 8, centerX + 15, centerY + 8, color);
    }

    private List<GridEntry> buildEntries() {
        boolean[][] occupied = new boolean[GRID_ROWS][GRID_COLUMNS];
        List<GridEntry> result = new ArrayList<>();
        int[] orderedMenuSlots = new int[ProjectYInventoryMenu.PLAYER_SLOT_COUNT];
        int cursor = 0;
        for (int slot = 9; slot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT; slot++) {
            orderedMenuSlots[cursor++] = slot;
        }
        for (int slot = 0; slot < 9; slot++) {
            orderedMenuSlots[cursor++] = slot;
        }

        for (int menuSlot : orderedMenuSlots) {
            if (isActiveWeaponHotbarSlot(menuSlot)) {
                continue;
            }
            ItemStack stack = stackAt(menuSlot);
            if (stack.isEmpty()) {
                continue;
            }
            InventoryItemSize size = InventoryItemSize.resolve(stack);
            ProjectYInventoryLayout.Placement saved = menu.getLayout().get(menuSlot);
            int[] position = saved != null && canUseSavedPosition(occupied, saved, size)
                    ? new int[]{saved.x(), saved.y()}
                    : findFreePosition(occupied, size.width(), size.height());
            if (position == null) {
                continue;
            }
            for (int row = position[1]; row < position[1] + size.height(); row++) {
                for (int column = position[0]; column < position[0] + size.width(); column++) {
                    occupied[row][column] = true;
                }
            }
            result.add(new GridEntry(menuSlot, stack, position[0], position[1], size.width(), size.height()));
        }
        return List.copyOf(result);
    }

    private boolean isActiveWeaponHotbarSlot(int menuSlot) {
        if (minecraft.player == null || menuSlot < 0
                || menuSlot >= ProjectYInventoryMenu.PLAYER_SLOT_COUNT
                || menu.getWeaponLoadout().getActiveInventorySlot() != menuSlot) {
            return false;
        }
        ItemStack handStack = stackAt(menuSlot);
        return menu.getWeaponLoadout().getActiveSlot() >= 0
                && ProjectYWeaponLoadout.isTaCZWeapon(handStack);
    }

    private boolean canUseSavedPosition(boolean[][] occupied,
                                        ProjectYInventoryLayout.Placement placement,
                                        InventoryItemSize size) {
        if (placement.x() < 0 || placement.y() < 0
                || placement.x() + size.width() > GRID_COLUMNS
                || placement.y() + size.height() > GRID_ROWS) {
            return false;
        }
        for (int y = placement.y(); y < placement.y() + size.height(); y++) {
            for (int x = placement.x(); x < placement.x() + size.width(); x++) {
                if (occupied[y][x]) {
                    return false;
                }
            }
        }
        return true;
    }

    private int[] findFreePosition(boolean[][] occupied, int itemWidth, int itemHeight) {
        for (int row = 0; row <= GRID_ROWS - itemHeight; row++) {
            for (int column = 0; column <= GRID_COLUMNS - itemWidth; column++) {
                boolean free = true;
                for (int offsetY = 0; offsetY < itemHeight && free; offsetY++) {
                    for (int offsetX = 0; offsetX < itemWidth; offsetX++) {
                        if (occupied[row + offsetY][column + offsetX]) {
                            free = false;
                            break;
                        }
                    }
                }
                if (free) {
                    return new int[]{column, row};
                }
            }
        }
        return null;
    }

    private GridEntry entryAt(double mouseX, double mouseY) {
        double x = toDesignX(mouseX);
        double y = toDesignY(mouseY);
        for (GridEntry entry : entries) {
            int left = cellLeft(entry.x());
            int top = cellTop(entry.y());
            int right = cellLeft(entry.x() + entry.width() - 1) + GRID_CELL;
            int bottom = cellTop(entry.y() + entry.height() - 1) + GRID_CELL;
            if (x >= left && x < right && y >= top && y < bottom) {
                return entry;
            }
        }
        return null;
    }

    private void beginHolding(GridEntry entry, double mouseX, double mouseY) {
        heldMenuSlot = entry.menuSlot();
        double localX = toDesignX(mouseX) - cellLeft(entry.x());
        double localY = toDesignY(mouseY) - cellTop(entry.y());
        heldCellOffsetX = Math.max(0, Math.min(entry.width() - 1,
                (int) (localX / (GRID_CELL + GRID_GAP))));
        heldCellOffsetY = Math.max(0, Math.min(entry.height() - 1,
                (int) (localY / (GRID_CELL + GRID_GAP))));
        draggingGridItem = true;
        gridItemDragged = false;
        dragStartX = mouseX;
        dragStartY = mouseY;
    }

    private void requestGridMove(int[] hoveredCell) {
        if (heldMenuSlot < 0) {
            return;
        }
        int targetX = hoveredCell[0] - heldCellOffsetX;
        int targetY = hoveredCell[1] - heldCellOffsetY;
        ModNetworking.sendToServer(new SetInventoryGridPositionPacket(heldMenuSlot, targetX, targetY));
    }

    private int[] heldPlacementAt(double mouseX, double mouseY) {
        if (heldMenuSlot < 0) {
            return null;
        }
        int[] hoveredCell = gridCellAt(mouseX, mouseY);
        return hoveredCell == null ? null
                : new int[]{hoveredCell[0] - heldCellOffsetX, hoveredCell[1] - heldCellOffsetY};
    }

    private void clearHeldItem() {
        heldMenuSlot = -1;
        heldCellOffsetX = 0;
        heldCellOffsetY = 0;
        draggingGridItem = false;
        gridItemDragged = false;
    }

    private void openContextMenu(int menuSlot, double mouseX, double mouseY) {
        if (contextStackAt(menuSlot).isEmpty()) {
            return;
        }
        clearHeldItem();
        contextMenuSlot = menuSlot;
        int requestedX = (int) Math.round(toDesignX(mouseX));
        int requestedY = (int) Math.round(toDesignY(mouseY));
        contextMenuX = Math.max(SHELL_LEFT + 8,
                Math.min(SHELL_RIGHT - CONTEXT_MENU_WIDTH - 8, requestedX));
        contextMenuY = Math.max(SHELL_TOP + 8,
                Math.min(SHELL_BOTTOM - CONTEXT_MENU_HEIGHT - 8, requestedY));
    }

    private void closeContextMenu() {
        contextMenuSlot = -1;
    }

    private ItemStack contextStackAt(int menuSlot) {
        if (menuSlot == ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT
                || menuSlot == ProjectYInventoryMenu.SECONDARY_WEAPON_SLOT) {
            return displayedWeaponAt(menuSlot);
        }
        return stackAt(menuSlot);
    }

    private int menuSlotAt(double mouseX, double mouseY) {
        GridEntry entry = entryAt(mouseX, mouseY);
        if (entry != null) {
            return entry.menuSlot();
        }

        int[] targetCell = gridCellAt(mouseX, mouseY);
        if (targetCell != null && !menu.getCarried().isEmpty()) {
            int emptyGridSlot = firstEmptyPlayerSlot();
            if (emptyGridSlot >= 0 && isPlacementAvailable(
                    targetCell[0], targetCell[1], menu.getCarried(), emptyGridSlot)) {
                return emptyGridSlot;
            }
        }

        if (isInside(mouseX, mouseY, ARMOR_CARD_LEFT, ARMOR_CARD_TOP,
                ARMOR_CARD_LEFT + ARMOR_CARD_SIZE, ARMOR_CARD_TOP + ARMOR_CARD_SIZE)) {
            return ProjectYInventoryMenu.ARMOR_SLOT;
        }
        if (isInside(mouseX, mouseY, EQUIPMENT_LEFT + 18, EQUIPMENT_TOP + PRIMARY_WEAPON_TOP,
                EQUIPMENT_LEFT + 212, EQUIPMENT_TOP + PRIMARY_WEAPON_TOP + WEAPON_SLOT_HEIGHT)) {
            return ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT;
        }
        if (isInside(mouseX, mouseY, EQUIPMENT_LEFT + 18, EQUIPMENT_TOP + SECONDARY_WEAPON_TOP,
                EQUIPMENT_LEFT + 212, EQUIPMENT_TOP + SECONDARY_WEAPON_TOP + WEAPON_SLOT_HEIGHT)) {
            return ProjectYInventoryMenu.SECONDARY_WEAPON_SLOT;
        }
        return -1;
    }

    private ItemStack equipmentStackAt(double mouseX, double mouseY) {
        int slot = equipmentSlotAt(mouseX, mouseY);
        return slot < 0 ? ItemStack.EMPTY : stackAt(slot);
    }

    private int equipmentSlotAt(double mouseX, double mouseY) {
        if (isInside(mouseX, mouseY, ARMOR_CARD_LEFT, ARMOR_CARD_TOP,
                ARMOR_CARD_LEFT + ARMOR_CARD_SIZE, ARMOR_CARD_TOP + ARMOR_CARD_SIZE)) {
            return ProjectYInventoryMenu.ARMOR_SLOT;
        }
        if (isInside(mouseX, mouseY, EQUIPMENT_LEFT + 18, EQUIPMENT_TOP + PRIMARY_WEAPON_TOP,
                EQUIPMENT_LEFT + 212, EQUIPMENT_TOP + PRIMARY_WEAPON_TOP + WEAPON_SLOT_HEIGHT)) {
            return ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT;
        }
        if (isInside(mouseX, mouseY, EQUIPMENT_LEFT + 18, EQUIPMENT_TOP + SECONDARY_WEAPON_TOP,
                EQUIPMENT_LEFT + 212, EQUIPMENT_TOP + SECONDARY_WEAPON_TOP + WEAPON_SLOT_HEIGHT)) {
            return ProjectYInventoryMenu.SECONDARY_WEAPON_SLOT;
        }
        return -1;
    }

    private int firstEmptyPlayerSlot() {
        // Prefer the actual backpack storage and never put a stowed item into
        // Inventory.selected: that physical hotbar cell is Minecraft's hand.
        for (int slot = 9; slot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT; slot++) {
            if (stackAt(slot).isEmpty()) {
                return slot;
            }
        }
        int selectedSlot = minecraft.player == null ? -1 : minecraft.player.getInventory().selected;
        for (int slot = 0; slot < 9; slot++) {
            if (slot != selectedSlot && stackAt(slot).isEmpty()) {
                return slot;
            }
        }
        return -1;
    }

    private int lootSlotAt(double mouseX, double mouseY) {
        if (!menu.hasLootContainer()) {
            return -1;
        }
        for (int slot = 0; slot < menu.getLootSlotCount(); slot++) {
            int column = slot % LOOT_COLUMNS;
            int row = slot / LOOT_COLUMNS;
            int left = lootCellLeft(column);
            int top = lootCellTop(row);
            if (isInside(mouseX, mouseY, left, top,
                    left + lootCellSize(), top + lootCellSize())) {
                return menu.getLootSlotStart() + slot;
            }
        }
        return -1;
    }

    private ItemStack lootStackAt(double mouseX, double mouseY) {
        int slot = lootSlotAt(mouseX, mouseY);
        return slot < 0 ? ItemStack.EMPTY : stackAt(slot);
    }

    private int lootCellSize() {
        return menu.getLootSlotCount() <= LOOT_COLUMNS * LOOT_COLUMNS
                ? LOOT_CELL : LOOT_COMPACT_CELL;
    }

    private int lootCellGap() {
        return menu.getLootSlotCount() <= LOOT_COLUMNS * LOOT_COLUMNS
                ? LOOT_GAP : LOOT_COMPACT_GAP;
    }

    private int lootCellLeft(int column) {
        return LOOT_LEFT + column * (lootCellSize() + lootCellGap());
    }

    private int lootCellTop(int row) {
        return LOOT_TOP + row * (lootCellSize() + lootCellGap());
    }

    private int[] gridCellAt(double mouseX, double mouseY) {
        double x = toDesignX(mouseX) - GRID_LEFT;
        double y = toDesignY(mouseY) - GRID_TOP;
        int gridWidth = GRID_COLUMNS * (GRID_CELL + GRID_GAP) - GRID_GAP;
        int gridHeight = GRID_ROWS * (GRID_CELL + GRID_GAP) - GRID_GAP;
        if (x < 0 || y < 0 || x >= gridWidth || y >= gridHeight) {
            return null;
        }
        int column = (int) (x / (GRID_CELL + GRID_GAP));
        int row = (int) (y / (GRID_CELL + GRID_GAP));
        if (column < 0 || column >= GRID_COLUMNS || row < 0 || row >= GRID_ROWS) {
            return null;
        }
        // Gaps are part of their preceding cell's hit target. This makes the
        // full backpack surface droppable instead of creating thin dead zones.
        return new int[]{column, row};
    }

    private boolean canPlaceOrSwap(int x, int y, int movingMenuSlot) {
        ItemStack movingStack = stackAt(movingMenuSlot);
        if (movingStack.isEmpty()) {
            return false;
        }
        InventoryItemSize movingSize = InventoryItemSize.resolve(movingStack);
        if (x < 0 || y < 0 || x + movingSize.width() > GRID_COLUMNS
                || y + movingSize.height() > GRID_ROWS) {
            return false;
        }

        GridEntry collision = null;
        for (GridEntry entry : entries) {
            if (entry.menuSlot() == movingMenuSlot) {
                continue;
            }
            if (x < entry.x() + entry.width() && x + movingSize.width() > entry.x()
                    && y < entry.y() + entry.height() && y + movingSize.height() > entry.y()) {
                if (collision != null) {
                    return false;
                }
                collision = entry;
            }
        }
        if (collision == null) {
            return true;
        }

        GridEntry source = entryForSlot(movingMenuSlot);
        if (source == null || source.x() + collision.width() > GRID_COLUMNS
                || source.y() + collision.height() > GRID_ROWS) {
            return false;
        }
        for (GridEntry entry : entries) {
            if (entry.menuSlot() == movingMenuSlot || entry.menuSlot() == collision.menuSlot()) {
                continue;
            }
            if (source.x() < entry.x() + entry.width()
                    && source.x() + collision.width() > entry.x()
                    && source.y() < entry.y() + entry.height()
                    && source.y() + collision.height() > entry.y()) {
                return false;
            }
        }
        return true;
    }

    private GridEntry entryForSlot(int menuSlot) {
        for (GridEntry entry : entries) {
            if (entry.menuSlot() == menuSlot) {
                return entry;
            }
        }
        return null;
    }

    private boolean isPlacementAvailable(int x, int y, ItemStack stack, int ignoredMenuSlot) {
        InventoryItemSize size = InventoryItemSize.resolve(stack);
        if (x < 0 || y < 0 || x + size.width() > GRID_COLUMNS || y + size.height() > GRID_ROWS) {
            return false;
        }
        for (GridEntry entry : entries) {
            if (entry.menuSlot() == ignoredMenuSlot) {
                continue;
            }
            if (x < entry.x() + entry.width() && x + size.width() > entry.x()
                    && y < entry.y() + entry.height() && y + size.height() > entry.y()) {
                return false;
            }
        }
        return true;
    }

    private ItemStack stackAt(int menuSlot) {
        if (menuSlot < 0 || menuSlot >= menu.slots.size()) {
            return ItemStack.EMPTY;
        }
        return menu.getSlot(menuSlot).getItem();
    }

    private ItemStack displayedWeaponAt(int menuSlot) {
        ItemStack stored = stackAt(menuSlot);
        if (!stored.isEmpty()) {
            return stored;
        }
        int loadoutSlot = menuSlot - ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT;
        if (loadoutSlot < 0 || loadoutSlot >= ProjectYWeaponLoadout.SLOT_COUNT
                || menu.getWeaponLoadout().getActiveSlot() != loadoutSlot) {
            return ItemStack.EMPTY;
        }
        int activeInventorySlot = menu.getWeaponLoadout().getActiveInventorySlot();
        ItemStack active = stackAt(activeInventorySlot);
        return ProjectYWeaponLoadout.isTaCZWeapon(active) ? active : ItemStack.EMPTY;
    }

    private int occupiedCellCount() {
        int count = 0;
        for (GridEntry entry : entries) {
            count += entry.width() * entry.height();
        }
        return count;
    }

    private int cellLeft(int column) {
        return GRID_LEFT + column * (GRID_CELL + GRID_GAP);
    }

    private int cellTop(int row) {
        return GRID_TOP + row * (GRID_CELL + GRID_GAP);
    }

    private boolean isInside(double mouseX, double mouseY, int left, int top, int right, int bottom) {
        double x = toDesignX(mouseX);
        double y = toDesignY(mouseY);
        return x >= left && x < right && y >= top && y < bottom;
    }

    private double toDesignX(double mouseX) {
        return (mouseX - originX) / layoutScale;
    }

    private double toDesignY(double mouseY) {
        return (mouseY - originY) / layoutScale;
    }

    private void roundRect(ExtendedGuiGraphics modern, float left, float top, float right,
                           float bottom, int color, float radius) {
        modern.setColor(color);
        modern.fillRoundRect(left, top, right, bottom, radius);
    }

    private void drawText(GuiGraphics graphics, String text, int x, int y, int color) {
        graphics.drawString(font, Component.literal(text), x, y, color, true);
    }

    private String formatRoubles(int roubles) {
        return String.format(java.util.Locale.ROOT, "%,d", roubles).replace(',', ' ');
    }

    private record GridEntry(int menuSlot, ItemStack stack, int x, int y, int width, int height) {
    }
}
