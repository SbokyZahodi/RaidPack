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
    // The standalone backpack gets the largest cells the panel allows; next to
    // a loot container the panel narrows, so the cell shrinks to keep 10
    // columns inside the frame.
    private static final int GRID_CELL_NORMAL = 54;
    private static final int GRID_CELL_LOOT = 45;
    private static final int GRID_GAP = 6;
    private static final int GRID_TOP = 162;

    private static final int SHELL_LEFT = 24;
    private static final int SHELL_TOP = 22;
    private static final int SHELL_RIGHT = 936;
    private static final int SHELL_BOTTOM = 518;
    private static final int HEADER_LINE = SHELL_TOP + 52;
    private static final int FOOTER_LINE = SHELL_BOTTOM - 31;

    private static final int EQUIPMENT_LEFT = 40;
    private static final int EQUIPMENT_TOP = 92;
    private static final int EQUIPMENT_RIGHT = 270;
    private static final int EQUIPMENT_BOTTOM = 486;
    private static final int WEAPON_SLOT_HEIGHT = 64;
    private static final int PRIMARY_WEAPON_TOP = 128;
    private static final int SECONDARY_WEAPON_TOP = 204;
    private static final int ARMOR_CARD_LEFT = EQUIPMENT_LEFT + 18;
    private static final int ARMOR_CARD_TOP = EQUIPMENT_TOP + 46;
    private static final int ARMOR_CARD_SIZE = 66;

    // Loot mode replaces the equipment panel with a container panel of the
    // same frame height and gives the backpack panel the remaining width, so
    // both grids read as two halves of one screen.
    private static final int LOOT_PANEL_RIGHT = 356;
    private static final int LOOT_BACKPACK_PANEL_LEFT = 372;
    private static final int LOOT_TOP = 162;
    private static final int LOOT_GRID_BOTTOM = 440;
    private static final int LOOT_MAX_CELL = 54;
    private static final int LOOT_MIN_CELL = 24;
    private static final int LOOT_MIN_COLUMNS = 3;
    private static final int LOOT_MAX_COLUMNS = 9;
    private static final int LOOT_HINT_GAP = 16;

    private static final int GRID_PANEL_LEFT = 286;
    private static final int GRID_PANEL_TOP = 92;
    private static final int GRID_PANEL_RIGHT = 920;
    private static final int GRID_PANEL_BOTTOM = 486;

    private static final int COLOR_BACKDROP = 0xC00E1011;
    private static final int COLOR_SHELL = 0xF514181B;
    private static final int COLOR_SHELL_BORDER = 0xFF343C40;
    private static final int COLOR_SHELL_SHADOW = 0x66000000;
    private static final int COLOR_PANEL = 0xF2191F23;
    private static final int COLOR_PANEL_BORDER = 0xFF2B3337;
    private static final int COLOR_LINE = 0xFF2C3438;
    private static final int COLOR_CELL = 0xFF262E32;
    private static final int COLOR_CELL_BORDER = 0xFF11171A;
    private static final int COLOR_CELL_HOVER = 0xFF36433F;
    private static final int COLOR_ITEM_CARD = 0xFF2F3A3E;
    private static final int COLOR_CHIP = 0xFF232B2F;
    private static final int COLOR_TEXT = 0xFFF2EFE6;
    private static final int COLOR_MUTED = 0xFFADB7B1;
    private static final int COLOR_DIM = 0xFF7A857F;
    private static final int COLOR_ACCENT = 0xFFFFB347;
    private static final int COLOR_ACCENT_SOFT = 0xFF8E6B3D;
    private static final int COLOR_ACCENT_GLOW = 0x553D3020;
    private static final int COLOR_DANGER = 0xFFC96B5D;
    private static final int CONTEXT_MENU_WIDTH = 160;
    private static final int CONTEXT_MENU_HEIGHT = 68;
    private static final int CONTEXT_ACTION_TOP = 28;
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
            drawHeader(graphics, modern);
            if (menu.hasLootContainer()) {
                drawLootContainer(graphics, modern, mouseX, mouseY);
            } else {
                drawEquipment(graphics, modern, mouseX, mouseY);
            }
            drawInventoryGrid(graphics, modern, mouseX, mouseY);
            drawFooter(graphics, modern);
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

        int[] closeButton = closeButtonRect();
        if (isInside(mouseX, mouseY, closeButton[0], closeButton[1], closeButton[2], closeButton[3])) {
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
        modern.setColor(COLOR_SHELL_SHADOW);
        modern.fillRoundRect(SHELL_LEFT - 4, SHELL_TOP + 2, SHELL_RIGHT + 4,
                SHELL_BOTTOM + 6, 12.0F);
        modern.setColor(COLOR_SHELL_BORDER);
        modern.fillRoundRect(SHELL_LEFT - 1, SHELL_TOP - 1, SHELL_RIGHT + 1,
                SHELL_BOTTOM + 1, 11.0F);
        roundRect(modern, SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM, COLOR_SHELL, 10.0F);

        graphics.fill(SHELL_LEFT + 18, HEADER_LINE, SHELL_RIGHT - 18, HEADER_LINE + 1, COLOR_LINE);
        graphics.fill(SHELL_LEFT + 18, HEADER_LINE, SHELL_LEFT + 158, HEADER_LINE + 1, COLOR_ACCENT_SOFT);
        graphics.fill(SHELL_LEFT + 18, FOOTER_LINE, SHELL_RIGHT - 18, FOOTER_LINE + 1, COLOR_LINE);
        graphics.fill(SHELL_LEFT + 18, FOOTER_LINE, SHELL_LEFT + 66, FOOTER_LINE + 1, COLOR_ACCENT_GLOW);
    }

    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        graphics.fill(SHELL_LEFT + 18, SHELL_TOP + 15, SHELL_LEFT + 21, SHELL_TOP + 34, COLOR_ACCENT);
        drawText(graphics, "ИНВЕНТАРЬ", SHELL_LEFT + 28, SHELL_TOP + 19, COLOR_TEXT);

        String money = formatRoubles(menu.getRoubles()) + " ₽";
        int moneyRight = closeButtonRect()[0] - 28;
        int moneyX = moneyRight - font.width(money);
        drawText(graphics, "СЧЁТ", moneyRight - font.width("СЧЁТ"), SHELL_TOP + 12, COLOR_MUTED);
        drawText(graphics, money, moneyX, SHELL_TOP + 26, COLOR_ACCENT);

        drawKeyChip(graphics, modern, "E", "ЗАКРЫТЬ",
                SHELL_RIGHT - 14 - closeButtonWidth(), SHELL_TOP + 15);
    }

    private void drawEquipment(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        drawPanel(modern, EQUIPMENT_LEFT, EQUIPMENT_TOP, EQUIPMENT_RIGHT, EQUIPMENT_BOTTOM);
        drawPanelHeader(graphics, EQUIPMENT_LEFT, EQUIPMENT_RIGHT, EQUIPMENT_TOP, "ЭКИПИРОВКА");
        drawArmorCard(graphics, modern, mouseX, mouseY);

        drawWeaponLoadoutSlot(graphics, modern, ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT, 0,
                "ОСНОВНОЕ ОРУЖИЕ", weaponCardRect(0), mouseX, mouseY);
        drawWeaponLoadoutSlot(graphics, modern, ProjectYInventoryMenu.SECONDARY_WEAPON_SLOT, 1,
                "ВТОРОСТЕПЕННОЕ", weaponCardRect(1), mouseX, mouseY);

        drawText(graphics, "КОЛЕСО — СМЕНА ОРУЖИЯ", EQUIPMENT_LEFT + 18,
                EQUIPMENT_BOTTOM - 24, COLOR_DIM);
    }

    private void drawArmorCard(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int left = ARMOR_CARD_LEFT;
        int top = ARMOR_CARD_TOP;
        int right = left + ARMOR_CARD_SIZE;
        int bottom = top + ARMOR_CARD_SIZE;
        boolean hovered = isInside(mouseX, mouseY, left, top, right, bottom);

        roundRect(modern, left - 1, top - 1, right + 1, bottom + 1,
                hovered ? COLOR_ACCENT_SOFT : COLOR_CELL_BORDER, 6.0F);
        roundRect(modern, left, top, right, bottom, hovered ? COLOR_CELL_HOVER : COLOR_CELL, 5.0F);
        graphics.fill(left, top, right, top + 2, hovered ? COLOR_ACCENT : COLOR_ACCENT_GLOW);

        ItemStack stack = stackAt(ProjectYInventoryMenu.ARMOR_SLOT);
        if (stack.isEmpty()) {
            drawEquipmentGlyph(graphics, left + ARMOR_CARD_SIZE / 2,
                    top + ARMOR_CARD_SIZE / 2 + 4, EquipmentSlot.CHEST,
                    hovered ? COLOR_ACCENT : COLOR_DIM);
        } else {
            graphics.renderItem(stack, left + (ARMOR_CARD_SIZE - 16) / 2,
                    top + (ARMOR_CARD_SIZE - 16) / 2 + 2);
            graphics.renderItemDecorations(font, stack,
                    left + (ARMOR_CARD_SIZE - 16) / 2, top + (ARMOR_CARD_SIZE - 16) / 2 + 2);
        }

        drawText(graphics, "БРОНЯ", right + 16, top + 8, COLOR_MUTED);
        String status = stack.isEmpty() ? "ПУСТО"
                : truncate(stack.getHoverName().getString(), 18);
        drawText(graphics, status, right + 16, top + 23, stack.isEmpty() ? COLOR_DIM : COLOR_TEXT);
    }

    private void drawWeaponLoadoutSlot(GuiGraphics graphics, ExtendedGuiGraphics modern, int menuSlot,
                                       int loadoutIndex, String label, int[] rect,
                                       int mouseX, int mouseY) {
        boolean hovered = isInsideRect(mouseX, mouseY, rect);
        boolean active = menu.getWeaponLoadout().getActiveSlot() == loadoutIndex;

        roundRect(modern, rect[0] - 1, rect[1] - 1, rect[2] + 1, rect[3] + 1,
                active ? COLOR_ACCENT_SOFT : COLOR_CELL_BORDER, 6.0F);
        roundRect(modern, rect[0], rect[1], rect[2], rect[3],
                hovered ? COLOR_CELL_HOVER : COLOR_CELL, 5.0F);
        if (active) {
            graphics.fill(rect[0], rect[1], rect[0] + 2, rect[3], COLOR_ACCENT);
        }

        int badgeX = rect[0] + 12;
        int badgeY = rect[1] + 10;
        String badge = String.valueOf(loadoutIndex + 1);
        roundRect(modern, badgeX, badgeY, badgeX + 16, badgeY + 16,
                active ? COLOR_ACCENT_SOFT : COLOR_CHIP, 3.0F);
        drawText(graphics, badge, badgeX + (16 - font.width(badge)) / 2, badgeY + 4,
                active ? COLOR_ACCENT : COLOR_MUTED);
        drawText(graphics, label, badgeX + 24, badgeY + 4, COLOR_MUTED);

        graphics.fill(rect[0] + 12, rect[1] + 33, rect[2] - 12, rect[1] + 34, COLOR_LINE);

        ItemStack stack = displayedWeaponAt(menuSlot);
        int centerX = (rect[0] + rect[2]) / 2;
        int centerY = rect[1] + 48;
        if (stack.isEmpty()) {
            drawEmptyWeaponSlot(graphics, centerX, centerY, hovered ? COLOR_ACCENT : COLOR_DIM);
        } else {
            renderModelItem(graphics, stack, centerX, centerY, 96, 28);
        }
    }

    private void drawLootContainer(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   int mouseX, int mouseY) {
        int slotCount = menu.getLootSlotCount();
        int columns = lootColumns();
        drawPanel(modern, EQUIPMENT_LEFT, EQUIPMENT_TOP, LOOT_PANEL_RIGHT, EQUIPMENT_BOTTOM);
        drawText(graphics, "КОНТЕЙНЕР", EQUIPMENT_LEFT + 16, EQUIPMENT_TOP + 13, COLOR_TEXT);
        String subtitle = menu.getLootTitle().getString();
        if (subtitle.length() > 26) {
            subtitle = subtitle.substring(0, 25) + "…";
        }
        drawText(graphics, subtitle, EQUIPMENT_LEFT + 16, EQUIPMENT_TOP + 27, COLOR_ACCENT);
        graphics.fill(EQUIPMENT_LEFT + 16, EQUIPMENT_TOP + 42, LOOT_PANEL_RIGHT - 16,
                EQUIPMENT_TOP + 43, COLOR_LINE);
        graphics.fill(EQUIPMENT_LEFT + 16, EQUIPMENT_TOP + 42, EQUIPMENT_LEFT + 96,
                EQUIPMENT_TOP + 43, COLOR_ACCENT_SOFT);

        if (slotCount <= 0) {
            drawText(graphics, "ПУСТО", lootGridLeft(), LOOT_TOP + 8, COLOR_DIM);
        }
        for (int slot = 0; slot < slotCount; slot++) {
            int column = slot % columns;
            int row = slot / columns;
            int left = lootCellLeft(column);
            int top = lootCellTop(row);
            int size = lootCellSize();
            boolean hovered = isInside(mouseX, mouseY, left, top, left + size, top + size);
            // Same visual language as the backpack grid: a bordered cell for
            // an empty slot, a raised card with an accent stripe for loot.
            roundRect(modern, left, top, left + size, top + size, COLOR_CELL_BORDER, 5.0F);
            roundRect(modern, left + 1, top + 1, left + size - 1, top + size - 1,
                    hovered ? COLOR_CELL_HOVER : COLOR_CELL, 4.0F);
            ItemStack stack = stackAt(menu.getLootSlotStart() + slot);
            if (!stack.isEmpty()) {
                roundRect(modern, left + 2, top + 4, left + size - 2, top + size,
                        COLOR_SHELL_SHADOW, 4.0F);
                roundRect(modern, left + 2, top + 2, left + size - 2, top + size - 2,
                        hovered ? 0xFF4A3A22 : COLOR_ITEM_CARD, 4.0F);
                graphics.fill(left + 2, top + 2, left + size - 2, top + 4,
                        hovered ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
                int iconX = left + (size - 16) / 2;
                int iconY = top + (size - 16) / 2 + 1;
                graphics.renderItem(stack, iconX, iconY);
                graphics.renderItemDecorations(font, stack, iconX, iconY);
            }
        }

        int hintsTop = lootGridBottom() + LOOT_HINT_GAP;
        int hintX = drawKeyChip(graphics, modern, "ЛКМ", "ВЗЯТЬ",
                EQUIPMENT_LEFT + 16, hintsTop);
        drawKeyChip(graphics, modern, "SHIFT+ЛКМ", "ЗАБРАТЬ", hintX + 14, hintsTop);
        drawText(graphics, "Перенесите добычу в рюкзак перед выходом",
                EQUIPMENT_LEFT + 16, hintsTop + 17, COLOR_DIM);
    }

    private void drawInventoryGrid(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int panelLeft = backpackPanelLeft();
        int cell = gridCellSize();
        drawPanel(modern, panelLeft, GRID_PANEL_TOP, GRID_PANEL_RIGHT, GRID_PANEL_BOTTOM);
        drawPanelHeader(graphics, panelLeft, GRID_PANEL_RIGHT, GRID_PANEL_TOP, "РЮКЗАК");

        int occupied = occupiedCellCount();
        int total = GRID_COLUMNS * GRID_ROWS;
        String counter = occupied + " / " + total + " КЛЕТОК";
        int counterX = GRID_PANEL_RIGHT - 16 - font.width(counter);
        drawText(graphics, counter, counterX, GRID_PANEL_TOP + 13, COLOR_MUTED);
        int barWidth = 130;
        int barRight = GRID_PANEL_RIGHT - 16;
        graphics.fill(barRight - barWidth, GRID_PANEL_TOP + 26, barRight,
                GRID_PANEL_TOP + 29, COLOR_CHIP);
        int fill = Math.max(1, (int) ((long) barWidth * occupied / total));
        graphics.fill(barRight - barWidth, GRID_PANEL_TOP + 26, barRight - barWidth + fill,
                GRID_PANEL_TOP + 29, occupied == total ? COLOR_DANGER : COLOR_ACCENT_SOFT);

        int stride = cell + GRID_GAP;
        for (int row = 0; row < GRID_ROWS; row++) {
            for (int column = 0; column < GRID_COLUMNS; column++) {
                int x = cellLeft(column);
                int y = cellTop(row);
                boolean hoveredCell = entryAt(mouseX, mouseY) == null
                        && isInside(mouseX, mouseY, x, y, x + cell, y + cell);
                roundRect(modern, x, y, x + cell, y + cell, COLOR_CELL_BORDER, 5.0F);
                roundRect(modern, x + 1, y + 1, x + cell - 1, y + cell - 1,
                        hoveredCell ? COLOR_CELL_HOVER : COLOR_CELL, 4.0F);
                if (hoveredCell) {
                    roundRect(modern, x + 1, y + 1, x + cell - 1, y + cell - 1,
                            0x1EFFB347, 4.0F);
                }
            }
        }

        if (entries.isEmpty()) {
            String empty = "РЮКЗАК ПУСТ";
            drawText(graphics, empty, gridLeft() + (gridWidth() - font.width(empty)) / 2,
                    GRID_TOP + (GRID_ROWS * stride - GRID_GAP) / 2 - 4, COLOR_DIM);
        }

        for (GridEntry entry : entries) {
            int left = cellLeft(entry.x());
            int top = cellTop(entry.y());
            int right = cellLeft(entry.x() + entry.width() - 1) + cell;
            int bottom = cellTop(entry.y() + entry.height() - 1) + cell;
            boolean hovered = entryAt(mouseX, mouseY) == entry;
            boolean held = entry.menuSlot() == heldMenuSlot;
            roundRect(modern, left + 2, top + 4, right - 2, bottom, COLOR_SHELL_SHADOW, 4.0F);
            roundRect(modern, left + 2, top + 2, right - 2, bottom - 2,
                    held ? 0xFF4A3A22 : hovered ? 0xFF42382A : COLOR_ITEM_CARD, 4.0F);
            graphics.fill(left + 2, top + 2, right - 2, top + 4,
                    held || hovered ? COLOR_ACCENT : COLOR_ACCENT_SOFT);

            int iconX = left + (right - left) / 2;
            int iconY = top + (bottom - top) / 2;
            if (entry.width() > 1 || entry.height() > 1) {
                renderModelItem(graphics, entry.stack(), iconX, iconY,
                        right - left - 14, bottom - top - 14);
            } else {
                graphics.renderItem(entry.stack(), iconX - 8, iconY - 8);
                graphics.renderItemDecorations(font, entry.stack(), iconX - 8, iconY - 8);
            }
        }

        drawHeldPlacementPreview(graphics, mouseX, mouseY);

        if (menu.hasLootContainer()) {
            int hintX = drawKeyChip(graphics, modern, "ЛКМ", "ВЗЯТЬ / ПЕРЕМЕСТИТЬ",
                    gridLeft(), gridBottom() + LOOT_HINT_GAP);
            drawKeyChip(graphics, modern, "ПКМ", "МЕНЮ / ОТМЕНА", hintX + 14,
                    gridBottom() + LOOT_HINT_GAP);
        }
    }

    private void drawFooter(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        int y = SHELL_BOTTOM - 25;
        int x = SHELL_LEFT + 22;
        x = drawKeyChip(graphics, modern, "E", "ЗАКРЫТЬ", x, y) + 22;
        x = drawKeyChip(graphics, modern, "ЛКМ", "ВЗЯТЬ / ПЕРЕМЕСТИТЬ", x, y) + 22;
        x = drawKeyChip(graphics, modern, "ПКМ", "МЕНЮ / ОТМЕНА", x, y) + 22;
        drawKeyChip(graphics, modern, "1–2 / КОЛЕСО", "ОРУЖИЕ", x, y);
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
            modern.setColor(COLOR_ACCENT_SOFT);
            modern.fillRoundRect(contextMenuX - 1, contextMenuY - 1,
                    contextMenuX + CONTEXT_MENU_WIDTH + 1,
                    contextMenuY + CONTEXT_MENU_HEIGHT + 1, 7.0F);
            roundRect(modern, contextMenuX, contextMenuY,
                    contextMenuX + CONTEXT_MENU_WIDTH, contextMenuY + CONTEXT_MENU_HEIGHT,
                    0xF814191C, 6.0F);
            drawText(graphics, "ДЕЙСТВИЯ", contextMenuX + 10, contextMenuY + 9, COLOR_MUTED);
            graphics.fill(contextMenuX + 10, contextMenuY + 22,
                    contextMenuX + CONTEXT_MENU_WIDTH - 10, contextMenuY + 23, COLOR_LINE);

            boolean hovered = isInside(mouseX, mouseY,
                    contextMenuX + 5, contextMenuY + CONTEXT_ACTION_TOP,
                    contextMenuX + CONTEXT_MENU_WIDTH - 5, contextMenuY + CONTEXT_MENU_HEIGHT - 5);
            roundRect(modern, contextMenuX + 5, contextMenuY + CONTEXT_ACTION_TOP,
                    contextMenuX + CONTEXT_MENU_WIDTH - 5, contextMenuY + CONTEXT_MENU_HEIGHT - 5,
                    hovered ? 0xFF3A2C1C : 0xFF22282C, 3.0F);
            drawText(graphics, stack.getCount() > 1 ? "ВЫБРОСИТЬ СТАК" : "ВЫБРОСИТЬ",
                    contextMenuX + 14, contextMenuY + 39, hovered ? 0xFFFFC0B8 : COLOR_DANGER);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void renderFloatingStack(GuiGraphics graphics, int mouseX, int mouseY) {
        ItemStack floating = heldMenuSlot >= 0 ? stackAt(heldMenuSlot) : menu.getCarried();
        if (!floating.isEmpty()) {
            int x = Math.round((mouseX - originX) / layoutScale);
            int y = Math.round((mouseY - originY) / layoutScale);
            graphics.fill(x - 1, y + 1, x + 19, y + 20, COLOR_SHELL_SHADOW);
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
        int right = cellLeft(placement[0] + size.width() - 1) + gridCellSize();
        int bottom = cellTop(placement[1] + size.height() - 1) + gridCellSize();
        graphics.fill(left + 2, top + 2, right - 2, bottom - 2, valid ? 0x28FFB347 : 0x28B84B45);
        graphics.fill(left, top, right, top + 2, color);
        graphics.fill(left, bottom - 2, right, bottom, color);
        graphics.fill(left, top, left + 2, bottom, color);
        graphics.fill(right - 2, top, right, bottom, color);
    }

    private void drawPanel(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        modern.setColor(COLOR_PANEL_BORDER);
        modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, 8.0F);
        roundRect(modern, left, top, right, bottom, COLOR_PANEL, 7.0F);
    }

    private void drawPanelHeader(GuiGraphics graphics, int left, int right, int top, String title) {
        drawText(graphics, title, left + 16, top + 14, COLOR_TEXT);
        graphics.fill(left + 16, top + 33, right - 16, top + 34, COLOR_LINE);
        graphics.fill(left + 16, top + 33, left + 76, top + 34, COLOR_ACCENT_SOFT);
    }

    private int drawKeyChip(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            String key, String label, int x, int y) {
        int keyWidth = font.width(key);
        modern.setColor(COLOR_CELL_BORDER);
        modern.fillRoundRect(x - 6, y - 4, x + keyWidth + 6, y + 13, 4.0F);
        roundRect(modern, x - 5, y - 3, x + keyWidth + 5, y + 12, COLOR_CHIP, 3.0F);
        drawText(graphics, key, x, y, COLOR_ACCENT);
        int labelX = x + keyWidth + 11;
        drawText(graphics, label, labelX, y, COLOR_DIM);
        return labelX + font.width(label);
    }

    private int closeButtonWidth() {
        return font.width("E") + 10 + 6 + font.width("ЗАКРЫТЬ");
    }

    private int[] closeButtonRect() {
        int right = SHELL_RIGHT - 14;
        int top = SHELL_TOP + 15;
        return new int[]{right - closeButtonWidth() - 6, top - 4, right + 1, top + 13};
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
        graphics.fill(centerX - 15, centerY - 9, centerX + 15, centerY - 7, color);
        graphics.fill(centerX - 15, centerY + 7, centerX + 15, centerY + 9, color);
        graphics.fill(centerX - 15, centerY - 7, centerX - 13, centerY + 7, color);
        graphics.fill(centerX + 13, centerY - 7, centerX + 15, centerY + 7, color);
    }

    private String truncate(String text, int maxLength) {
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength - 1) + "…";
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
            int right = cellLeft(entry.x() + entry.width() - 1) + gridCellSize();
            int bottom = cellTop(entry.y() + entry.height() - 1) + gridCellSize();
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
        int stride = gridCellSize() + GRID_GAP;
        heldCellOffsetX = Math.max(0, Math.min(entry.width() - 1,
                (int) (localX / stride)));
        heldCellOffsetY = Math.max(0, Math.min(entry.height() - 1,
                (int) (localY / stride)));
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

    private int[] armorCardRect() {
        return new int[]{ARMOR_CARD_LEFT, ARMOR_CARD_TOP,
                ARMOR_CARD_LEFT + ARMOR_CARD_SIZE, ARMOR_CARD_TOP + ARMOR_CARD_SIZE};
    }

    private int[] weaponCardRect(int loadoutIndex) {
        int top = EQUIPMENT_TOP + (loadoutIndex == 0 ? PRIMARY_WEAPON_TOP : SECONDARY_WEAPON_TOP);
        return new int[]{EQUIPMENT_LEFT + 18, top, EQUIPMENT_LEFT + 212, top + WEAPON_SLOT_HEIGHT};
    }

    private boolean isInsideRect(double mouseX, double mouseY, int[] rect) {
        return isInside(mouseX, mouseY, rect[0], rect[1], rect[2], rect[3]);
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

        if (isInsideRect(mouseX, mouseY, armorCardRect())) {
            return ProjectYInventoryMenu.ARMOR_SLOT;
        }
        if (isInsideRect(mouseX, mouseY, weaponCardRect(0))) {
            return ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT;
        }
        if (isInsideRect(mouseX, mouseY, weaponCardRect(1))) {
            return ProjectYInventoryMenu.SECONDARY_WEAPON_SLOT;
        }
        return -1;
    }

    private ItemStack equipmentStackAt(double mouseX, double mouseY) {
        int slot = equipmentSlotAt(mouseX, mouseY);
        return slot < 0 ? ItemStack.EMPTY : stackAt(slot);
    }

    private int equipmentSlotAt(double mouseX, double mouseY) {
        if (isInsideRect(mouseX, mouseY, armorCardRect())) {
            return ProjectYInventoryMenu.ARMOR_SLOT;
        }
        if (isInsideRect(mouseX, mouseY, weaponCardRect(0))) {
            return ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT;
        }
        if (isInsideRect(mouseX, mouseY, weaponCardRect(1))) {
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
        int columns = lootColumns();
        for (int slot = 0; slot < menu.getLootSlotCount(); slot++) {
            int column = slot % columns;
            int row = slot / columns;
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

    private int lootColumns() {
        // Pick the column count that yields the largest possible cell inside
        // the fixed panel frame, so a 6-slot box, a 27-slot crate and a 54-slot
        // stash all fill the same panel without tiny or stretched cells.
        int bestColumns = LOOT_MIN_COLUMNS;
        int bestCell = 0;
        for (int columns = LOOT_MIN_COLUMNS; columns <= LOOT_MAX_COLUMNS; columns++) {
            int rows = lootRowsFor(columns);
            int cell = Math.min(
                    (lootPanelInnerWidth() - (columns - 1) * GRID_GAP) / columns,
                    (LOOT_GRID_BOTTOM - LOOT_TOP - (rows - 1) * GRID_GAP) / rows);
            cell = Math.min(cell, LOOT_MAX_CELL);
            if (cell > bestCell) {
                bestCell = cell;
                bestColumns = columns;
            }
        }
        return bestColumns;
    }

    private int lootRowsFor(int columns) {
        int slotCount = menu.getLootSlotCount();
        if (slotCount <= 0) {
            return 1;
        }
        return (slotCount + columns - 1) / columns;
    }

    private int lootRows() {
        return lootRowsFor(lootColumns());
    }

    private int lootPanelInnerWidth() {
        return LOOT_PANEL_RIGHT - EQUIPMENT_LEFT - 32;
    }

    private int lootCellSize() {
        int columns = lootColumns();
        int rows = lootRowsFor(columns);
        int cell = Math.min(
                (lootPanelInnerWidth() - (columns - 1) * GRID_GAP) / columns,
                (LOOT_GRID_BOTTOM - LOOT_TOP - (rows - 1) * GRID_GAP) / rows);
        return Math.max(LOOT_MIN_CELL, Math.min(LOOT_MAX_CELL, cell));
    }

    private int lootGridWidth() {
        int columns = lootColumns();
        return columns * lootCellSize() + (columns - 1) * GRID_GAP;
    }

    private int lootGridLeft() {
        return EQUIPMENT_LEFT + 16 + (lootPanelInnerWidth() - lootGridWidth()) / 2;
    }

    private int lootGridBottom() {
        if (menu.getLootSlotCount() <= 0) {
            return LOOT_TOP + lootCellSize();
        }
        int rows = lootRows();
        return LOOT_TOP + rows * lootCellSize() + (rows - 1) * GRID_GAP;
    }

    private int lootCellLeft(int column) {
        return lootGridLeft() + column * (lootCellSize() + GRID_GAP);
    }

    private int lootCellTop(int row) {
        return LOOT_TOP + row * (lootCellSize() + GRID_GAP);
    }

    private int backpackPanelLeft() {
        return menu.hasLootContainer() ? LOOT_BACKPACK_PANEL_LEFT : GRID_PANEL_LEFT;
    }

    private int gridCellSize() {
        return menu.hasLootContainer() ? GRID_CELL_LOOT : GRID_CELL_NORMAL;
    }

    private int gridWidth() {
        return GRID_COLUMNS * (gridCellSize() + GRID_GAP) - GRID_GAP;
    }

    private int gridLeft() {
        return backpackPanelLeft() + ((GRID_PANEL_RIGHT - backpackPanelLeft()) - gridWidth()) / 2;
    }

    private int gridBottom() {
        return GRID_TOP + GRID_ROWS * (gridCellSize() + GRID_GAP) - GRID_GAP;
    }

    private int[] gridCellAt(double mouseX, double mouseY) {
        double x = toDesignX(mouseX) - gridLeft();
        double y = toDesignY(mouseY) - GRID_TOP;
        int stride = gridCellSize() + GRID_GAP;
        int gridWidth = GRID_COLUMNS * stride - GRID_GAP;
        int gridHeight = GRID_ROWS * stride - GRID_GAP;
        if (x < 0 || y < 0 || x >= gridWidth || y >= gridHeight) {
            return null;
        }
        int column = (int) (x / stride);
        int row = (int) (y / stride);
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
        return gridLeft() + column * (gridCellSize() + GRID_GAP);
    }

    private int cellTop(int row) {
        return GRID_TOP + row * (gridCellSize() + GRID_GAP);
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
