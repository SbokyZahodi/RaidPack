package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.armor.ArmorStats;
import com.example.examplemod.inventory.InventoryItemSize;
import com.example.examplemod.inventory.ProjectYInventoryLayout;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.DrawWeaponPacket;
import com.example.examplemod.network.DropInventoryItemPacket;
import com.example.examplemod.network.EquipInventoryItemPacket;
import com.example.examplemod.network.SetInventoryGridPositionPacket;
import com.example.examplemod.network.SortInventoryPacket;
import com.example.examplemod.network.TransferInventoryItemPacket;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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
    // The active-slot row: seven quick slots under the two weapon cards.
    // Seven cells of QUICK_SLOT_SIZE plus gaps span exactly the panel width
    // used by the weapon cards above.
    private static final int QUICK_SLOT_SIZE = 26;
    private static final int QUICK_SLOT_GAP = 2;
    private static final int QUICK_SLOT_TOP = 386;
    private static final int QUICK_SLOT_LABEL_TOP = 366;

    // Equipment header tabs: "СНАРЯЖЕНИЕ" shows the loadout cards, "СТАТЫ"
    // swaps the panel body for the worn armor protection readout. The chips
    // sit in the header row, right-aligned above the divider line.
    private static final String TAB_GEAR_LABEL = "СНАРЯЖЕНИЕ";
    private static final String TAB_STATS_LABEL = "СТАТЫ";
    private static final int EQUIPMENT_TAB_TOP = EQUIPMENT_TOP + 10;
    private static final int EQUIPMENT_TAB_HEIGHT = 15;
    private static final int EQUIPMENT_TAB_GAP = 6;
    private static final int EQUIPMENT_TAB_PAD = 6;
    private static final int EQUIPMENT_TAB_ICON_SIZE = 12;
    private static final int EQUIPMENT_TAB_ICON_GAP = 3;

    // Stats readout: generated transparent UI icons for the physical rows,
    // plus the HUD contamination textures (32x32, tinted per channel).
    private static final ResourceLocation ICON_STAT_OVERVIEW =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/stats/stats.png");
    private static final ResourceLocation ICON_STAT_MUTANT =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/stats/mutant.png");
    private static final ResourceLocation ICON_STAT_MUTANT_RESISTANCE =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/stats/mutant_resistance.png");
    private static final ResourceLocation ICON_STAT_BULLET_RESISTANCE =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/stats/bullet_resistance.png");
    private static final ResourceLocation ICON_STAT_BIO =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/infection/bio.png");
    private static final ResourceLocation ICON_STAT_THERMAL =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/infection/thermal.png");
    private static final ResourceLocation ICON_STAT_RADIATION =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/infection/radiation.png");
    private static final ResourceLocation ICON_STAT_PSI =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/infection/psi.png");
    private static final ResourceLocation ICON_EMPTY_PRIMARY =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/inventory/primary_weapon.png");
    private static final ResourceLocation ICON_EMPTY_SECONDARY =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/inventory/secondary_weapon.png");
    private static final ResourceLocation ICON_EMPTY_ARMOR =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/inventory/armor.png");
    private static final int ICON_EMPTY_PRIMARY_WIDTH = 768;
    private static final int ICON_EMPTY_PRIMARY_HEIGHT = 256;
    private static final int ICON_EMPTY_SECONDARY_WIDTH = 512;
    private static final int ICON_EMPTY_SECONDARY_HEIGHT = 341;
    private static final int ICON_EMPTY_ARMOR_WIDTH = 512;
    private static final int ICON_EMPTY_ARMOR_HEIGHT = 512;
    private static final int COLOR_STAT_BULLET = 0xFFFF7A5E;
    private static final int COLOR_STAT_MUTANT = 0xFFE3B341;
    private static final int COLOR_STAT_BIO = 0xFF65C178;
    private static final int COLOR_STAT_THERMAL = 0xFFFF7A45;
    private static final int COLOR_STAT_RADIATION = 0xFFD89F3F;
    private static final int COLOR_STAT_PSI = 0xFFB388FF;
    private static final int ARMOR_STAT_ROW_HEIGHT = 30;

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

    // Searching a container runs a short client-side sequence before the
    // loot becomes usable: a scanning phase (with rustling audio), then the
    // found stacks pop in one by one. Items are already synced by the menu;
    // the screen simply hides and re-reveals them.
    private enum LootSearchPhase { SEARCHING, REVEALING, DONE }
    private static final int LOOT_SEARCH_MIN_TICKS = 34;
    private static final int LOOT_SEARCH_EXTRA_TICKS = 10;
    private static final int LOOT_SEARCH_SOUND_SPREAD = 4;
    private static final int LOOT_POP_TICKS = 6;

    private LootSearchPhase lootSearchPhase = LootSearchPhase.DONE;
    private boolean lootSearchStarted;
    private int lootScreenTicks;
    private int lootSearchTicks;
    private int lootSearchDuration;
    private int lootSearchSoundsLeft;
    private int lootSearchNextSoundTick;
    private final List<Integer> lootRevealQueue = new ArrayList<>();
    private int lootRevealCountdown;
    private int lootRevealInterval = 2;
    private final Map<Integer, Integer> lootRevealTick = new HashMap<>();
    private final Set<Integer> lootDetectedSlots = new HashSet<>();
    private int lootScanCursor;
    private float animPartialTick;

    private static final int GRID_PANEL_LEFT = 286;
    private static final int GRID_PANEL_TOP = 92;
    private static final int GRID_PANEL_RIGHT = 920;
    private static final int GRID_PANEL_BOTTOM = 486;

    // Muted charcoal keeps the world readable through the overlay while the
    // warm amber is reserved for focus, selection and the frame dividers.
    // GLASS: dark stalker glass — translucent bodies from GlassTheme, text
    // and accents stay opaque for readability.
    private static final int COLOR_BACKDROP = GlassTheme.BACKDROP;
    private static final int COLOR_SHELL = GlassTheme.SHELL;
    private static final int COLOR_SHELL_BORDER = GlassTheme.SHELL_BORDER;
    private static final int COLOR_SHELL_SHADOW = GlassTheme.SHELL_SHADOW;
    private static final int COLOR_PANEL = GlassTheme.PANEL;
    private static final int COLOR_PANEL_BORDER = GlassTheme.PANEL_BORDER;
    private static final int COLOR_LINE = GlassTheme.LINE;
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
    private static final int COLOR_DANGER = GlassTheme.DANGER;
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
    /** Click target of the "E — ЗАКРЫТЬ" chip inside the backpack panel. */
    private int[] closeChipRect;
    private double lastMouseX;
    private double lastMouseY;
    /** Equipment panel tab: false shows the loadout cards, true the armor stats. */
    private boolean equipmentStatsTab;
    /** Suppresses the backpack close animation when switching to the vanilla inventory screen. */
    private boolean skipBackpackCloseAnimation;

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
        if (menu.hasLootContainer() && !lootSearchStarted) {
            lootSearchStarted = true;
            // Containers this player already searched open with their
            // contents visible right away.
            if (!menu.isLootAlreadySearched()) {
                startLootSearch();
            }
        }
    }

    @Override
    public void containerTick() {
        super.containerTick();
        lootScreenTicks++;
        if (!menu.hasLootContainer()) {
            return;
        }
        switch (lootSearchPhase) {
            case SEARCHING -> {
                lootSearchTicks++;
                if (lootSearchSoundsLeft > 0 && lootSearchTicks >= lootSearchNextSoundTick) {
                    lootSearchSoundsLeft--;
                    RandomSource random = RandomSource.create();
                    playUiSound(ExampleMod.LOOT_SEARCH.get(),
                            0.92F + random.nextFloat() * 0.16F, 0.9F);
                    lootSearchNextSoundTick =
                            lootSearchDuration * (LOOT_SEARCH_SOUND_SPREAD - lootSearchSoundsLeft)
                                    / LOOT_SEARCH_SOUND_SPREAD;
                }
                advanceLootScan();
                if (lootSearchTicks >= lootSearchDuration) {
                    beginLootReveal();
                }
            }
            case REVEALING -> {
                lootRevealCountdown--;
                if (lootRevealCountdown <= 0 && !lootRevealQueue.isEmpty()) {
                    int slot = lootRevealQueue.remove(0);
                    lootRevealTick.put(slot, lootScreenTicks);
                    RandomSource random = RandomSource.create();
                    playUiSound(ExampleMod.LOOT_FOUND.get(),
                            0.9F + random.nextFloat() * 0.2F, 0.7F);
                    lootRevealCountdown = lootRevealInterval;
                }
                if (lootRevealQueue.isEmpty()) {
                    lootSearchPhase = LootSearchPhase.DONE;
                }
            }
            case DONE -> {
            }
        }
    }

    private void startLootSearch() {
        lootSearchPhase = LootSearchPhase.SEARCHING;
        lootSearchTicks = 0;
        lootRevealQueue.clear();
        lootRevealTick.clear();
        lootDetectedSlots.clear();
        lootScanCursor = 0;
        RandomSource random = minecraft.level != null
                ? minecraft.level.random : RandomSource.create();
        lootSearchDuration = LOOT_SEARCH_MIN_TICKS
                + random.nextInt(LOOT_SEARCH_EXTRA_TICKS + 1);
        lootSearchSoundsLeft = LOOT_SEARCH_SOUND_SPREAD - 1;
        lootSearchNextSoundTick = lootSearchDuration / LOOT_SEARCH_SOUND_SPREAD;
        playUiSound(ExampleMod.LOOT_SEARCH.get(), 1.0F, 1.0F);
    }

    /**
     * The scan walks the cells front to back over the whole search. Cells
     * holding loot are flagged as detected — they stay softly lit for the
     * rest of the inspection and their stacks only appear after it ends.
     */
    private void advanceLootScan() {
        int slotCount = menu.getLootSlotCount();
        if (slotCount <= 0) {
            return;
        }
        int visited = Math.min(slotCount - 1,
                (int) ((long) lootSearchTicks * slotCount / lootSearchDuration));
        boolean detectedThisTick = false;
        for (; lootScanCursor <= visited; lootScanCursor++) {
            if (!stackAt(menu.getLootSlotStart() + lootScanCursor).isEmpty()) {
                lootDetectedSlots.add(lootScanCursor);
                if (!detectedThisTick) {
                    detectedThisTick = true;
                    RandomSource random = RandomSource.create();
                    playUiSound(ExampleMod.LOOT_FOUND.get(),
                            1.45F + random.nextFloat() * 0.15F, 0.45F);
                }
            }
        }
    }

    private void beginLootReveal() {
        lootSearchPhase = LootSearchPhase.REVEALING;
        lootRevealQueue.clear();
        for (int slot = 0; slot < menu.getLootSlotCount(); slot++) {
            if (!stackAt(menu.getLootSlotStart() + slot).isEmpty()) {
                lootRevealQueue.add(slot);
            }
        }
        lootRevealInterval = lootRevealQueue.size() > 24 ? 1 : 2;
        lootRevealCountdown = 4;
    }

    private void playUiSound(SoundEvent event, float pitch, float volume) {
        if (minecraft != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
        }
    }

    /** Loot cells stay inert until the search sequence reveals them. */
    private boolean lootSlotRevealed(int slot) {
        return lootSearchPhase == LootSearchPhase.DONE
                || lootRevealTick.containsKey(slot);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        // The full background is drawn in render() because this screen uses a
        // responsive design-space transform instead of AbstractContainerScreen's
        // fixed vanilla image rectangle.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        animPartialTick = partialTick;
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        updateLayout();
        entries = buildEntries();

        GlassTheme.drawBackdrop(graphics, width, height);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            if (menu.hasLootContainer()) {
                drawLootContainer(graphics, modern, mouseX, mouseY);
            } else {
                drawEquipment(graphics, modern, mouseX, mouseY);
            }
            drawInventoryGrid(graphics, modern, mouseX, mouseY);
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
            addArmorStatsTooltip(tooltipStack, tooltip);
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

        int[] closeButton = closeChipRect;
        if (closeButton != null && isInside(mouseX, mouseY, closeButton[0], closeButton[1], closeButton[2], closeButton[3])) {
            onClose();
            return true;
        }

        if (button == 0 && isInsideRect(mouseX, mouseY, sortButtonRect())) {
            requestSort();
            return true;
        }

        // Equipment header tabs (gear/stats switch). The equipment panel is
        // replaced by the loot container in loot mode, so the tabs are inert
        // there.
        if (button == 0 && !menu.hasLootContainer()) {
            if (isInsideRect(mouseX, mouseY, gearTabRect())) {
                equipmentStatsTab = false;
                playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 1.0F);
                return true;
            }
            if (isInsideRect(mouseX, mouseY, statsTabRect())) {
                equipmentStatsTab = true;
                playUiSound(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F, 1.0F);
                return true;
            }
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
            if (lootSearchPhase != LootSearchPhase.DONE) {
                return true;
            }
            ModNetworking.sendToServer(new TransferInventoryItemPacket(
                    heldMenuSlot, targetLootSlot));
            clearHeldItem();
            return true;
        }

        if (lootSearchPhase != LootSearchPhase.DONE && targetLootSlot >= 0) {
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

        // Shift+ЛКМ по предмету рюкзака мгновенно переносит стак в открытый
        // контейнер через серверный quickMoveStack (с мёрджем в занятые
        // слоты). Обычный ЛКМ без шифта продолжает брать предмет в руку.
        if (button == 0 && heldMenuSlot < 0 && hasShiftDown()
                && targetEntry != null && menu.hasLootContainer()
                && lootSearchPhase == LootSearchPhase.DONE) {
            if (minecraft.gameMode != null && minecraft.player != null) {
                minecraft.gameMode.handleInventoryMouseClick(
                        menu.containerId, targetEntry.menuSlot(), button,
                        ClickType.QUICK_MOVE, minecraft.player);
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
            int target = -1;
            // The wheel skips empty active slots, so it keeps flipping
            // between the two weapons while nothing else is equipped.
            for (int step = 1; step <= ProjectYWeaponLoadout.SLOT_COUNT; step++) {
                int candidate = active < 0
                        ? (direction > 0 ? step - 1 : ProjectYWeaponLoadout.SLOT_COUNT - step)
                        : Math.floorMod(active + direction * step, ProjectYWeaponLoadout.SLOT_COUNT);
                if (!displayedLoadoutItem(
                        ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT + candidate).isEmpty()) {
                    target = candidate;
                    break;
                }
            }
            if (target >= 0 && target != active) {
                ModNetworking.sendToServer(new DrawWeaponPacket(target));
            }
        }
        return true;
    }

    @Override
    public void onClose() {
        if (BackpackFirstPersonAnimator.ENABLED && !skipBackpackCloseAnimation) {
            BackpackFirstPersonAnimator.startClosing();
        }
        skipBackpackCloseAnimation = false;
        super.onClose();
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
        if (weaponSlot >= 0 && weaponSlot < ProjectYWeaponLoadout.SLOT_COUNT) {
            if (contextMenuSlot >= 0) {
                closeContextMenu();
                return true;
            }
            // With a backpack item in hand (or under the cursor) the number
            // keys put it into the matching active slot instead of drawing a
            // weapon: 1-2 are the weapon cards, 3-9 the quick slots.
            int source = heldMenuSlot;
            if (source < 0) {
                GridEntry hovered = entryAt(lastMouseX, lastMouseY);
                if (hovered != null) {
                    source = hovered.menuSlot();
                }
            }
            if (source >= 0) {
                ModNetworking.sendToServer(new EquipInventoryItemPacket(
                        source, ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT + weaponSlot));
                clearHeldItem();
                return true;
            }
            ModNetworking.sendToServer(new DrawWeaponPacket(weaponSlot));
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_R && heldMenuSlot < 0 && menu.getCarried().isEmpty()) {
            if (contextMenuSlot >= 0) {
                closeContextMenu();
                return true;
            }
            requestSort();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_I && minecraft.player != null) {
            skipBackpackCloseAnimation = true;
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

    private void drawEquipment(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        drawPanel(modern, EQUIPMENT_LEFT, EQUIPMENT_TOP, EQUIPMENT_RIGHT, EQUIPMENT_BOTTOM);
        drawPanelHeader(graphics, EQUIPMENT_LEFT, EQUIPMENT_RIGHT, EQUIPMENT_TOP, "ЭКИПИРОВКА");
        drawEquipmentTabs(graphics, modern, mouseX, mouseY);

        if (equipmentStatsTab) {
            drawArmorStats(graphics);
            return;
        }
        drawArmorCard(graphics, modern, mouseX, mouseY);

        drawWeaponLoadoutSlot(graphics, modern, ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT, 0,
                "ОСНОВНОЕ ОРУЖИЕ", weaponCardRect(0), mouseX, mouseY);
        drawWeaponLoadoutSlot(graphics, modern, ProjectYInventoryMenu.SECONDARY_WEAPON_SLOT, 1,
                "ВТОРОСТЕПЕННОЕ", weaponCardRect(1), mouseX, mouseY);
        drawQuickSlots(graphics, modern, mouseX, mouseY);

        drawText(graphics, "1–9 — В СЛОТ / КОЛЕСО — СМЕНА", EQUIPMENT_LEFT + 18,
                EQUIPMENT_BOTTOM - 24, COLOR_DIM);
    }

    /**
     * Header tab chips: "СНАРЯЖЕНИЕ" restores the loadout cards, "СТАТЫ"
     * swaps the panel body for the worn armor protection readout.
     */
    private void drawEquipmentTabs(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   int mouseX, int mouseY) {
        drawEquipmentTab(graphics, modern, mouseX, mouseY,
                gearTabRect(), TAB_GEAR_LABEL, !equipmentStatsTab, null);
        drawEquipmentTab(graphics, modern, mouseX, mouseY,
                statsTabRect(), TAB_STATS_LABEL, equipmentStatsTab, ICON_STAT_OVERVIEW);
    }

    private void drawEquipmentTab(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                  int mouseX, int mouseY, int[] rect, String label, boolean selected,
                                  ResourceLocation icon) {
        boolean hovered = !selected && isInsideRect(mouseX, mouseY, rect);
        roundRect(modern, rect[0], rect[1], rect[2], rect[3],
                selected ? COLOR_ACCENT : (hovered ? COLOR_ACCENT_SOFT : COLOR_CELL_BORDER), 4.0F);
        roundRect(modern, rect[0] + 1, rect[1] + 1, rect[2] - 1, rect[3] - 1,
                selected || hovered ? COLOR_CELL_HOVER : COLOR_CELL, 3.0F);
        int iconOffset = icon == null ? 0 : EQUIPMENT_TAB_ICON_SIZE + EQUIPMENT_TAB_ICON_GAP;
        int contentWidth = iconOffset + font.width(label);
        int contentLeft = rect[0] + (rect[2] - rect[0] - contentWidth) / 2;
        if (icon != null) {
            drawTextureIcon(graphics, icon, 32, 32,
                    contentLeft + EQUIPMENT_TAB_ICON_SIZE / 2,
                    rect[1] + EQUIPMENT_TAB_HEIGHT / 2,
                    EQUIPMENT_TAB_ICON_SIZE, EQUIPMENT_TAB_ICON_SIZE,
                    selected || hovered ? 1.0F : 0.78F);
        }
        drawText(graphics, label, contentLeft + iconOffset, rect[1] + 3,
                selected ? COLOR_ACCENT : (hovered ? COLOR_TEXT : COLOR_MUTED));
    }

    private int[] gearTabRect() {
        int statsWidth = font.width(TAB_STATS_LABEL) + EQUIPMENT_TAB_PAD * 2
                + EQUIPMENT_TAB_ICON_SIZE + EQUIPMENT_TAB_ICON_GAP;
        int gearWidth = font.width(TAB_GEAR_LABEL) + EQUIPMENT_TAB_PAD * 2;
        int statsRight = EQUIPMENT_RIGHT - 16;
        int gearRight = statsRight - statsWidth - EQUIPMENT_TAB_GAP;
        return new int[]{gearRight - gearWidth, EQUIPMENT_TAB_TOP,
                gearRight, EQUIPMENT_TAB_TOP + EQUIPMENT_TAB_HEIGHT};
    }

    private int[] statsTabRect() {
        int statsWidth = font.width(TAB_STATS_LABEL) + EQUIPMENT_TAB_PAD * 2
                + EQUIPMENT_TAB_ICON_SIZE + EQUIPMENT_TAB_ICON_GAP;
        int statsRight = EQUIPMENT_RIGHT - 16;
        return new int[]{statsRight - statsWidth, EQUIPMENT_TAB_TOP,
                statsRight, EQUIPMENT_TAB_TOP + EQUIPMENT_TAB_HEIGHT};
    }

    /**
     * Protection readout of the worn suit. The panel intentionally contains
     * only the resistance rows; armor's separate numeric stat is not shown.
     */
    private void drawArmorStats(GuiGraphics graphics) {
        ItemStack stack = stackAt(ProjectYInventoryMenu.ARMOR_SLOT);
        ArmorStats stats = ArmorStats.get(ArmorStats.suitIdOf(stack));
        int left = EQUIPMENT_LEFT + 18;
        int right = EQUIPMENT_RIGHT - 18;
        boolean armored = stats != null;
        int rowTop = EQUIPMENT_TOP + 46;
        rowTop = drawArmorStatIconRow(graphics, "ПУЛИ",
                armored ? armorPercent(0.0F, stats.bullet()) : "0%", armored ? stats.bullet() : 0.0F,
                ICON_STAT_BULLET_RESISTANCE, COLOR_STAT_BULLET, left, rowTop, right);
        rowTop = drawArmorStatIconRow(graphics, "МУТАНТЫ",
                armored ? armorPercent(0.0F, stats.mutant()) : "0%", armored ? stats.mutant() : 0.0F,
                ICON_STAT_MUTANT_RESISTANCE, COLOR_STAT_MUTANT, left, rowTop, right);
        rowTop = drawArmorStatTextureRow(graphics, "БИО",
                armored ? armorPercent(0.0F, stats.bio()) : "0%", armored ? stats.bio() : 0.0F,
                ICON_STAT_BIO, COLOR_STAT_BIO, left, rowTop, right);
        rowTop = drawArmorStatTextureRow(graphics, "ТЕРМО",
                armored ? armorPercent(0.0F, stats.thermal()) : "0%", armored ? stats.thermal() : 0.0F,
                ICON_STAT_THERMAL, COLOR_STAT_THERMAL, left, rowTop, right);
        rowTop = drawArmorStatTextureRow(graphics, "РАДИАЦИЯ",
                armored ? armorPercent(0.0F, stats.radiation()) : "0%", armored ? stats.radiation() : 0.0F,
                ICON_STAT_RADIATION, COLOR_STAT_RADIATION, left, rowTop, right);
        drawArmorStatTextureRow(graphics, "ПСИ",
                armored ? armorPercent(0.0F, stats.psi()) : "0%", armored ? stats.psi() : 0.0F,
                ICON_STAT_PSI, COLOR_STAT_PSI, left, rowTop, right);
    }

    private int drawArmorStatIconRow(GuiGraphics graphics, String label, String value,
                                     float ratio, ResourceLocation icon, int color,
                                     int left, int top, int right) {
        drawTextureIcon(graphics, icon, 32, 32, left + 8, top + 8, 16, 16, 1.0F);
        return drawArmorStatRowFrame(graphics, label, value, ratio, color,
                left + 22, top, right);
    }

    private int drawArmorStatTextureRow(GuiGraphics graphics, String label, String value,
                                        float ratio, ResourceLocation icon, int color,
                                        int left, int top, int right) {
        // Same tinted-quad technique as the HUD contamination rows: the
        // 32x32 source canvas reads fully into a 16x16 quad.
        graphics.setColor(
                ((color >> 16) & 0xFF) / 255.0F,
                ((color >> 8) & 0xFF) / 255.0F,
                (color & 0xFF) / 255.0F,
                1.0F);
        graphics.blit(icon, left, top, 16, 16,
                0.0F, 0.0F, 32, 32, 32, 32);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        return drawArmorStatRowFrame(graphics, label, value, ratio, color,
                left + 22, top, right);
    }

    private int drawArmorStatRowFrame(GuiGraphics graphics, String label, String value,
                                      float ratio, int color, int textLeft, int top, int right) {
        int valueX = right - font.width(value);
        drawText(graphics, label, textLeft, top + 1, COLOR_MUTED);
        drawText(graphics, value, valueX, top + 1, COLOR_TEXT);
        graphics.fill(textLeft, top + 14, right, top + 18, COLOR_CHIP);
        int filledRight = textLeft
                + Math.round((right - textLeft) * Math.max(0.0F, Math.min(1.0F, ratio)));
        if (filledRight > textLeft) {
            graphics.fill(textLeft, top + 14, filledRight, top + 18, color);
        }
        return top + ARMOR_STAT_ROW_HEIGHT;
    }

    private static String armorPercent(float base, float total) {
        String baseText = Math.round(base * 100.0F) + "%";
        String totalText = Math.round(total * 100.0F) + "%";
        return Float.compare(base, total) == 0 ? baseText : baseText + " → " + totalText;
    }

    /**
     * Armor hover readout for the custom tooltip: the screen bypasses the
     * vanilla item tooltip (name + count only), so legacy suits get the same
     * four balance lines here as in {@code LegacyArmorItem}.
     */
    private static void addArmorStatsTooltip(ItemStack stack, List<Component> tooltip) {
        ArmorStats stats = ArmorStats.get(ArmorStats.suitIdOf(stack));
        if (stats == null) {
            return;
        }
        tooltip.add(Component.translatable("tooltip.examplemod.armor.defense",
                stats.defense(),
                String.format(java.util.Locale.ROOT, "%.1f", stats.toughness()))
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.examplemod.armor.bullet",
                Math.round(stats.bullet() * 100.0F)).withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable("tooltip.examplemod.armor.mutant",
                Math.round(stats.mutant() * 100.0F)).withStyle(ChatFormatting.YELLOW));
        tooltip.add(Component.translatable("tooltip.examplemod.armor.infection",
                Math.round(stats.bio() * 100.0F), Math.round(stats.thermal() * 100.0F),
                Math.round(stats.radiation() * 100.0F), Math.round(stats.psi() * 100.0F))
                .withStyle(ChatFormatting.GREEN));
    }

    /**
     * The seven quick slots of the active-slot bar. Keys 3-9 draw the item
     * into the main hand exactly like the two weapon cards above.
     */
    private void drawQuickSlots(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        drawText(graphics, "АКТИВНЫЕ СЛОТЫ", EQUIPMENT_LEFT + 18, QUICK_SLOT_LABEL_TOP, COLOR_MUTED);
        for (int loadoutSlot = ProjectYWeaponLoadout.QUICK_SLOT_START;
             loadoutSlot < ProjectYWeaponLoadout.SLOT_COUNT; loadoutSlot++) {
            int[] rect = quickSlotRect(loadoutSlot);
            int menuSlot = ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT + loadoutSlot;
            boolean hovered = isInsideRect(mouseX, mouseY, rect);
            boolean active = menu.getWeaponLoadout().getActiveSlot() == loadoutSlot;

            roundRect(modern, rect[0] - 1, rect[1] - 1, rect[2] + 1, rect[3] + 1,
                    active ? COLOR_ACCENT_SOFT : COLOR_CELL_BORDER, 5.0F);
            roundRect(modern, rect[0], rect[1], rect[2], rect[3],
                    active || hovered ? COLOR_CELL_HOVER : COLOR_CELL, 4.0F);
            if (active) {
                graphics.fill(rect[0], rect[1], rect[0] + 2, rect[3], COLOR_ACCENT);
            }

            String badge = String.valueOf(loadoutSlot + 1);
            drawText(graphics, badge, rect[0] + 4, rect[1] + 3,
                    active ? COLOR_ACCENT : COLOR_DIM);

            ItemStack stack = displayedLoadoutItem(menuSlot);
            if (stack.isEmpty()) {
                int centerX = (rect[0] + rect[2]) / 2;
                int centerY = rect[1] + QUICK_SLOT_SIZE / 2;
                graphics.fill(centerX - 5, centerY, centerX + 5, centerY + 1, COLOR_DIM);
                continue;
            }
            renderScaledIcon(graphics, stack,
                    (rect[0] + rect[2]) / 2, (rect[1] + rect[3]) / 2,
                    cellIconScale(QUICK_SLOT_SIZE));
        }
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
            drawTextureIcon(graphics, ICON_EMPTY_ARMOR,
                    ICON_EMPTY_ARMOR_WIDTH, ICON_EMPTY_ARMOR_HEIGHT,
                    left + ARMOR_CARD_SIZE / 2, top + ARMOR_CARD_SIZE / 2 + 4,
                    ARMOR_CARD_SIZE - 10, ARMOR_CARD_SIZE - 10,
                    hovered ? 1.0F : 0.82F);
        } else {
            renderScaledIcon(graphics, stack, left + ARMOR_CARD_SIZE / 2,
                    top + ARMOR_CARD_SIZE / 2 + 2, cellIconScale(ARMOR_CARD_SIZE - 6));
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

        ItemStack stack = displayedLoadoutItem(menuSlot);
        int centerX = (rect[0] + rect[2]) / 2;
        int centerY = rect[1] + 48;
        if (stack.isEmpty()) {
            ResourceLocation icon = loadoutIndex == 0
                    ? ICON_EMPTY_PRIMARY : ICON_EMPTY_SECONDARY;
            int iconWidth = loadoutIndex == 0
                    ? ICON_EMPTY_PRIMARY_WIDTH : ICON_EMPTY_SECONDARY_WIDTH;
            int iconHeight = loadoutIndex == 0
                    ? ICON_EMPTY_PRIMARY_HEIGHT : ICON_EMPTY_SECONDARY_HEIGHT;
            drawTextureIcon(graphics, icon, iconWidth, iconHeight,
                    centerX, centerY, 124, 31, hovered ? 1.0F : 0.82F);
        } else {
            renderModelItem(graphics, stack, centerX, centerY, 96, 28);
        }
    }

    private void drawLootContainer(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   int mouseX, int mouseY) {
        int slotCount = menu.getLootSlotCount();
        int columns = lootColumns();
        drawPanel(modern, EQUIPMENT_LEFT, EQUIPMENT_TOP, LOOT_PANEL_RIGHT, EQUIPMENT_BOTTOM);
        String subtitle = menu.getLootTitle().getString().trim();
        if (subtitle.length() > 26) {
            subtitle = subtitle.substring(0, 25) + "…";
        }
        if (subtitle.isEmpty() || subtitle.equalsIgnoreCase("КОНТЕЙНЕР")) {
            graphics.fill(EQUIPMENT_LEFT + 16, EQUIPMENT_TOP + 33, LOOT_PANEL_RIGHT - 16,
                    EQUIPMENT_TOP + 34, COLOR_LINE);
            graphics.fill(EQUIPMENT_LEFT + 16, EQUIPMENT_TOP + 33, EQUIPMENT_LEFT + 86,
                    EQUIPMENT_TOP + 34, COLOR_ACCENT_SOFT);
        } else {
            drawPanelHeader(graphics, EQUIPMENT_LEFT, LOOT_PANEL_RIGHT, EQUIPMENT_TOP, subtitle);
        }

        boolean searching = lootSearchPhase == LootSearchPhase.SEARCHING;
        boolean interactive = lootSearchPhase == LootSearchPhase.DONE;

        // Cell skeletons are always drawn; loot stacks appear only after the
        // search sequence has revealed their slot.
        for (int slot = 0; slot < slotCount; slot++) {
            int column = slot % columns;
            int row = slot / columns;
            int left = lootCellLeft(column);
            int top = lootCellTop(row);
            int size = lootCellSize();
            boolean hovered = interactive
                    && isInside(mouseX, mouseY, left, top, left + size, top + size);
            // Same visual language as the backpack grid: a bordered cell for
            // an empty slot, a raised card with an accent stripe for loot.
            roundRect(modern, left, top, left + size, top + size, COLOR_CELL_BORDER, 5.0F);
            roundRect(modern, left + 1, top + 1, left + size - 1, top + size - 1,
                    hovered ? COLOR_CELL_HOVER : COLOR_CELL, 4.0F);
        }

        if (searching) {
            drawLootSearchOverlay(graphics, modern, slotCount);
            return;
        }

        for (int slot = 0; slot < slotCount; slot++) {
            ItemStack stack = stackAt(menu.getLootSlotStart() + slot);
            if (stack.isEmpty() || !lootSlotRevealed(slot)) {
                continue;
            }
            drawRevealedLootStack(graphics, modern, slot, mouseX, mouseY);
        }

        int hintsTop = lootGridBottom() + LOOT_HINT_GAP;
        if (lootSearchPhase == LootSearchPhase.REVEALING) {
            drawText(graphics, "ОСМОТР НАЙДЕННОГО…", EQUIPMENT_LEFT + 16,
                    hintsTop + 8, COLOR_DIM);
            return;
        }

        int hintX = drawKeyChip(graphics, modern, "ЛКМ", "ВЗЯТЬ",
                EQUIPMENT_LEFT + 16, hintsTop);
        drawKeyChip(graphics, modern, "SHIFT+ЛКМ", "ЗАБРАТЬ", hintX + 14, hintsTop);
        drawText(graphics, "Перенесите добычу в рюкзак перед выходом",
                EQUIPMENT_LEFT + 16, hintsTop + 17, COLOR_DIM);
    }

    /** Scanning overlay shown while the search animation runs. */
    private void drawLootSearchOverlay(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                       int slotCount) {
        float time = lootSearchTicks + animPartialTick;
        int columns = lootColumns();
        int left = lootGridLeft();
        int right = left + lootGridWidth();
        int top = LOOT_TOP;
        int bottom = Math.max(LOOT_TOP + lootCellSize(), lootGridBottom());

        // A scan line sweeps the grid while the cell probe runs front to
        // back: empty cells flash faintly, loot cells flare bright and stay
        // marked until the inspection ends.
        float sweep = (time % 22.0F) / 22.0F;
        float bounce = sweep < 0.5F ? sweep * 2.0F : 2.0F - sweep * 2.0F;
        int scanY = (int) (top + (bottom - top) * bounce);
        graphics.fill(left, scanY - 6, right, scanY + 6, 0x22FFB347);
        graphics.fill(left, scanY - 2, right, scanY + 2, 0x66FFB347);
        graphics.fill(left, scanY, right, scanY + 1, COLOR_ACCENT);

        int size = lootCellSize();
        for (int detectedSlot : lootDetectedSlots) {
            int dLeft = lootCellLeft(detectedSlot % columns);
            int dTop = lootCellTop(detectedSlot / columns);
            roundRect(modern, dLeft + 1, dTop + 1, dLeft + size - 1, dTop + size - 1,
                    0x30FFB347, 4.0F);
        }
        if (slotCount > 0) {
            float progress = Math.min(1.0F, time / Math.max(1, lootSearchDuration));
            int pulseSlot = Math.min(slotCount - 1, (int) (progress * slotCount));
            boolean pulseLoot = !stackAt(menu.getLootSlotStart() + pulseSlot).isEmpty();
            int pLeft = lootCellLeft(pulseSlot % columns);
            int pTop = lootCellTop(pulseSlot / columns);
            roundRect(modern, pLeft + 1, pTop + 1, pLeft + size - 1, pTop + size - 1,
                    pulseLoot ? 0x77FFB347 : 0x38FFB347, 4.0F);
            if (pulseLoot) {
                roundRect(modern, pLeft, pTop, pLeft + size, pTop + size, 0xB8FFB347, 5.0F);
            }
        }

        int barLeft = EQUIPMENT_LEFT + 16;
        int barRight = LOOT_PANEL_RIGHT - 16;
        int barTop = EQUIPMENT_TOP + 52;
        graphics.fill(barLeft, barTop, barRight, barTop + 3, COLOR_CHIP);
        float progress = Math.min(1.0F, time / Math.max(1, lootSearchDuration));
        graphics.fill(barLeft, barTop, barLeft + (int) ((barRight - barLeft) * progress),
                barTop + 3, COLOR_ACCENT_SOFT);

        int centerX = (EQUIPMENT_LEFT + LOOT_PANEL_RIGHT) / 2;
        int centerY = (top + bottom) / 2;
        String label = "ОБЫСК" + ".".repeat(1 + (int) ((time / 8) % 3));
        drawText(graphics, label, centerX - font.width(label) / 2, centerY - 5, COLOR_TEXT);

        int hintsTop = bottom + LOOT_HINT_GAP;
        drawText(graphics, "СОДЕРЖИМОЕ СТАНЕТ ДОСТУПНО ПОСЛЕ ОБЫСКА",
                EQUIPMENT_LEFT + 16, hintsTop + 8, COLOR_DIM);
    }

    /** One loot cell with its stack popping in right after being revealed. */
    private void drawRevealedLootStack(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                       int slot, int mouseX, int mouseY) {
        ItemStack stack = stackAt(menu.getLootSlotStart() + slot);
        int columns = lootColumns();
        int column = slot % columns;
        int row = slot / columns;
        int left = lootCellLeft(column);
        int top = lootCellTop(row);
        int size = lootCellSize();
        boolean hovered = isInside(mouseX, mouseY, left, top, left + size, top + size);
        // Slots filled after the reveal (e.g. items moved in later) just
        // render settled instead of popping.
        Integer revealedAt = lootRevealTick.get(slot);
        float pop = revealedAt == null ? 1.0F
                : Math.min(1.0F, (lootScreenTicks - revealedAt + animPartialTick) / LOOT_POP_TICKS);
        // easeOutBack gives the icon a small overshoot before it settles
        double back = 1.70158D;
        double eased = 1.0D + (back + 1.0D) * Math.pow(pop - 1.0D, 3)
                + back * Math.pow(pop - 1.0D, 2);
        float scale = (float) (0.5D + 0.5D * eased);

        roundRect(modern, left + 2, top + 4, left + size - 2, top + size,
                COLOR_SHELL_SHADOW, 4.0F);
        roundRect(modern, left + 2, top + 2, left + size - 2, top + size - 2,
                hovered ? 0xFF4A3A22 : COLOR_ITEM_CARD, 4.0F);
        graphics.fill(left + 2, top + 2, left + size - 2, top + 4,
                hovered ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
        if (pop < 1.0F) {
            int flash = (int) (0x88 * (1.0F - pop));
            roundRect(modern, left + 1, top + 1, left + size - 1, top + size - 1,
                    (flash << 24) | 0xFFB347, 4.0F);
        }

        int iconX = left + size / 2;
        int iconY = top + size / 2 + 1;
        float baseScale = cellIconScale(size);
        if (pop >= 1.0F) {
            renderScaledIcon(graphics, stack, iconX, iconY, baseScale);
        } else {
            graphics.pose().pushPose();
            graphics.pose().translate(iconX, iconY, 0.0F);
            graphics.pose().scale(baseScale * scale, baseScale * scale, 1.0F);
            graphics.renderItem(stack, -8, -8);
            graphics.pose().popPose();
        }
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

        drawSortButton(graphics, modern, mouseX, mouseY);
        drawBalance(graphics);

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
                renderScaledIcon(graphics, entry.stack(), iconX, iconY,
                        cellIconScale(cell));
            }
        }

        drawHeldPlacementPreview(graphics, mouseX, mouseY);

        if (menu.hasLootContainer()) {
            int hintY = gridBottom() + LOOT_HINT_GAP;
            int hintX = drawKeyChip(graphics, modern, "E", "ЗАКРЫТЬ",
                    gridLeft(), hintY);
            closeChipRect = new int[]{gridLeft() - 6, hintY - 4, hintX, hintY + 13};
            hintX = drawKeyChip(graphics, modern, "ЛКМ", "ВЗЯТЬ / ПЕРЕМЕСТИТЬ",
                    hintX + 14, hintY);
            hintX = drawKeyChip(graphics, modern, "ПКМ", "МЕНЮ / ОТМЕНА", hintX + 14,
                    hintY);
            drawKeyChip(graphics, modern, "SHIFT+ЛКМ", "В КОНТЕЙНЕР",
                    gridLeft(), hintY + 17);
            if (heldMenuSlot >= 0) {
                drawKeyChip(graphics, modern, "1–9", "В АКТИВНЫЙ СЛОТ",
                        gridLeft(), hintY + 34);
            }
        } else {
            drawBackpackHints(graphics, modern);
        }
    }

    /** Баланс счёта в шапке серой панели рюкзака, справа от кнопки сортировки. */
    private void drawBalance(GuiGraphics graphics) {
        String money = formatRoubles(menu.getRoubles()) + " ₽";
        String label = "СЧЁТ";
        int moneyRight = GRID_PANEL_RIGHT - 16;
        int moneyX = moneyRight - font.width(label) - 6 - font.width(money);
        int moneyY = GRID_PANEL_TOP + 45;
        drawText(graphics, label, moneyX, moneyY, COLOR_MUTED);
        drawText(graphics, money, moneyX + font.width(label) + 6, moneyY, COLOR_ACCENT);
    }

    /** Подсказки управления в нижней части серой панели рюкзака. */
    private void drawBackpackHints(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        int hintsY = gridBottom() + 11;
        int hintX = drawKeyChip(graphics, modern, "E", "ЗАКРЫТЬ",
                gridLeft(), hintsY);
        closeChipRect = new int[]{gridLeft() - 6, hintsY - 4, hintX, hintsY + 13};
        hintX = drawKeyChip(graphics, modern, "ЛКМ", "ВЗЯТЬ / ПЕРЕМЕСТИТЬ",
                hintX + 14, hintsY) + 14;
        hintX = drawKeyChip(graphics, modern, "ПКМ", "МЕНЮ / ОТМЕНА",
                hintX, hintsY) + 14;
        if (heldMenuSlot >= 0) {
            drawKeyChip(graphics, modern, "1–9", "В АКТИВНЫЙ СЛОТ", hintX, hintsY);
        } else {
            drawKeyChip(graphics, modern, SORT_KEY, SORT_LABEL, hintX, hintsY);
        }
    }

    private static final String SORT_KEY = "R";
    private static final String SORT_LABEL = "СОРТИРОВАТЬ";

    private int[] sortButtonRect() {
        int left = backpackPanelLeft() + 16;
        int top = GRID_PANEL_TOP + 40;
        int width = 6 + font.width(SORT_KEY) + 12 + 11 + font.width(SORT_LABEL) + 14;
        return new int[]{left, top, left + width, top + 18};
    }

    private void drawSortButton(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                int mouseX, int mouseY) {
        int[] rect = sortButtonRect();
        boolean disabled = heldMenuSlot >= 0 || !menu.getCarried().isEmpty();
        boolean hovered = !disabled && isInsideRect(mouseX, mouseY, rect);
        roundRect(modern, rect[0], rect[1], rect[2], rect[3],
                hovered ? COLOR_ACCENT_SOFT : COLOR_CELL_BORDER, 4.0F);
        roundRect(modern, rect[0] + 1, rect[1] + 1, rect[2] - 1, rect[3] - 1,
                hovered ? COLOR_CELL_HOVER : COLOR_CELL, 3.0F);
        int keyX = rect[0] + 7;
        int textY = rect[1] + 5;
        drawText(graphics, SORT_KEY, keyX, textY,
                disabled ? COLOR_DIM : COLOR_ACCENT);
        drawText(graphics, SORT_LABEL, keyX + font.width(SORT_KEY) + 11, textY,
                disabled ? COLOR_DIM : hovered ? COLOR_TEXT : COLOR_MUTED);
    }

    private void requestSort() {
        if (heldMenuSlot >= 0 || !menu.getCarried().isEmpty() || contextMenuSlot >= 0) {
            return;
        }
        ModNetworking.sendToServer(new SortInventoryPacket());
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
            float scale = 2.0F;
            int half = Math.round(8.0F * scale);
            graphics.fill(x - 1, y + 1, x + 19, y + 20, COLOR_SHELL_SHADOW);
            graphics.fill(x - 2, y - 2, x + 18, y + 18, COLOR_ACCENT_GLOW);
            graphics.pose().pushPose();
            graphics.pose().translate(x + 8, y + 8, 0.0F);
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.renderItem(floating, -8, -8);
            graphics.pose().popPose();
            graphics.renderItemDecorations(font, floating, x + half * 2 - 16, y + half * 2 - 16);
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
        GlassTheme.fillRoundRect(modern, left - 1, top - 1, right + 1, bottom + 1,
                COLOR_PANEL_BORDER, 8.0F);
        roundRect(modern, left, top, right, bottom, COLOR_PANEL, 7.0F);
    }

    private void drawPanelHeader(GuiGraphics graphics, int left, int right, int top, String title) {
        graphics.fill(left + 16, top + 13, left + 18, top + 21, COLOR_ACCENT);
        drawText(graphics, title, left + 26, top + 14, COLOR_TEXT);
        graphics.fill(left + 16, top + 33, right - 16, top + 34, COLOR_LINE);
        graphics.fill(left + 16, top + 33, left + 86, top + 34, COLOR_ACCENT_SOFT);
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

    /** Draws a generated black-background icon while preserving its aspect ratio. */
    private void drawTextureIcon(GuiGraphics graphics, ResourceLocation texture,
                                 int textureWidth, int textureHeight,
                                 int centerX, int centerY, int maxWidth, int maxHeight,
                                 float opacity) {
        float scale = Math.min(maxWidth / (float) textureWidth,
                maxHeight / (float) textureHeight);
        int width = Math.max(1, Math.round(textureWidth * scale));
        int height = Math.max(1, Math.round(textureHeight * scale));
        graphics.setColor(1.0F, 1.0F, 1.0F, opacity);
        graphics.blit(texture, centerX - width / 2, centerY - height / 2,
                width, height, 0.0F, 0.0F,
                textureWidth, textureHeight, textureWidth, textureHeight);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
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

    /**
     * Flat 1x1 icons (loot, ammo, meds) used to render at native 16px inside
     * a 45-54px cell, which read as tiny dots. Scale them to fill the cell
     * with a small margin so backpack and container stacks match the visual
     * weight of the multi-cell weapon cards. Decorations stay unscaled but
     * anchor to the scaled corner so the count sits at the icon edge.
     */
    private void renderScaledIcon(GuiGraphics graphics, ItemStack stack, int centerX, int centerY,
                                  float scale) {
        if (stack.isEmpty()) {
            return;
        }
        if (scale <= 1.01F) {
            graphics.renderItem(stack, centerX - 8, centerY - 8);
            graphics.renderItemDecorations(font, stack, centerX - 8, centerY - 8);
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(centerX, centerY, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.renderItem(stack, -8, -8);
        graphics.pose().popPose();
        int decX = Math.round(centerX + 8.0F * scale - 16.0F);
        int decY = Math.round(centerY + 8.0F * scale - 16.0F);
        graphics.renderItemDecorations(font, stack, decX, decY);
    }

    private float cellIconScale(int cellSize) {
        return Math.max(1.0F, (cellSize - 12) / 16.0F);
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
        // The drawn item — weapon or quick-slot stack — must not reappear as
        // a second backpack entry while it lives in the hand.
        return menu.getWeaponLoadout().getActiveSlot() >= 0
                && !stackAt(menuSlot).isEmpty();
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
        if (isLoadoutMenuSlot(menuSlot)) {
            return displayedLoadoutItem(menuSlot);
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

    private int[] quickSlotRect(int loadoutSlot) {
        int index = loadoutSlot - ProjectYWeaponLoadout.QUICK_SLOT_START;
        int left = EQUIPMENT_LEFT + 18 + index * (QUICK_SLOT_SIZE + QUICK_SLOT_GAP);
        return new int[]{left, QUICK_SLOT_TOP, left + QUICK_SLOT_SIZE,
                QUICK_SLOT_TOP + QUICK_SLOT_SIZE};
    }

    /** Card rectangle of any active slot: weapon cards and quick slots. */
    private int[] loadoutCardRect(int loadoutSlot) {
        return loadoutSlot < ProjectYWeaponLoadout.WEAPON_SLOT_COUNT
                ? weaponCardRect(loadoutSlot)
                : quickSlotRect(loadoutSlot);
    }

    private boolean isLoadoutMenuSlot(int menuSlot) {
        return menuSlot >= ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT
                && menuSlot < ProjectYInventoryMenu.MENU_SLOT_COUNT;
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
        for (int loadoutSlot = 0; loadoutSlot < ProjectYWeaponLoadout.SLOT_COUNT; loadoutSlot++) {
            if (isInsideRect(mouseX, mouseY, loadoutCardRect(loadoutSlot))) {
                return ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT + loadoutSlot;
            }
        }
        return -1;
    }

    private ItemStack equipmentStackAt(double mouseX, double mouseY) {
        int slot = equipmentSlotAt(mouseX, mouseY);
        if (slot < 0) {
            return ItemStack.EMPTY;
        }
        // An active loadout item physically lives in the hand, so its card
        // reports the drawn stack instead of an empty dedicated cell.
        return isLoadoutMenuSlot(slot) ? displayedLoadoutItem(slot) : stackAt(slot);
    }

    private int equipmentSlotAt(double mouseX, double mouseY) {
        if (equipmentStatsTab) {
            return -1;
        }
        if (isInsideRect(mouseX, mouseY, armorCardRect())) {
            return ProjectYInventoryMenu.ARMOR_SLOT;
        }
        for (int loadoutSlot = 0; loadoutSlot < ProjectYWeaponLoadout.SLOT_COUNT; loadoutSlot++) {
            if (isInsideRect(mouseX, mouseY, loadoutCardRect(loadoutSlot))) {
                return ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT + loadoutSlot;
            }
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
                return lootSlotRevealed(slot) ? menu.getLootSlotStart() + slot : -1;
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

    private ItemStack displayedLoadoutItem(int menuSlot) {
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
        return active.isEmpty() ? ItemStack.EMPTY : active;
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
        GlassTheme.fillRoundRect(modern, Math.round(left), Math.round(top),
                Math.round(right), Math.round(bottom), color, radius);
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
