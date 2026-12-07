package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.armor.ArmorStats;
import com.example.examplemod.content.artefact.ArtefactContainerItem;
import com.example.examplemod.content.artefact.ArtefactItem;
import com.example.examplemod.content.artefact.ArtefactProperties;
import com.example.examplemod.content.discovery.RaidIntelData;
import com.example.examplemod.inventory.InventoryItemSize;
import com.example.examplemod.inventory.InventoryOpenableItem;
import com.example.examplemod.inventory.LootContainerKind;
import com.example.examplemod.inventory.LootGridLayout;
import com.example.examplemod.inventory.LootNpcIdentity;
import com.example.examplemod.inventory.LootSearchOrder;
import com.example.examplemod.inventory.ProjectYInventoryLayout;
import com.example.examplemod.inventory.ProjectYInventoryMenu;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.inventory.RaidLootTracker;
import com.example.examplemod.medical.MedicalItem;
import com.tacz.guns.api.item.IAmmo;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.CompleteLootSearchPacket;
import com.example.examplemod.network.DrawWeaponPacket;
import com.example.examplemod.network.DropInventoryItemPacket;
import com.example.examplemod.network.ReadRaidIntelPacket;
import com.example.examplemod.network.EquipInventoryItemPacket;
import com.example.examplemod.network.SetInventoryGridPositionPacket;
import com.example.examplemod.network.SortInventoryPacket;
import com.example.examplemod.network.MoveArtefactEquipmentPacket;
import com.example.examplemod.network.SplitInventoryStackPacket;
import com.example.examplemod.network.TakeAllLootPacket;
import com.example.examplemod.network.TransferInventoryItemPacket;
import com.example.examplemod.network.UseInventoryConsumablePacket;
import com.example.examplemod.simulation.api.Faction;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
    private static final int GRID_TOP = 164;

    private static final int SHELL_LEFT = 28;
    private static final int SHELL_TOP = 22;
    private static final int SHELL_RIGHT = 932;
    private static final int SHELL_BOTTOM = 530;

    private static final int EQUIPMENT_LEFT = 28;
    private static final int EQUIPMENT_TOP = 76;
    private static final int EQUIPMENT_RIGHT = 302;
    private static final int EQUIPMENT_BOTTOM = 492;
    private static final int WEAPON_SLOT_HEIGHT = 98;
    private static final int PRIMARY_WEAPON_TOP = 176;
    private static final int SECONDARY_WEAPON_TOP = 284;
    private static final int EQUIPMENT_CARD_WIDTH = 76;
    private static final int EQUIPMENT_CARD_HEIGHT = 72;
    private static final int CHAMBER_CELL_SIZE = 20;
    private static final int CHAMBER_CELL_GAP = 3;
    private static final int EQUIPMENT_CARD_GAP = 8;
    private static final int EQUIPMENT_CARD_LEFT = (EQUIPMENT_LEFT + EQUIPMENT_RIGHT
            - 3 * EQUIPMENT_CARD_WIDTH - 2 * EQUIPMENT_CARD_GAP) / 2;
    private static final int EQUIPMENT_CARD_TOP = EQUIPMENT_TOP + 16;
    // The quick-access row: seven quick slots under the two weapon cards.
    // Seven cells of QUICK_SLOT_SIZE plus gaps span exactly the panel width
    // used by the weapon cards above.
    private static final int QUICK_SLOT_SIZE = 30;
    private static final int QUICK_SLOT_GAP = 5;
    private static final int QUICK_SLOT_HEIGHT = 54;
    private static final int QUICK_SLOT_TOP = 410;
    private static final int QUICK_SLOT_LABEL_TOP = 392;

    // Navigation above the panels: gear and armor protection share the left body.
    private static final String TAB_GEAR_LABEL = "ЭКИПИРОВКА";
    private static final String TAB_STATS_LABEL = "СТАТЫ";
    private static final int EQUIPMENT_TAB_TOP = 42;
    private static final int EQUIPMENT_TAB_HEIGHT = 26;
    private static final int EQUIPMENT_TAB_GAP = 6;
    private static final int EQUIPMENT_TAB_PAD = 12;
    private static final int EQUIPMENT_TAB_ICON_SIZE = 12;
    private static final int EQUIPMENT_TAB_ICON_GAP = 3;

    // The navigation icon is a texture; protection symbols use shared Modern UI glyphs.
    private static final ResourceLocation ICON_STAT_OVERVIEW =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/stats/stats.png");
    private static final ResourceLocation ICON_EMPTY_PRIMARY =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/inventory/primary_weapon.png");
    private static final ResourceLocation ICON_EMPTY_SECONDARY =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/inventory/secondary_weapon.png");
    private static final ResourceLocation ICON_EMPTY_ARMOR =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/inventory/armor.png");
    private static final ResourceLocation ICON_EMPTY_NVG =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/inventory/nvg.png");
    private static final int ICON_EMPTY_NVG_SIZE = 512;
    private static final ResourceLocation ICON_EMPTY_ARTEFACT_CONTAINER =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/inventory/artefact_container.png");
    private static final int ICON_EMPTY_ARTEFACT_CONTAINER_SIZE = 512;
    private static final int ICON_EMPTY_PRIMARY_WIDTH = 768;
    private static final int ICON_EMPTY_PRIMARY_HEIGHT = 256;
    private static final int ICON_EMPTY_SECONDARY_WIDTH = 512;
    private static final int ICON_EMPTY_SECONDARY_HEIGHT = 341;
    private static final int ICON_EMPTY_ARMOR_SIZE = 1254;
    private static final float EMPTY_EQUIPMENT_OPACITY = 0.65F;
    private static final float EMPTY_EQUIPMENT_HOVER_OPACITY = 0.9F;
    // The container wraps a compact header, its full grid and one action.
    // Backpack toolbar spacing does not reserve empty space in this panel.
    private static final int LOOT_PANEL_RIGHT = 356;
    private static final int LOOT_BACKPACK_PANEL_LEFT = 372;
    private static final int LOOT_TOP = EQUIPMENT_TOP + 60;
    private static final int LOOT_GRID_BOTTOM = 440;
    private static final int LOOT_MAX_CELL = 54;
    private static final int LOOT_MIN_CELL = 36;

    // Container header: one emblem, one large name and one live status row.
    // The scan meter belongs to that row and is the only progress readout.
    private static final int LOOT_HEADER_EMBLEM_SIZE = 24;
    private static final int LOOT_HEADER_EMBLEM_LEFT = EQUIPMENT_LEFT + 16;
    private static final int LOOT_HEADER_EMBLEM_TOP = EQUIPMENT_TOP + 18;
    private static final int LOOT_HEADER_TEXT_LEFT =
            LOOT_HEADER_EMBLEM_LEFT + LOOT_HEADER_EMBLEM_SIZE + 10;
    private static final int LOOT_HEADER_TITLE_TOP = EQUIPMENT_TOP + 16;
    private static final float LOOT_HEADER_TITLE_SCALE = 1.2F;
    private static final int LOOT_HEADER_META_TOP = EQUIPMENT_TOP + 36;
    private static final float LOOT_HEADER_META_SCALE = 1.0F;
    private static final int LOOT_HEADER_METER_TOP = EQUIPMENT_TOP + 48;
    private static final int LOOT_HEADER_METER_HEIGHT = 3;

    // Searching a container runs one profile pass; each stack becomes usable
    // as soon as its cell is reached. Items are already synced by the menu;
    // the screen only controls when each stack becomes visible.
    private enum LootSearchPhase { SEARCHING, DONE }
    private static final int LOOT_POP_TICKS = 6;
    private final LootSearchAudio lootSearchAudio = new LootSearchAudio();

    private LootSearchPhase lootSearchPhase = LootSearchPhase.DONE;
    private boolean lootSearchStarted;
    private int lootScreenTicks;
    private int lootSearchTicks;
    private int lootSearchDuration;
    private int lootRevealedCount;
    private final Map<Integer, Integer> lootRevealTick = new HashMap<>();
    /** Reveal schedule over the visible cells; planned once the grid is known. */
    private LootSearchOrder lootSearchOrder = LootSearchOrder.empty();
    private LootGridLayout lootSearchOrderLayout;
    private float animPartialTick;

    private static final int GRID_PANEL_LEFT = 310;
    private static final int GRID_PANEL_TOP = EQUIPMENT_TOP;
    private static final int GRID_PANEL_RIGHT = 932;
    private static final int GRID_PANEL_BOTTOM = EQUIPMENT_BOTTOM;
    private static final int TOOLBAR_TOP = GRID_PANEL_TOP + 50;
    private static final int TOOLBAR_HEIGHT = 26;
    private static final String GRID_TITLE = "ИНВЕНТАРЬ";

    // The matte field material stays local; other screens retain their own themes.
    private static final int COLOR_SHELL_SHADOW = GlassTheme.SHELL_SHADOW;
    private static final int COLOR_CELL = FieldInventoryTheme.CELL;
    private static final int COLOR_CELL_BORDER = FieldInventoryTheme.CELL_BORDER;
    private static final int COLOR_CELL_HOVER = FieldInventoryTheme.CELL_HOVER;
    private static final int COLOR_CHIP = FieldInventoryTheme.CHIP;
    private static final int COLOR_TEXT = FieldInventoryTheme.TEXT;
    private static final int COLOR_MUTED = FieldInventoryTheme.MUTED;
    private static final int COLOR_DIM = FieldInventoryTheme.DIM;
    private static final int COLOR_ACCENT = FieldInventoryTheme.ACCENT;
    private static final int COLOR_ACCENT_SOFT = FieldInventoryTheme.ACCENT_SOFT;
    private static final int COLOR_DANGER = GlassTheme.DANGER;
    private static final int CONTEXT_MENU_WIDTH = 160;
    private static final int CONTEXT_ACTION_TOP = 7;
    private static final int CONTEXT_ROW_HEIGHT = 30;
    private static final int CONTEXT_ROW_STEP = 34;
    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private List<GridEntry> entries = List.of();
    private LootGridLayout lootLayout = LootGridLayout.pack(LootGridLayout.COLUMNS, List.of());
    private int lootCell = LOOT_MAX_CELL;
    private int lootScroll;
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
    private boolean choosingSplit;
    private boolean draggingSplitSlider;
    private int splitAmount;
    /** Click target of the "E — ЗАКРЫТЬ" chip inside the backpack panel. */
    private double lastMouseX;
    private double lastMouseY;
    /** Equipment panel tab: false shows the loadout cards, true the armor stats. */
    private boolean equipmentStatsTab;
    private BackpackFilter backpackFilter = BackpackFilter.ALL;

    private enum BackpackFilter {
        ALL("ВСЕ", PdaGlyphs.Icon.ALL_ITEMS), AMMO("ПАТРОНЫ", PdaGlyphs.Icon.AMMUNITION),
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
    private boolean playedOpenSound;
    private boolean playedCloseSound;
    /** Suppresses the backpack close animation when switching to the vanilla inventory screen. */
    private boolean skipBackpackCloseAnimation;
    /** Set by "take everything"; closes the screen once the container is empty. */
    private boolean closeLootAfterTakeAll;

    public ProjectYInventoryScreen(ProjectYInventoryMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = DESIGN_WIDTH;
        imageHeight = DESIGN_HEIGHT;
        titleLabelX = 0;
        titleLabelY = 0;
        inventoryLabelX = 0;
        inventoryLabelY = 0;
    }

    public static void applyServerLayout(int containerId, Map<Integer, ProjectYInventoryLayout.Placement> layout) {
        if (Minecraft.getInstance().screen instanceof ProjectYInventoryScreen screen
                && screen.menu.containerId == containerId) {
            screen.menu.applyLayout(layout);
            screen.entries = screen.buildEntries();
        }
    }

    @Override
    protected void init() {
        super.init();
        updateLayout();
        if (!playedOpenSound) {
            playedOpenSound = true;
            if (!menu.hasLootContainer()) {
                ProjectYUiSounds.backpackOpen();
            }
        }
        if (menu.hasLootContainer() && !lootSearchStarted && menu.isLootAlreadySearched()) {
            lootSearchStarted = true;
            // Containers this player already searched open with their
            // contents visible and no scan.
            lootSearchPhase = LootSearchPhase.DONE;
        }
    }

    @Override
    public void containerTick() {
        super.containerTick();
        lootScreenTicks++;
        if (!menu.hasLootContainer()) {
            return;
        }
        if (!menu.hasInitialContents()) {
            return;
        }
        if (!lootSearchStarted) {
            lootSearchStarted = true;
            if (!menu.isLootAlreadySearched()) {
                startLootSearch();
            }
        }
        // "Take everything" empties the container, so the screen has nothing
        // left to show: close it like a finished chest. Partial moves keep it
        // open, because the remaining stacks are still worth a look.
        if (closeLootAfterTakeAll && lootSearchPhase == LootSearchPhase.DONE && !lootHasItems()) {
            closeLootAfterTakeAll = false;
            onClose();
            return;
        }
        if (lootSearchPhase == LootSearchPhase.SEARCHING) {
            lootSearchTicks++;
            ensureLootSearchOrder();
            advanceLootReveal();
            if (lootSearchTicks >= lootSearchDuration) {
                finishLootSearch();
            }
        }
    }

    private void startLootSearch() {
        lootSearchPhase = LootSearchPhase.SEARCHING;
        lootSearchTicks = 0;
        lootRevealTick.clear();
        lootRevealedCount = 0;
        lootSearchOrder = LootSearchOrder.empty();
        lootSearchOrderLayout = null;
        lootSearchDuration = menu.getLootKind().searchTicks(menu.countLootItems());
        lootSearchAudio.start(menu, lootSearchDuration);
    }

    /**
     * Plans the reveal schedule as soon as the packed grid is known. The
     * schedule is a pure function of the profile and the occupied cells, so a
     * layout change (an item moved during the search) can be replanned without
     * resetting the deadline.
     */
    private void ensureLootSearchOrder() {
        if (lootSearchPhase != LootSearchPhase.SEARCHING) {
            return;
        }
        if (lootLayout.equals(lootSearchOrderLayout)) {
            return;
        }
        lootSearchOrderLayout = lootLayout;
        int slotStart = menu.getLootSlotStart();
        lootSearchOrder = LootSearchOrder.plan(menu.getLootKind(), lootLayout, lootSearchDuration,
                slot -> !stackAt(slotStart + slot).isEmpty());
    }

    /**
     * Each occupied cell appears when its profile reaches it. The player can
     * take the stack immediately; the rest of the search keeps running.
     */
    private void advanceLootReveal() {
        int slotStart = menu.getLootSlotStart();
        for (int slot = 0; slot < menu.getLootSlotCount(); slot++) {
            if (lootRevealTick.containsKey(slot)
                    || stackAt(slotStart + slot).isEmpty()
                    || !lootSearchOrder.isRevealed(slot, lootSearchTicks)) {
                continue;
            }
            lootRevealTick.put(slot, lootScreenTicks);
            lootRevealedCount++;
            playLootRevealSound(slot);
        }
    }

    private void playLootRevealSound(int slot) {
        lootSearchAudio.reveal(stackAt(menu.getLootSlotStart() + slot), lootSearchTicks);
    }

    private void finishLootSearch() {
        lootSearchPhase = LootSearchPhase.DONE;
        lootSearchAudio.stop();
        // The schedule ends before the deadline, but a late layout change must
        // never leave a stack hidden when the container becomes interactive.
        int slotStart = menu.getLootSlotStart();
        for (int slot = 0; slot < menu.getLootSlotCount(); slot++) {
            if (!stackAt(slotStart + slot).isEmpty()) {
                lootRevealTick.putIfAbsent(slot, lootScreenTicks);
            }
        }
        ModNetworking.sendToServer(new CompleteLootSearchPacket(menu.containerId));
    }

    private void playLootSlotSound(ItemStack carriedBefore, ItemStack slotBefore, ClickType clickType) {
        LootSearchAudio.move(carriedBefore.isEmpty() ? slotBefore : carriedBefore);
    }

    private void playEquipmentSlotSound(ItemStack carriedBefore, int menuSlot) {
        if (menuSlot == ProjectYInventoryMenu.ARMOR_SLOT || menuSlot == ProjectYInventoryMenu.NVG_SLOT) {
            if (carriedBefore.isEmpty()) {
                if (!stackAt(menuSlot).isEmpty()) {
                    ProjectYUiSounds.armorUnequip();
                }
            } else {
                ProjectYUiSounds.armorEquip();
            }
            return;
        }
        if (menuSlot >= ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT
                && menuSlot < ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT) {
            if (carriedBefore.isEmpty()) {
                if (!displayedLoadoutItem(menuSlot).isEmpty()) {
                    ProjectYUiSounds.itemPickup(displayedLoadoutItem(menuSlot));
                }
            } else {
                ProjectYUiSounds.equipMenuSlot(menuSlot);
            }
            return;
        }
        if (!carriedBefore.isEmpty()) {
            ProjectYUiSounds.itemPlace(carriedBefore);
        }
    }

    /** Loot cells stay inert until the search sequence reveals them. */
    private boolean lootSlotRevealed(int slot) {
        return lootSearchStarted
                && (lootSearchPhase == LootSearchPhase.DONE
                || lootRevealTick.containsKey(slot));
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
        updateLootLayout();
        // Every occupied cell is visible while placing an item, including
        // server-carried stacks taken from equipment or a loot container.
        if (heldMenuSlot >= 0 || !menu.getCarried().isEmpty()) {
            backpackFilter = BackpackFilter.ALL;
        }

        GlassTheme.drawBackdrop(graphics, width, height);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawNavigation(graphics, modern, mouseX, mouseY);
            if (menu.hasLootContainer()) {
                drawLootContainer(graphics, modern, mouseX, mouseY);
            } else {
                drawEquipment(graphics, modern, mouseX, mouseY);
            }
            drawInventoryGrid(graphics, modern, mouseX, mouseY);
            Component status = inventoryStatusMessage();
            if (!status.getString().isEmpty()) {
                drawText(graphics, status.getString(),
                        backpackPanelLeft() + 16, GRID_PANEL_BOTTOM - 18, COLOR_MUTED);
            }
            renderFloatingStack(graphics, modern, mouseX, mouseY);
            drawContextMenu(graphics, modern, mouseX, mouseY);
            if (contextMenuSlot < 0) {
                ItemStack tooltipStack;
                GridEntry hovered = entryAt(mouseX, mouseY);
                if (hovered != null) {
                    tooltipStack = hovered.stack();
                } else if (menu.hasLootContainer()) {
                    tooltipStack = lootStackAt(mouseX, mouseY);
                } else {
                    tooltipStack = equipmentStackAt(mouseX, mouseY);
                }
                if (!tooltipStack.isEmpty()) {
                    GlassHoverCard.Content hoverCard = GlassHoverCard.ofItem(tooltipStack);
                    if (hovered == null && equipmentSlotAt(mouseX, mouseY) == ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT) {
                        String hint;
                        if (!menu.canEditArtefactEquipment()) {
                            hint = Component.translatable("artefact.examplemod.slot.view_hint").getString();
                        } else {
                            hint = Component.translatable("artefact.examplemod.slot.extract_hint").getString()
                                    + " " + Component.translatable("artefact.examplemod.slot.insert_hint").getString();
                        }
                        hoverCard = hoverCard.withFooter(hint, COLOR_MUTED);
                    }
                    GlassHoverCard.drawField(graphics, modern, font, hoverCard,
                            toDesignX(mouseX), toDesignY(mouseY),
                            SHELL_LEFT, EQUIPMENT_TOP, SHELL_RIGHT, EQUIPMENT_BOTTOM,
                            COLOR_ACCENT, COLOR_ACCENT_SOFT);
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

        if (button == 0 && menu.hasLootContainer()
                && isInsideRect(mouseX, mouseY, lootCloseButtonRect())) {
            ProjectYUiSounds.click();
            onClose();
            return true;
        }

        if (contextMenuSlot >= 0) {
            if (choosingSplit) {
                if (!canSplitContextStack()) {
                    closeContextMenu();
                    return true;
                }
                if (button == 0 && splitSliderContains(mouseX, mouseY)) {
                    draggingSplitSlider = true;
                    updateSplitSlider(mouseX);
                    return true;
                }
                if (button == 0 && isInside(mouseX, mouseY, contextMenuX + 9, contextMenuY + 47,
                        contextMenuX + 31, contextMenuY + 69)) {
                    splitAmount = Math.max(1, splitAmount - 1);
                    return true;
                }
                if (button == 0 && isInside(mouseX, mouseY, contextMenuX + CONTEXT_MENU_WIDTH - 31,
                        contextMenuY + 47, contextMenuX + CONTEXT_MENU_WIDTH - 9, contextMenuY + 69)) {
                    splitAmount = Math.min(contextStackAt(contextMenuSlot).getCount() - 1, splitAmount + 1);
                    return true;
                }
                if (button == 0 && isInside(mouseX, mouseY, contextMenuX + 7, contextMenuY + 77,
                        contextMenuX + CONTEXT_MENU_WIDTH - 7, contextMenuY + 107)) {
                    ItemStack expected = contextStackAt(contextMenuSlot).copy();
                    int count = expected.getCount();
                    expected.setCount(1);
                    ModNetworking.sendToServer(new SplitInventoryStackPacket(menu.containerId,
                            contextMenuSlot, Math.min(splitAmount, count - 1), count, expected));
                    backpackFilter = BackpackFilter.ALL;
                    ProjectYUiSounds.itemPickup(expected);
                    closeContextMenu();
                    return true;
                }
                if (isInside(mouseX, mouseY, contextMenuX, contextMenuY,
                        contextMenuX + CONTEXT_MENU_WIDTH, contextMenuY + contextMenuHeight())) return true;
                closeContextMenu();
                return true;
            }
            boolean readable = RaidIntelData.hasIntel(contextStackAt(contextMenuSlot));
            boolean openable = canOpenContextItem();
            boolean usable = canUseContextItem();
            boolean placeable = canPlaceContextItem();
            boolean splittable = canSplitContextStack();
            if (readable && button == 0 && isInside(mouseX, mouseY,
                    contextMenuX + 7, contextMenuY + CONTEXT_ACTION_TOP,
                    contextMenuX + CONTEXT_MENU_WIDTH - 7, contextMenuY + CONTEXT_ACTION_TOP + CONTEXT_ROW_HEIGHT)) {
                ModNetworking.sendToServer(new ReadRaidIntelPacket(menu.containerId, contextMenuSlot));
                closeContextMenu();
                return true;
            }
            if (openable && button == 0 && contextRowContains(mouseX, mouseY, readable ? 1 : 0)) {
                if (minecraft != null && minecraft.gameMode != null)
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                            ProjectYInventoryMenu.OPEN_ITEM_BUTTON + contextMenuSlot);
                closeContextMenu();
                return true;
            }
            int useRow = (readable ? 1 : 0) + (openable ? 1 : 0);
            if (usable && button == 0 && contextRowContains(mouseX, mouseY, useRow)) {
                ItemStack expected = contextStackAt(contextMenuSlot).copy();
                expected.setCount(1);
                ModNetworking.sendToServer(new UseInventoryConsumablePacket(
                        menu.containerId, contextMenuSlot));
                ProjectYUiSounds.itemPickup(expected);
                closeContextMenu();
                onClose();
                // The screen is already gone, so the delayed trigger cannot be
                // cancelled by its own close; the next tick starts the use.
                InventoryClient.InventoryEvents.beginPendingUse(expected);
                return true;
            }
            int placeRow = useRow + (usable ? 1 : 0);
            if (placeable && button == 0 && contextRowContains(mouseX, mouseY, placeRow)) {
                ItemStack expected = contextStackAt(contextMenuSlot).copy();
                ModNetworking.sendToServer(new UseInventoryConsumablePacket(menu.containerId, contextMenuSlot, true));
                ProjectYUiSounds.itemPickup(expected);
                closeContextMenu();
                onClose();
                return true;
            }
            int splitRow = placeRow + (placeable ? 1 : 0);
            if (splittable && button == 0 && contextRowContains(mouseX, mouseY, splitRow)) {
                choosingSplit = true;
                int count = contextStackAt(contextMenuSlot).getCount();
                splitAmount = count / 2 + count % 2;
                contextMenuY = Math.min(contextMenuY, SHELL_BOTTOM - contextMenuHeight() - 8);
                ProjectYUiSounds.click();
                return true;
            }
            if (button == 0 && isInside(mouseX, mouseY,
                    contextMenuX + 7, contextMenuY + CONTEXT_ACTION_TOP + (splitRow + (splittable ? 1 : 0)) * CONTEXT_ROW_STEP,
                    contextMenuX + CONTEXT_MENU_WIDTH - 7, contextMenuY + contextMenuHeight() - 7)) {
                ModNetworking.sendToServer(new DropInventoryItemPacket(contextMenuSlot));
                ProjectYUiSounds.itemDrop();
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

        if (button == 0 && isInsideRect(mouseX, mouseY, sortButtonRect())) {
            requestSort();
            return true;
        }

        if (button == 0 && menu.hasLootContainer()
                && isInsideRect(mouseX, mouseY, takeAllButtonRect())) {
            requestTakeAllLoot();
            return true;
        }

        if (button == 0 && heldMenuSlot < 0 && menu.getCarried().isEmpty()) {
            for (BackpackFilter filter : BackpackFilter.values()) {
                if (isInsideRect(mouseX, mouseY, filterRect(filter))) {
                    backpackFilter = filter;
                    ProjectYUiSounds.click();
                    return true;
                }
            }
        }

        // Equipment header tabs (gear/stats switch). The equipment panel is
        // replaced by the loot container in loot mode, so the tabs are inert
        // there.
        if (button == 0 && !menu.hasLootContainer()) {
            if (isInsideRect(mouseX, mouseY, gearTabRect())) {
                equipmentStatsTab = false;
                ProjectYUiSounds.click();
                return true;
            }
            if (isInsideRect(mouseX, mouseY, statsTabRect())) {
                equipmentStatsTab = true;
                ProjectYUiSounds.click();
                return true;
            }
        }

        GridEntry targetEntry = entryAt(mouseX, mouseY);
        int[] targetCell = gridCellAt(mouseX, mouseY);
        int targetEquipmentSlot = equipmentSlotAt(mouseX, mouseY);
        int targetLootSlot = lootSlotAt(mouseX, mouseY);

        if (button == 0 && hasShiftDown() && heldMenuSlot < 0 && menu.getCarried().isEmpty()
                && targetEquipmentSlot == ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT
                && !stackAt(targetEquipmentSlot).isEmpty()
                && minecraft != null && minecraft.gameMode != null && minecraft.player != null) {
            if (menu.canEditArtefactEquipment()) {
                minecraft.gameMode.handleInventoryMouseClick(menu.containerId, targetEquipmentSlot,
                        button, ClickType.QUICK_MOVE, minecraft.player);
            } else {
                ProjectYUiSounds.itemDeny();
            }
            return true;
        }

        if (button == 0 && hasShiftDown() && heldMenuSlot < 0 && menu.getCarried().isEmpty()
                && !menu.hasLootContainer() && targetEntry != null
                && targetEntry.stack().getItem() instanceof com.example.examplemod.content.artefact.ArtefactContainerItem) {
            if (menu.canEditArtefactEquipment()) ModNetworking.sendToServer(new EquipInventoryItemPacket(
                    targetEntry.menuSlot(), ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT));
            else ProjectYUiSounds.itemDeny();
            return true;
        }

        boolean altDown = minecraft != null
                && InputConstants.isKeyDown(minecraft.getWindow().getWindow(), GLFW.GLFW_KEY_LEFT_ALT);
        if (button == 1 && altDown && !menu.hasLootContainer() && heldMenuSlot < 0
                && menu.getCarried().isEmpty()
                && targetEquipmentSlot == ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT
                && chamberAt(mouseX, mouseY) >= 0) {
            int chamber = chamberAt(mouseX, mouseY);
            if (chamber >= 0 && menu.canEditArtefactEquipment() && !chamberStack(chamber).isEmpty()) {
                ModNetworking.sendToServer(new MoveArtefactEquipmentPacket(-1, chamber));
                ProjectYUiSounds.click();
            } else if (chamber >= 0 && !menu.canEditArtefactEquipment()) {
                ProjectYUiSounds.itemDeny();
            }
            return true;
        }
        if (button == 0 && heldMenuSlot >= 0 && !menu.hasLootContainer() && !equipmentStatsTab
                && stackAt(heldMenuSlot).getItem() instanceof ArtefactItem
                && isInsideRect(mouseX, mouseY, artefactContainerRect())) {
            ItemStack held = stackAt(heldMenuSlot);
            int chamber = chamberAt(mouseX, mouseY);
            if (chamber < 0) {
                chamber = firstEmptyChamber();
            }
            ItemStack containerStack = stackAt(ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT);
            boolean accepts = containerStack.getItem() instanceof ArtefactContainerItem container
                    && container.accepts(held);
            if (chamber < 0 || !menu.canEditArtefactEquipment() || !accepts) {
                ProjectYUiSounds.itemDeny();
            } else {
                ModNetworking.sendToServer(new MoveArtefactEquipmentPacket(heldMenuSlot, chamber));
                ProjectYUiSounds.click();
                clearHeldItem();
            }
            return true;
        }
        if (button == 1 && menu.getCarried().isEmpty() && targetEntry != null) {
            openContextMenu(targetEntry.menuSlot(), mouseX, mouseY);
            return true;
        }
        if (button == 1 && menu.getCarried().isEmpty() && !menu.hasLootContainer() && targetEquipmentSlot >= 0
                && !contextStackAt(targetEquipmentSlot).isEmpty()) {
            openContextMenu(targetEquipmentSlot, mouseX, mouseY);
            return true;
        }

        if (button == 0 && heldMenuSlot >= 0 && targetLootSlot >= 0) {
            ItemStack moved = stackAt(heldMenuSlot).copy();
            ModNetworking.sendToServer(new TransferInventoryItemPacket(
                    heldMenuSlot, targetLootSlot));
            LootSearchAudio.move(moved);
            clearHeldItem();
            return true;
        }

        if (targetLootSlot >= 0) {
            if (minecraft.gameMode != null && minecraft.player != null) {
                ItemStack carriedBefore = menu.getCarried().copy();
                ItemStack slotBefore = stackAt(targetLootSlot).copy();
                ClickType clickType = hasShiftDown() ? ClickType.QUICK_MOVE : ClickType.PICKUP;
                minecraft.gameMode.handleInventoryMouseClick(
                        menu.containerId, targetLootSlot, button, clickType, minecraft.player);
                playLootSlotSound(carriedBefore, slotBefore, clickType);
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
                ItemStack moved = stackAt(targetEntry.menuSlot()).copy();
                minecraft.gameMode.handleInventoryMouseClick(
                        menu.containerId, targetEntry.menuSlot(), button,
                        ClickType.QUICK_MOVE, minecraft.player);
                LootSearchAudio.move(moved);
            }
            return true;
        }

        if (button == 0 && heldMenuSlot >= 0 && targetCell != null) {
            placeHeldItem(mouseX, mouseY);
            clearHeldItem();
            return true;
        }

        if (button == 0 && heldMenuSlot >= 0 && targetEquipmentSlot >= 0) {
            placeHeldItem(mouseX, mouseY);
            clearHeldItem();
            return true;
        }

        if (button == 0 && menu.getCarried().isEmpty() && targetEntry != null) {
            beginHolding(targetEntry, mouseX, mouseY);
            return true;
        }
        if (button == 0 && !hasShiftDown() && menu.getCarried().isEmpty()
                && targetEquipmentSlot >= 0 && !contextStackAt(targetEquipmentSlot).isEmpty()) {
            heldMenuSlot = targetEquipmentSlot;
            heldCellOffsetX = heldCellOffsetY = 0;
            draggingGridItem = true;
            gridItemDragged = false;
            dragStartX = mouseX;
            dragStartY = mouseY;
            ProjectYUiSounds.itemPickup(contextStackAt(targetEquipmentSlot));
            return true;
        }

        // Equipment and loadout slots retain their specialised container
        // rules. Grid-to-grid movement never enters vanilla's carried-stack
        // state, which removes the hidden-hotbar and packet-order races.
        ItemStack carriedBefore = menu.getCarried().copy();
        int menuSlot = targetEquipmentSlot;
        if (menuSlot < 0 && !menu.getCarried().isEmpty() && targetCell != null) {
            menuSlot = targetEntry == null ? firstEmptyPlayerSlot() : targetEntry.menuSlot();
            if (targetEntry == null && (menuSlot < 0 || !isPlacementAvailable(
                    targetCell[0], targetCell[1], menu.getCarried(), menuSlot))) {
                ProjectYUiSounds.itemDeny();
                return true;
            }
        }
        if (menuSlot >= 0) {
            ClickType clickType = hasShiftDown() ? ClickType.QUICK_MOVE : ClickType.PICKUP;
            if (minecraft.gameMode != null && minecraft.player != null) {
                minecraft.gameMode.handleInventoryMouseClick(
                        menu.containerId, menuSlot, button, clickType, minecraft.player);

                // A normal pickup click changes the vanilla stack location;
                // this second server request pins that stack to the cell the
                // player actually clicked instead of repacking it to the top.
                if (clickType == ClickType.PICKUP && !carriedBefore.isEmpty()) {
                    if (targetCell != null && targetEntry == null && isPlacementAvailable(
                            targetCell[0], targetCell[1], carriedBefore, menuSlot)) {
                        ModNetworking.sendToServer(new SetInventoryGridPositionPacket(
                                menuSlot, targetCell[0], targetCell[1]));
                    }
                }
                playEquipmentSlotSound(carriedBefore, menuSlot);
            }
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && draggingSplitSlider) {
            draggingSplitSlider = false;
            return true;
        }
        if (button == 0 && draggingGridItem) {
            if (gridItemDragged) {
                placeHeldItem(mouseX, mouseY);
                clearHeldItem();
            }
            draggingGridItem = false;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && draggingSplitSlider && choosingSplit && canSplitContextStack()) {
            updateSplitSlider(mouseX);
            return true;
        }
        if (button == 0 && draggingGridItem
                && Math.abs(mouseX - dragStartX) + Math.abs(mouseY - dragStartY) > 3.0D) {
            gridItemDragged = true;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollDelta) {
        if (choosingSplit && canSplitContextStack() && isInside(mouseX, mouseY,
                contextMenuX, contextMenuY, contextMenuX + CONTEXT_MENU_WIDTH, contextMenuY + contextMenuHeight())) {
            splitAmount = Math.max(1, Math.min(contextStackAt(contextMenuSlot).getCount() - 1,
                    splitAmount + (int) Math.signum(scrollDelta)));
            return true;
        }
        if (menu.hasLootContainer() && isInside(mouseX, mouseY,
                EQUIPMENT_LEFT, LOOT_TOP, LOOT_PANEL_RIGHT, LOOT_GRID_BOTTOM)) {
            lootScroll = Math.max(0, Math.min(lootMaxScroll(),
                    lootScroll - (int) Math.signum(scrollDelta) * (lootCellSize() + GRID_GAP)));
            return true;
        }
        if (scrollDelta != 0.0D) {
            int active = menu.getWeaponLoadout().getActiveSlot();
            int direction = scrollDelta < 0.0D ? 1 : -1;
            int target = -1;
            int cycleCount = ProjectYWeaponLoadout.HOTKEY_SLOT_COUNT;
            // The wheel cycles through primary, secondary and hand slots only.
            for (int step = 1; step <= cycleCount; step++) {
                int candidate = active < 0 || active >= cycleCount
                        ? (direction > 0 ? step - 1 : cycleCount - step)
                        : Math.floorMod(active + direction * step, cycleCount);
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
        lootSearchAudio.stop();
        if (playedOpenSound && !playedCloseSound && !menu.hasLootContainer() && !skipBackpackCloseAnimation) {
            playedCloseSound = true;
            ProjectYUiSounds.backpackClose();
        }
        if (BackpackFirstPersonAnimator.ENABLED && !skipBackpackCloseAnimation) {
            BackpackFirstPersonAnimator.startClosing();
        }
        skipBackpackCloseAnimation = false;
        super.onClose();
    }

    @Override
    public void removed() {
        lootSearchAudio.stop();
        if (!playedCloseSound && !menu.hasLootContainer()) {
            ProjectYUiSounds.stopBackpackCue();
        }
        super.removed();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_G) {
            if (contextMenuSlot >= 0) {
                closeContextMenu();
                return true;
            }
            if (menu.getCarried().isEmpty()) {
                int source = heldMenuSlot;
                if (source < 0) {
                    GridEntry hovered = entryAt(lastMouseX, lastMouseY);
                    source = hovered != null ? hovered.menuSlot() : equipmentSlotAt(lastMouseX, lastMouseY);
                }
                if (source >= 0 && !contextStackAt(source).isEmpty()) {
                    ModNetworking.sendToServer(new DropInventoryItemPacket(source));
                    ProjectYUiSounds.itemDrop();
                    clearHeldItem();
                }
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && contextMenuSlot >= 0) {
            closeContextMenu();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && heldMenuSlot >= 0) {
            clearHeldItem();
            return true;
        }
        if (keyCode >= GLFW.GLFW_KEY_3 && keyCode <= GLFW.GLFW_KEY_9) {
            if (contextMenuSlot >= 0) {
                closeContextMenu();
                return true;
            }
            int source = heldMenuSlot;
            if (source < 0 && menu.getCarried().isEmpty()) {
                GridEntry hovered = entryAt(lastMouseX, lastMouseY);
                if (hovered != null) source = hovered.menuSlot();
            }
            if (source >= 0 && menu.getCarried().isEmpty()) {
                int target = ProjectYInventoryMenu.QUICK_SLOT_START + keyCode - GLFW.GLFW_KEY_3;
                ModNetworking.sendToServer(new EquipInventoryItemPacket(source, target));
                ProjectYUiSounds.equipMenuSlot(target);
                clearHeldItem();
                return true;
            }
            if (keyCode != GLFW.GLFW_KEY_3) return true;
        }
        int weaponSlot = InventoryClient.weaponSlotForKey(keyCode);
        if (weaponSlot >= 0 && weaponSlot < ProjectYWeaponLoadout.HOTKEY_SLOT_COUNT) {
            if (contextMenuSlot >= 0) {
                closeContextMenu();
                return true;
            }
            // With a backpack item in hand (or under the cursor) keys 1-2
            // put it into the matching weapon slot.
            int source = -1;
            if (weaponSlot < ProjectYWeaponLoadout.WEAPON_SLOT_COUNT) {
                source = heldMenuSlot;
                if (source < 0) {
                    GridEntry hovered = entryAt(lastMouseX, lastMouseY);
                    if (hovered != null) {
                        source = hovered.menuSlot();
                    }
                }
            }
            if (source >= 0) {
                ModNetworking.sendToServer(new EquipInventoryItemPacket(
                        source, ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT + weaponSlot));
                ProjectYUiSounds.equipMenuSlot(ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT + weaponSlot);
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
        // X mirrors the "take everything" button; it only exists next to an
        // open container, so the plain backpack screen keeps the key free.
        if (keyCode == GLFW.GLFW_KEY_X && menu.hasLootContainer()
                && heldMenuSlot < 0 && menu.getCarried().isEmpty()) {
            if (contextMenuSlot >= 0) {
                closeContextMenu();
                return true;
            }
            requestTakeAllLoot();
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
        drawPanel(graphics, modern, EQUIPMENT_LEFT, EQUIPMENT_TOP, EQUIPMENT_RIGHT, EQUIPMENT_BOTTOM);

        if (equipmentStatsTab) {
            drawArmorStats(graphics, modern);
            return;
        }
        drawArmorCard(graphics, modern, mouseX, mouseY);
        drawNvgCard(graphics, modern, mouseX, mouseY);
        drawArtefactContainerCard(graphics, modern, mouseX, mouseY);

        // These boundaries separate armor, NVG, the two weapon bays and quick access,
        // matching the approved field-panel concept without nested equipment cards.
        int dividerLeft = EQUIPMENT_LEFT + 16;
        int dividerRight = EQUIPMENT_RIGHT - 16;
        graphics.fill(dividerLeft, PRIMARY_WEAPON_TOP - 6, dividerRight,
                PRIMARY_WEAPON_TOP - 5, FieldInventoryTheme.DIVIDER);
        graphics.fill(dividerLeft, SECONDARY_WEAPON_TOP - 6, dividerRight,
                SECONDARY_WEAPON_TOP - 5, FieldInventoryTheme.DIVIDER);
        int quickDividerTop = (SECONDARY_WEAPON_TOP + WEAPON_SLOT_HEIGHT + QUICK_SLOT_LABEL_TOP) / 2;
        graphics.fill(dividerLeft, quickDividerTop, dividerRight,
                quickDividerTop + 1, FieldInventoryTheme.DIVIDER);

        drawWeaponLoadoutSlot(graphics, modern, ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT, 0,
                "ОСНОВНОЕ ОРУЖИЕ", weaponCardRect(0), mouseX, mouseY);
        drawWeaponLoadoutSlot(graphics, modern, ProjectYInventoryMenu.SECONDARY_WEAPON_SLOT, 1,
                "ВТОРОСТЕПЕННОЕ", weaponCardRect(1), mouseX, mouseY);
        drawQuickSlots(graphics, modern, mouseX, mouseY);

    }

    private void drawNavigation(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        if (!menu.hasLootContainer()) {
            drawEquipmentTabs(graphics, modern, mouseX, mouseY);
        }
    }

    /**
     * Header tab chips: "ЭКИПИРОВКА" restores the loadout cards, "СТАТЫ"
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
                selected ? FieldInventoryTheme.SELECTED : hovered ? COLOR_CELL_HOVER : COLOR_CELL, 4.0F);
        if (selected) {
            graphics.fill(rect[0], rect[3] - 2, rect[2], rect[3], COLOR_ACCENT);
        }
        int iconOffset = EQUIPMENT_TAB_ICON_SIZE + EQUIPMENT_TAB_ICON_GAP;
        int contentWidth = iconOffset + font.width(label);
        int contentLeft = rect[0] + (rect[2] - rect[0] - contentWidth) / 2;
        if (icon != null) {
            drawTextureIcon(graphics, icon, 32, 32,
                    contentLeft + EQUIPMENT_TAB_ICON_SIZE / 2,
                    rect[1] + EQUIPMENT_TAB_HEIGHT / 2,
                    EQUIPMENT_TAB_ICON_SIZE, EQUIPMENT_TAB_ICON_SIZE,
                    selected || hovered ? 1.0F : 0.78F);
        } else {
            PdaGlyphs.draw(modern, PdaGlyphs.Icon.ARMOR, contentLeft,
                    rect[1] + (EQUIPMENT_TAB_HEIGHT - EQUIPMENT_TAB_ICON_SIZE) / 2, EQUIPMENT_TAB_ICON_SIZE,
                    selected ? COLOR_ACCENT : COLOR_MUTED);
        }
        drawText(graphics, label, contentLeft + iconOffset,
                rect[1] + (EQUIPMENT_TAB_HEIGHT - font.lineHeight) / 2,
                selected ? COLOR_ACCENT : (hovered ? COLOR_TEXT : COLOR_MUTED));
    }

    private int[] gearTabRect() {
        int gearLeft = EQUIPMENT_LEFT;
        int gearWidth = font.width(TAB_GEAR_LABEL) + EQUIPMENT_TAB_PAD * 2
                + EQUIPMENT_TAB_ICON_SIZE + EQUIPMENT_TAB_ICON_GAP;
        return new int[]{gearLeft, EQUIPMENT_TAB_TOP,
                gearLeft + gearWidth, EQUIPMENT_TAB_TOP + EQUIPMENT_TAB_HEIGHT};
    }

    private int[] statsTabRect() {
        int statsWidth = font.width(TAB_STATS_LABEL) + EQUIPMENT_TAB_PAD * 2
                + EQUIPMENT_TAB_ICON_SIZE + EQUIPMENT_TAB_ICON_GAP;
        int statsLeft = gearTabRect()[2] + EQUIPMENT_TAB_GAP;
        return new int[]{statsLeft, EQUIPMENT_TAB_TOP,
                statsLeft + statsWidth, EQUIPMENT_TAB_TOP + EQUIPMENT_TAB_HEIGHT};
    }

    private void drawArmorStats(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        ItemStack stack = stackAt(ProjectYInventoryMenu.ARMOR_SLOT);
        // The panel must agree with combat: plates raise the bullet fraction shown here.
        ArmorStats stats = com.example.examplemod.armor.ArmorProgression.effective(stack);
        if (stats == null) stats = ArmorStats.none();
        int left = EQUIPMENT_LEFT + 16;
        int right = EQUIPMENT_RIGHT - 16;
        ProtectionVisuals.drawIcon(graphics, ProtectionVisuals.SHIELD, left, EQUIPMENT_TOP + 14, 20, 1.0F);
        drawText(graphics, "ЗАЩИТА ПЕРСОНАЖА", left + 30, EQUIPMENT_TOP + 20, COLOR_TEXT);
        drawText(graphics, "ФИЗИЧЕСКАЯ ЗАЩИТА", left, EQUIPMENT_TOP + 52, COLOR_MUTED);
        int top = EQUIPMENT_TOP + 75;
        for (ProtectionVisuals type : ProtectionVisuals.values()) {
            if (type == ProtectionVisuals.BIO) {
                drawText(graphics, "АНОМАЛЬНЫЕ ВОЗДЕЙСТВИЯ", left, top + 8, COLOR_MUTED);
                top += 33;
            }
            float ratio = type.fraction(stats);
            type.draw(graphics, left + 1, top, 22);
            int textLeft = left + 40;
            String value = Math.round(ratio * 100) + "%";
            int meterRight = right - 38;
            drawText(graphics, type.label.toUpperCase(java.util.Locale.ROOT), textLeft, top + 3, COLOR_TEXT);
            drawText(graphics, value, right - font.width(value), top + 8, COLOR_TEXT);
            graphics.fill(textLeft, top + 20, meterRight, top + 24, COLOR_CHIP);
            int filled = Math.round((meterRight - textLeft) * Math.max(0, Math.min(1, ratio)));
            if (filled > 0) graphics.fill(textLeft, top + 20, textLeft + filled, top + 24, type.color);
            top += 38;
        }
    }
    private void drawQuickSlots(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int keyLeft = EQUIPMENT_LEFT + 16;
        String radialKey = QuickRadialClient.keyLabel();
        int keyWidth = Math.max(16, font.width(radialKey) + 8);
        FieldInventoryTheme.control(modern, keyLeft, QUICK_SLOT_LABEL_TOP - 2,
                keyLeft + keyWidth, QUICK_SLOT_LABEL_TOP + 12, false, false, true);
        drawText(graphics, radialKey, keyLeft + (keyWidth - font.width(radialKey)) / 2,
                QUICK_SLOT_LABEL_TOP + 1, COLOR_ACCENT);
        drawText(graphics, "БЫСТРЫЕ СЛОТЫ", keyLeft + keyWidth + 7, QUICK_SLOT_LABEL_TOP + 1, COLOR_MUTED);

        for (int loadoutSlot = ProjectYWeaponLoadout.QUICK_SLOT_START;
             loadoutSlot < ProjectYWeaponLoadout.SLOT_COUNT; loadoutSlot++) {
            int[] rect = quickSlotRect(loadoutSlot);
            int menuSlot = ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT + loadoutSlot;
            boolean hovered = isInsideRect(mouseX, mouseY, rect);
            boolean active = menu.getWeaponLoadout().getActiveSlot() == loadoutSlot;

            ItemStack stack = displayedLoadoutItem(menuSlot);
            FieldInventoryTheme.cell(modern, rect[0], rect[1], rect[2], rect[3],
                    !stack.isEmpty(), hovered, active);

            if (stack.isEmpty()) {
                continue;
            }
            GlassItemIcons.renderScaled(graphics, font, stack,
                    (rect[0] + rect[2]) / 2, (rect[1] + rect[3]) / 2,
                    cellIconScale(QUICK_SLOT_SIZE + 4));
            ContractItemMarker.drawBadge(graphics, stack, rect[0], rect[1], rect[2], rect[3]);
        }
    }

    private void drawArmorCard(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int[] rect = armorCardRect();
        int centerX = (rect[0] + rect[2]) / 2;
        int centerY = (rect[1] + rect[3]) / 2;
        boolean hovered = isInsideRect(mouseX, mouseY, rect);
        drawEquipmentCard(modern, rect, hovered, false);

        ItemStack stack = stackAt(ProjectYInventoryMenu.ARMOR_SLOT);
        if (stack.isEmpty()) {
            drawTextureIcon(graphics, ICON_EMPTY_ARMOR,
                    ICON_EMPTY_ARMOR_SIZE, ICON_EMPTY_ARMOR_SIZE,
                    centerX, centerY,
                    EQUIPMENT_CARD_HEIGHT - 10, EQUIPMENT_CARD_HEIGHT - 10,
                    hovered ? EMPTY_EQUIPMENT_HOVER_OPACITY : EMPTY_EQUIPMENT_OPACITY);
        } else {
            GlassItemIcons.renderScaled(graphics, font, stack, centerX,
                    centerY, cellIconScale(EQUIPMENT_CARD_HEIGHT - 6), !ArmorConditionDisplay.applies(stack));
            ArmorConditionDisplay.drawBadge(graphics, font, stack, rect[2], rect[3]);
            if (ArmorUpgradeIcon.hasModule(stack)) {
                // Same chevron as the hover card, so the fitted module is visible at a glance.
                ArmorUpgradeIcon.drawBadge(graphics, rect[2] - 3, rect[1] + 3, 12);
            }
        }

    }

    private void drawNvgCard(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int[] rect = nvgCardRect();
        boolean hovered = isInsideRect(mouseX, mouseY, rect);
        ItemStack stack = stackAt(ProjectYInventoryMenu.NVG_SLOT);
        boolean active = !stack.isEmpty() && ProjectYNvgClient.isActive();
        drawEquipmentCard(modern, rect, hovered, active);

        int centerX = (rect[0] + rect[2]) / 2;
        int centerY = (rect[1] + rect[3]) / 2;
        if (stack.isEmpty()) {
            drawTextureIcon(graphics, ICON_EMPTY_NVG,
                    ICON_EMPTY_NVG_SIZE, ICON_EMPTY_NVG_SIZE,
                    centerX, centerY,
                    EQUIPMENT_CARD_HEIGHT - 12, EQUIPMENT_CARD_HEIGHT - 12,
                    hovered ? EMPTY_EQUIPMENT_HOVER_OPACITY : EMPTY_EQUIPMENT_OPACITY);
        } else {
            GlassItemIcons.renderScaled(graphics, font, stack,
                    centerX, centerY, cellIconScale(EQUIPMENT_CARD_HEIGHT - 14));
        }
    }

    private void drawArtefactContainerCard(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int[] rect = artefactContainerRect();
        boolean hovered = isInsideRect(mouseX, mouseY, rect);
        ItemStack stack = stackAt(ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT);
        boolean showChambers = hovered && !stack.isEmpty();
        drawEquipmentCard(modern, rect, hovered, false);
        int centerX = (rect[0] + rect[2]) / 2;
        int centerY = showChambers ? rect[1] + 23 : (rect[1] + rect[3]) / 2;
        if (stack.isEmpty()) {
            drawTextureIcon(graphics, ICON_EMPTY_ARTEFACT_CONTAINER,
                    ICON_EMPTY_ARTEFACT_CONTAINER_SIZE, ICON_EMPTY_ARTEFACT_CONTAINER_SIZE,
                    centerX, centerY,
                    EQUIPMENT_CARD_HEIGHT - 16, EQUIPMENT_CARD_HEIGHT - 16,
                    hovered ? EMPTY_EQUIPMENT_HOVER_OPACITY : EMPTY_EQUIPMENT_OPACITY);
        } else {
            GlassItemIcons.renderScaled(graphics, font, stack,
                    centerX, centerY,
                    cellIconScale(showChambers ? 46 : EQUIPMENT_CARD_WIDTH - 10));
        }
        if (showChambers) {
            drawChambers(graphics, modern, mouseX, mouseY);
        }
    }

    /**
     * The three chamber cells sit inside the hovered container card, below a
     * shrunk container icon, so the ribbon never covers the backpack grid or a
     * neighbouring equipment card.
     */
    private void drawChambers(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int hoveredChamber = chamberAt(mouseX, mouseY);
        boolean editable = menu.canEditArtefactEquipment();
        boolean altDown = minecraft != null
                && InputConstants.isKeyDown(minecraft.getWindow().getWindow(), GLFW.GLFW_KEY_LEFT_ALT);
        int insertTarget = -1;
        if (editable && heldMenuSlot >= 0 && stackAt(heldMenuSlot).getItem() instanceof ArtefactItem) {
            insertTarget = hoveredChamber >= 0 ? hoveredChamber : firstEmptyChamber();
        }
        for (int chamber = 0; chamber < ArtefactProperties.CAPACITY; chamber++) {
            int[] cell = chamberRect(chamber);
            ItemStack stack = chamberStack(chamber);
            boolean selected = (editable && altDown && hoveredChamber == chamber)
                    || insertTarget == chamber;
            FieldInventoryTheme.cell(modern, cell[0], cell[1], cell[2], cell[3],
                    !stack.isEmpty(), hoveredChamber == chamber, selected);
            if (!stack.isEmpty()) {
                GlassItemIcons.renderScaled(graphics, font, stack,
                        (cell[0] + cell[2]) / 2, (cell[1] + cell[3]) / 2,
                        cellIconScale(CHAMBER_CELL_SIZE));
            }
        }
    }

    private int[] chamberRect(int chamber) {
        int[] card = artefactContainerRect();
        int total = ArtefactProperties.CAPACITY * CHAMBER_CELL_SIZE
                + (ArtefactProperties.CAPACITY - 1) * CHAMBER_CELL_GAP;
        int left = (card[0] + card[2] - total) / 2
                + chamber * (CHAMBER_CELL_SIZE + CHAMBER_CELL_GAP);
        int top = card[3] - CHAMBER_CELL_SIZE - 6;
        return new int[]{left, top, left + CHAMBER_CELL_SIZE, top + CHAMBER_CELL_SIZE};
    }

    private int chamberAt(double mouseX, double mouseY) {
        if (!isInsideRect(mouseX, mouseY, artefactContainerRect())) {
            return -1;
        }
        for (int chamber = 0; chamber < ArtefactProperties.CAPACITY; chamber++) {
            if (isInsideRect(mouseX, mouseY, chamberRect(chamber))) {
                return chamber;
            }
        }
        return -1;
    }

    private ItemStack chamberStack(int chamber) {
        ItemStack containerStack = stackAt(ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT);
        if (!(containerStack.getItem() instanceof ArtefactContainerItem)) {
            return ItemStack.EMPTY;
        }
        var contents = ArtefactContainerItem.contents(containerStack);
        return chamber >= 0 && chamber < contents.size() ? contents.get(chamber) : ItemStack.EMPTY;
    }

    private int firstEmptyChamber() {
        for (int chamber = 0; chamber < ArtefactProperties.CAPACITY; chamber++) {
            if (chamberStack(chamber).isEmpty()) {
                return chamber;
            }
        }
        return -1;
    }

    private void drawWeaponLoadoutSlot(GuiGraphics graphics, ExtendedGuiGraphics modern, int menuSlot,
                                       int loadoutIndex, String label, int[] rect,
                                       int mouseX, int mouseY) {
        boolean hovered = isInsideRect(mouseX, mouseY, rect);
        boolean active = menu.getWeaponLoadout().getActiveSlot() == loadoutIndex;

        drawEquipmentCard(modern, rect, hovered, active);

        int badgeX = rect[0] + 7;
        int badgeY = rect[1] + 7;
        String badge = String.valueOf(loadoutIndex + 1);
        FieldInventoryTheme.control(modern, badgeX, badgeY, badgeX + 20, badgeY + 20,
                active, false, true);
        drawText(graphics, badge, badgeX + (20 - font.width(badge)) / 2, badgeY + 6,
                active ? COLOR_ACCENT : COLOR_MUTED);
        drawText(graphics, label, badgeX + 30, badgeY + 6, COLOR_MUTED);

        ItemStack stack = displayedLoadoutItem(menuSlot);
        int centerX = (rect[0] + rect[2]) / 2;
        int centerY = rect[1] + 58;
        if (stack.isEmpty()) {
            ResourceLocation icon = loadoutIndex == 0
                    ? ICON_EMPTY_PRIMARY : ICON_EMPTY_SECONDARY;
            int iconWidth = loadoutIndex == 0
                    ? ICON_EMPTY_PRIMARY_WIDTH : ICON_EMPTY_SECONDARY_WIDTH;
            int iconHeight = loadoutIndex == 0
                    ? ICON_EMPTY_PRIMARY_HEIGHT : ICON_EMPTY_SECONDARY_HEIGHT;
            drawTextureIcon(graphics, icon, iconWidth, iconHeight,
                    centerX, centerY, rect[2] - rect[0] - 32, 44,
                    hovered ? EMPTY_EQUIPMENT_HOVER_OPACITY : EMPTY_EQUIPMENT_OPACITY);
        } else {
            int modelTop = rect[1] + 37;
            int modelBottom = rect[3] - 14;
            GlassItemIcons.renderModel(graphics, font, stack, centerX,
                    (modelTop + modelBottom) / 2, rect[2] - rect[0] - 24,
                    modelBottom - modelTop);
            drawCondition(graphics, stack, rect[0] + 14, rect[3] - 12, rect[2] - 14);
        }
    }

    private void drawEquipmentCard(ExtendedGuiGraphics modern, int[] rect, boolean hovered, boolean active) {
        FieldInventoryTheme.equipment(modern, rect, hovered, active);
    }

    /** Only real item durability is displayed; non-damageable guns have no condition bar. */
    private void drawCondition(GuiGraphics graphics, ItemStack stack, int left, int top, int right) {
        if (stack.isEmpty() || !stack.isDamageableItem()) {
            return;
        }
        float ratio = 1.0F - stack.getDamageValue() / (float) Math.max(1, stack.getMaxDamage());
        graphics.fill(left, top, right, top + 3, COLOR_CELL_BORDER);
        int fill = Math.round((right - left) * Math.max(0.0F, Math.min(1.0F, ratio)));
        if (fill > 0) {
            int color = ratio >= 0.75F ? COLOR_ACCENT
                    : ratio >= 0.50F ? 0xFFD4A34A
                    : ratio >= 0.25F ? 0xFFD4743A
                    : 0xFFC94A4A;
            graphics.fill(left, top, left + fill, top + 3, color);
        }
    }

    private void drawLootContainer(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   int mouseX, int mouseY) {
        int slotCount = menu.getLootSlotCount();
        drawPanel(graphics, modern, EQUIPMENT_LEFT, EQUIPMENT_TOP, LOOT_PANEL_RIGHT,
                takeAllButtonRect()[3] + 16);
        drawLootHeader(graphics, modern, mouseX, mouseY);

        boolean searching = lootSearchPhase == LootSearchPhase.SEARCHING;

        graphics.enableScissor((int) Math.floor(originX + lootGridLeft() * layoutScale),
                (int) Math.floor(originY + LOOT_TOP * layoutScale),
                (int) Math.ceil(originX + (lootGridLeft() + lootGridWidth()) * layoutScale),
                (int) Math.ceil(originY + lootGridBottom() * layoutScale));
        try {
            // Keep the grid for unrevealed/empty cells, without drawing its
            // subdivisions through a revealed translucent multi-cell card.
            for (int row = 0; row < lootRows(); row++) {
                for (int column = 0; column < lootColumns(); column++) {
                    if (!lootLayout.hasSlotAt(column, row)) continue;
                    if (revealedLootCell(column, row)) continue;
                    int left = lootCellLeft(column);
                    int top = lootCellTop(row);
                    int size = lootCellSize();
                    if (top + size <= LOOT_TOP || top >= lootGridBottom()) {
                        continue;
                    }
                    drawEmptyCell(modern, left, top, left + size, top + size, searching);
                }
            }

            if (lootLayout.hasOverflow()) {
                drawText(graphics, "ПЕРЕПОЛНЕНИЕ", lootGridLeft(),
                        lootCellTop(lootLayout.capacityRows()) + 8, COLOR_ACCENT);
            }
            // Revealed stacks stay interactive while the rest of the profile
            // is still moving; the scan is a reveal, not an input lock.
            for (int slot = 0; slot < slotCount; slot++) {
                ItemStack stack = stackAt(menu.getLootSlotStart() + slot);
                if (stack.isEmpty() || !lootSlotRevealed(slot)) {
                    continue;
                }
                drawRevealedLootStack(graphics, modern, slot, mouseX, mouseY);
            }
        } finally {
            graphics.disableScissor();
        }

        if (lootMaxScroll() > 0) {
            int trackX = LOOT_PANEL_RIGHT - 10;
            int trackHeight = lootGridBottom() - LOOT_TOP;
            int thumbHeight = Math.max(18, trackHeight * trackHeight / lootContentHeight());
            int thumbTop = LOOT_TOP + (trackHeight - thumbHeight) * lootScroll / lootMaxScroll();
            graphics.fill(trackX, LOOT_TOP, trackX + 2, lootGridBottom(), COLOR_CHIP);
            graphics.fill(trackX, thumbTop, trackX + 2, thumbTop + thumbHeight, COLOR_ACCENT_SOFT);
        }
        drawTakeAllButton(graphics, modern, mouseX, mouseY);
    }

    private boolean revealedLootCell(int column, int row) {
        for (int slot = 0; slot < lootLayout.slots().size(); slot++) {
            LootGridLayout.Cell cell = lootLayout.slots().get(slot);
            if (column >= cell.x() && column < cell.x() + cell.width()
                    && row >= cell.y() && row < cell.y() + cell.height()
                    && lootSlotRevealed(slot)
                    && !stackAt(menu.getLootSlotStart() + slot).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static float clamp01(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    private float lootProgress() {
        return clamp01((lootSearchTicks + animPartialTick) / Math.max(1, lootSearchDuration));
    }

    private void drawLootHeader(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                int mouseX, int mouseY) {
        String title = menu.getLootTitle().getString().trim();
        // Bodies created before this change can still carry the old prefix.
        if (title.startsWith("Тело // ")) {
            title = title.substring("Тело // ".length()).trim();
        }
        LootNpcIdentity identity = menu.getLootNpcIdentity();
        int accent = identity == null ? menu.getLootKind().accent() : COLOR_ACCENT;

        if (identity == null) {
            drawLootEmblem(modern, accent);
        }
        drawLootCloseButton(modern, mouseX, mouseY);

        int textLeft = identity == null ? LOOT_HEADER_TEXT_LEFT : LOOT_HEADER_EMBLEM_LEFT;
        int textRight = LOOT_PANEL_RIGHT - 16;
        String heading = identity == null ? lootHeading(title) : factionTitle(identity.faction());
        int headingWidth = (int) Math.floor(
                (lootCloseButtonRect()[0] - 8 - textLeft) / LOOT_HEADER_TITLE_SCALE);
        drawScaledLootText(graphics, fitText(heading, headingWidth),
                textLeft, LOOT_HEADER_TITLE_TOP, LOOT_HEADER_TITLE_SCALE, COLOR_TEXT);

        boolean searching = lootSearchPhase == LootSearchPhase.SEARCHING;
        if (searching) {
            drawScaledLootText(graphics, "Обыск", textLeft, LOOT_HEADER_META_TOP,
                    LOOT_HEADER_META_SCALE, accent);
            String percent = Math.round(lootProgress() * 100.0F) + "%";
            int percentWidth = (int) Math.ceil(font.width(percent) * LOOT_HEADER_META_SCALE);
            drawScaledLootText(graphics, percent, textRight - percentWidth,
                    LOOT_HEADER_META_TOP, LOOT_HEADER_META_SCALE, COLOR_MUTED);
            drawLootSearchMeter(modern, textLeft, textRight, accent);
        } else if (identity == null) {
            drawScaledLootText(graphics, itemCountLabel(menu.countLootItems()),
                    textLeft, LOOT_HEADER_META_TOP, LOOT_HEADER_META_SCALE, COLOR_MUTED);
        } else {
            // The plain rank title shares the row with the item count.
            String rank = identity.rankTitle().isEmpty() ? "—" : identity.rankTitle();
            String count = itemCountLabel(menu.countLootItems());
            int countWidth = (int) Math.ceil(font.width(count) * LOOT_HEADER_META_SCALE);
            int rankMax = (int) Math.floor(
                    (textRight - countWidth - 12 - textLeft) / LOOT_HEADER_META_SCALE);
            drawScaledLootText(graphics, fitText(rank, rankMax), textLeft,
                    LOOT_HEADER_META_TOP, LOOT_HEADER_META_SCALE, COLOR_MUTED);
            drawScaledLootText(graphics, count, textRight - countWidth,
                    LOOT_HEADER_META_TOP, LOOT_HEADER_META_SCALE, COLOR_MUTED);
        }
    }

    /** Ordinary containers retain their kind icon. NPC headers use text only. */
    private void drawLootEmblem(ExtendedGuiGraphics modern, int accent) {
        int left = LOOT_HEADER_EMBLEM_LEFT;
        int top = LOOT_HEADER_EMBLEM_TOP;
        if (menu.getLootKind() == LootContainerKind.BODY) {
            modern.pose().pushPose();
            try {
                modern.pose().translate(left, top, 0);
                float scale = LOOT_HEADER_EMBLEM_SIZE / 20.0F;
                modern.pose().scale(scale, scale, 1);
                FactionHudGlyphs.draw(modern, Faction.STALKER, 0, 0, accent);
            } finally {
                modern.pose().popPose();
            }
            return;
        }
        PdaGlyphs.draw(modern, lootKindIcon(), left, top, LOOT_HEADER_EMBLEM_SIZE, accent);
    }

    private int[] lootCloseButtonRect() {
        int right = LOOT_PANEL_RIGHT - 12;
        int top = EQUIPMENT_TOP + 10;
        return new int[]{right - 24, top, right, top + 24};
    }

    private void drawLootCloseButton(ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int[] rect = lootCloseButtonRect();
        boolean hovered = isInsideRect(mouseX, mouseY, rect);
        if (hovered) {
            roundRect(modern, rect[0], rect[1], rect[2], rect[3], COLOR_CELL_HOVER, 3.0F);
        }
        int color = hovered ? COLOR_ACCENT : COLOR_MUTED;
        FieldHudArt.line(modern, rect[0] + 7, rect[1] + 7,
                rect[2] - 7, rect[3] - 7, 1.4F, color);
        FieldHudArt.line(modern, rect[2] - 7, rect[1] + 7,
                rect[0] + 7, rect[3] - 7, 1.4F, color);
    }

    private PdaGlyphs.Icon lootKindIcon() {
        return switch (menu.getLootKind()) {
            case BACKPACK -> PdaGlyphs.Icon.ALL_ITEMS;
            case BODY -> PdaGlyphs.Icon.HOODED;
            case SAFE -> PdaGlyphs.Icon.TARGET;
            case MUTANT -> PdaGlyphs.Icon.CLAWS;
            default -> PdaGlyphs.Icon.CRATE;
        };
    }

    private String lootHeading(String title) {
        if (title.isEmpty() || title.equalsIgnoreCase("КОНТЕЙНЕР")) {
            return switch (menu.getLootKind()) {
                case BACKPACK -> "РЮКЗАК";
                case BODY -> "ТЕЛО";
                case SAFE -> "СЕЙФ";
                case MUTANT -> "ОСТАНКИ";
                default -> "КОНТЕЙНЕР";
            };
        }
        return title;
    }

    private static String factionTitle(Faction faction) {
        if (faction == Faction.STALKER) {
            return "ОДИНОЧКИ";
        }
        if (faction == Faction.NONE) {
            return "НЕИЗВЕСТНО";
        }
        return faction.title().toUpperCase(java.util.Locale.ROOT);
    }

    /** One scan readout only: a compact meter under the header status row. */
    private void drawLootSearchMeter(ExtendedGuiGraphics modern, int left, int right, int accent) {
        int top = LOOT_HEADER_METER_TOP;
        modern.setColor(COLOR_CELL_BORDER);
        modern.fillRoundRect(left, top, right, top + LOOT_HEADER_METER_HEIGHT,
                LOOT_HEADER_METER_HEIGHT / 2.0F);
        int width = right - left;
        int filled = Math.round(width * lootProgress());
        if (filled > 0) {
            modern.setColor(accent);
            modern.fillRoundRect(left, top, left + Math.max(LOOT_HEADER_METER_HEIGHT, filled),
                    top + LOOT_HEADER_METER_HEIGHT, LOOT_HEADER_METER_HEIGHT / 2.0F);
        }
    }

    /** Russian plural form, because a fixed "предметов" reads badly at 1 and 3. */
    private static String itemCountLabel(int count) {
        if (count <= 0) {
            return "Пусто";
        }
        int lastTwo = count % 100;
        int last = count % 10;
        String word;
        if (last == 1 && lastTwo != 11) {
            word = "предмет";
        } else if (last >= 2 && last <= 4 && (lastTwo < 12 || lastTwo > 14)) {
            word = "предмета";
        } else {
            word = "предметов";
        }
        return count + " " + word;
    }

    private void drawScaledLootText(GuiGraphics graphics, String text, int x, int y,
                                    float scale, int color) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0);
            graphics.pose().scale(scale, scale, 1);
            drawText(graphics, text, 0, 0, color);
        } finally {
            graphics.pose().popPose();
        }
    }

    /** One loot cell with its stack settling in right after being revealed. */
    private void drawRevealedLootStack(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                       int slot, int mouseX, int mouseY) {
        ItemStack stack = stackAt(menu.getLootSlotStart() + slot);
        int[] rect = lootSlotRect(slot);
        int left = rect[0];
        int top = rect[1];
        int right = rect[2];
        int bottom = rect[3];
        if (bottom <= LOOT_TOP || top >= lootGridBottom()) {
            return;
        }
        boolean hovered = lootSlotAt(mouseX, mouseY) == menu.getLootSlotStart() + slot;
        // Slots filled after the reveal (e.g. items moved in later) just
        // render settled instead of popping.
        Integer revealedAt = lootRevealTick.get(slot);
        float pop = revealedAt == null ? 1.0F
                : Math.min(1.0F, (lootScreenTicks - revealedAt + animPartialTick) / LOOT_POP_TICKS);
        // The stack settles instead of bouncing: a short ease-out keeps the
        // arrival readable without a springy overshoot.
        float eased = 1.0F - (1.0F - pop) * (1.0F - pop) * (1.0F - pop);
        float scale = 0.9F + 0.1F * eased;
        boolean settling = pop < 1.0F;

        FieldInventoryTheme.cell(modern, left, top, right, bottom, true, hovered, settling);

        drawGridStack(graphics, modern, stack, left, top, right, bottom, scale);
        ContractItemMarker.drawBadge(graphics, stack, left, top, right, bottom);
    }

    private void drawInventoryGrid(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int panelLeft = backpackPanelLeft();
        int cell = gridCellSize();
        drawPanel(graphics, modern, panelLeft, GRID_PANEL_TOP, GRID_PANEL_RIGHT, GRID_PANEL_BOTTOM);
        drawPanelHeader(graphics, panelLeft, GRID_PANEL_RIGHT, GRID_PANEL_TOP, GRID_TITLE);

        drawFilters(graphics, modern, mouseX, mouseY);
        drawSortButton(graphics, modern, mouseX, mouseY);
        drawBalance(graphics);

        GridEntry hoveredEntry = entryAt(mouseX, mouseY);
        GridEntry pointerEntry = gridEntryAt(mouseX, mouseY);
        for (int row = 0; row < GRID_ROWS; row++) {
            for (int column = 0; column < GRID_COLUMNS; column++) {
                if (occupiedCell(column, row)) {
                    continue;
                }
                int x = cellLeft(column);
                int y = cellTop(row);
                boolean hoveredCell = pointerEntry == null
                        && isInside(mouseX, mouseY, x, y, x + cell, y + cell);
                if (hoveredCell) {
                    FieldInventoryTheme.cell(modern, x, y, x + cell, y + cell,
                            false, true, false);
                } else {
                    drawEmptyCell(modern, x, y, x + cell, y + cell);
                }
            }
        }

        for (GridEntry entry : entries) {
            int left = cellLeft(entry.x());
            int top = cellTop(entry.y());
            int right = cellLeft(entry.x() + entry.width() - 1) + cell;
            int bottom = cellTop(entry.y() + entry.height() - 1) + cell;
            boolean matches = backpackFilter.matches(entry.stack());
            boolean hovered = hoveredEntry == entry;
            boolean held = entry.menuSlot() == heldMenuSlot;
            FieldInventoryTheme.cell(modern, left, top, right, bottom, true, hovered, held);

            drawGridStack(graphics, modern, entry.stack(), left, top, right, bottom, 1.0F);
            ContractItemMarker.drawBadge(graphics, entry.stack(), left, top, right, bottom);
            if (!matches) {
                // Keep the occupied footprint recognizable instead of making
                // excluded stacks look like free drop targets.
                graphics.pose().pushPose();
                graphics.pose().translate(0.0F, 0.0F, 250.0F);
                roundRect(modern, left, top, right, bottom, 0xD61A2125, 4.0F);
                graphics.pose().popPose();
            }
        }

        drawHeldPlacementPreview(graphics, mouseX, mouseY);

    }

    private void drawEmptyCell(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        drawEmptyCell(modern, left, top, right, bottom, false);
    }

    private void drawEmptyCell(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                               boolean dimmed) {
        int fill = dimmed ? withAlpha(COLOR_CELL, 0x0C) : COLOR_CELL;
        int border = dimmed ? withAlpha(COLOR_CELL_BORDER, 0x24) : COLOR_CELL_BORDER;
        roundRect(modern, left + 1, top + 1, right - 1, bottom - 1, fill, 3.5F);
        modern.setColor(border);
        modern.setStrokeWidth(0.55F);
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

    private void drawFilters(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        boolean disabled = heldMenuSlot >= 0 || !menu.getCarried().isEmpty();
        for (BackpackFilter filter : BackpackFilter.values()) {
            int[] rect = filterRect(filter);
            boolean selected = backpackFilter == filter;
            boolean hovered = !disabled && isInsideRect(mouseX, mouseY, rect);
            FieldInventoryTheme.control(modern, rect[0], rect[1], rect[2], rect[3],
                    selected, hovered, !disabled);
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
            // Ammo is identified by the pack itself: use the whole cell for the
            // sprite and lay the caliber strip over its open top. Keeping the
            // old reserved stripe left the box at roughly half the cell size.
            int iconSize = Math.max(16, Math.min(right - left, bottom - top) - 10);
            GlassItemIcons.renderScaled(graphics, font, stack.copyWithCount(1),
                    iconX, (top + bottom) / 2, iconSize / 16.0F * popScale);
            graphics.renderItemDecorations(font, stack, right - 20, bottom - 20);
        } else if (right - left <= LOOT_MAX_CELL && bottom - top <= LOOT_MAX_CELL) {
            GlassItemIcons.renderScaled(graphics, font, stack, iconX, iconY,
                    cellIconScale(Math.min(right - left, bottom - top)) * popScale, !ArmorConditionDisplay.applies(stack));
        } else {
            GlassItemIcons.renderModel(graphics, font, stack, iconX, iconY,
                    Math.max(1, Math.round((right - left - 14) * popScale)),
                    Math.max(1, Math.round((iconBottom - iconTop) * popScale)), !ArmorConditionDisplay.applies(stack));
        }
        ArmorConditionDisplay.drawBadge(graphics, font, stack, right, bottom);
        if (!caliber.isEmpty()) {
            roundRect(modern, left + 3, top + 3, right - 3, top + 14, 0xE0182025, 3.0F);
            float textScale = Math.min(1.0F, (right - left - 10) / (float) Math.max(1, font.width(caliber)));
            graphics.pose().pushPose();
            graphics.pose().translate(iconX, top + 5, 200.0F);
            graphics.pose().scale(textScale, textScale, 1.0F);
            drawText(graphics, caliber, -font.width(caliber) / 2, 0, COLOR_TEXT);
            graphics.pose().popPose();
        }
    }

    /** Balance shares the header with the title; the second row is reserved for actions. */
    private void drawBalance(GuiGraphics graphics) {
        String money = formatRoubles(menu.getRoubles()) + " ₽";
        String label = "БАЛАНС";
        int moneyX = backpackPanelLeft() + 16 + Math.round(font.width(GRID_TITLE) * 1.5F) + 42;
        drawScaledLootText(graphics, label, moneyX, GRID_PANEL_TOP + 8, 0.75F, COLOR_MUTED);
        drawScaledLootText(graphics, money, moneyX, GRID_PANEL_TOP + 19, 1.2F, COLOR_TEXT);
        graphics.fill(moneyX - 20, GRID_PANEL_TOP + 8, moneyX - 19,
                GRID_PANEL_TOP + 31, FieldInventoryTheme.DIVIDER);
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
                                int mouseX, int mouseY) {
        int[] rect = sortButtonRect();
        boolean disabled = heldMenuSlot >= 0 || !menu.getCarried().isEmpty();
        boolean hovered = !disabled && isInsideRect(mouseX, mouseY, rect);
        FieldInventoryTheme.control(modern, rect[0], rect[1], rect[2], rect[3],
                false, hovered, !disabled);
        int keyX = rect[0] + 7;
        int textY = rect[1] + 9;
        FieldInventoryTheme.control(modern, keyX - 3, rect[1] + 5,
                keyX + font.width(SORT_KEY) + 3, rect[3] - 5,
                false, false, !disabled);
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

    private static final String TAKE_ALL_KEY = "X";
    private static final String TAKE_ALL_LABEL = "Забрать всё";

    private int[] takeAllButtonRect() {
        int top = lootGridBottom() + 12;
        return new int[]{lootGridLeft(), top, lootGridLeft() + lootGridWidth(), top + 32};
    }

    /**
     * One action for the whole container. While the search runs the button
     * stays dimmed and ignores clicks; the single scan meter lives in the
     * header, so the action itself never repeats that progress.
     */
    private void drawTakeAllButton(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   int mouseX, int mouseY) {
        int[] rect = takeAllButtonRect();
        boolean ready = lootSearchStarted && lootSearchPhase == LootSearchPhase.DONE && lootHasItems()
                && heldMenuSlot < 0 && menu.getCarried().isEmpty() && contextMenuSlot < 0;
        boolean hovered = ready && isInsideRect(mouseX, mouseY, rect);
        FieldInventoryTheme.control(modern, rect[0], rect[1], rect[2], rect[3],
                ready, hovered, ready);
        int keyWidth = Math.max(20, font.width(TAKE_ALL_KEY) + 10);
        int textY = rect[1] + (rect[3] - rect[1] - 9) / 2;
        int groupWidth = keyWidth + 10 + font.width(TAKE_ALL_LABEL);
        int startX = rect[0] + (rect[2] - rect[0] - groupWidth) / 2;
        FieldInventoryTheme.control(modern, startX, rect[1] + 6, startX + keyWidth,
                rect[3] - 6, false, false, ready);
        drawText(graphics, TAKE_ALL_KEY, startX + (keyWidth - font.width(TAKE_ALL_KEY)) / 2, textY,
                ready ? COLOR_TEXT : COLOR_DIM);
        drawText(graphics, TAKE_ALL_LABEL, startX + keyWidth + 10, textY,
                !ready ? COLOR_DIM : COLOR_TEXT);
    }

    private boolean lootHasItems() {
        for (int slot = 0; slot < menu.getLootSlotCount(); slot++) {
            if (!stackAt(menu.getLootSlotStart() + slot).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private void requestTakeAllLoot() {
        if (!menu.hasLootContainer() || !lootSearchStarted
                || lootSearchPhase != LootSearchPhase.DONE
                || !lootHasItems() || heldMenuSlot >= 0 || !menu.getCarried().isEmpty()
                || contextMenuSlot >= 0) {
            return;
        }
        ModNetworking.sendToServer(new TakeAllLootPacket(menu.containerId));
        ProjectYUiSounds.itemPlace();
        closeLootAfterTakeAll = true;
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
            int height = contextMenuHeight();
            boolean readable = RaidIntelData.hasIntel(stack);
            FieldInventoryTheme.panel(graphics, modern, contextMenuX, contextMenuY,
                    contextMenuX + CONTEXT_MENU_WIDTH, contextMenuY + height);
            if (choosingSplit && canSplitContextStack()) {
                drawSplitChooser(graphics, modern, mouseX, mouseY, stack.getCount());
                return;
            }
            int row = 0;
            if (readable) {
                drawContextRow(graphics, modern, mouseX, mouseY, row++,
                        Component.translatable("ui.examplemod.intel.read").getString(), false);
            }
            if (canOpenContextItem()) {
                drawContextRow(graphics, modern, mouseX, mouseY, row++,
                        Component.translatable("ui.examplemod.inventory.open_case").getString(), false);
            }
            if (canUseContextItem()) {
                drawContextRow(graphics, modern, mouseX, mouseY, row++,
                        Component.translatable("ui.examplemod.inventory.use_item").getString(), false);
            }
            if (canPlaceContextItem()) {
                drawContextRow(graphics, modern, mouseX, mouseY, row++,
                        Component.translatable("ui.examplemod.inventory.place").getString(), false);
            }
            if (canSplitContextStack()) {
                drawContextRow(graphics, modern, mouseX, mouseY, row++,
                        Component.translatable("ui.examplemod.inventory.split").getString(), false);
            }
            drawContextRow(graphics, modern, mouseX, mouseY, row,
                    stack.getCount() > 1 ? "ВЫБРОСИТЬ СТАК" : "ВЫБРОСИТЬ", true);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawSplitChooser(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                  int mouseX, int mouseY, int count) {
        splitAmount = Math.max(1, Math.min(count - 1, splitAmount));
        String label = Component.translatable("ui.examplemod.inventory.split_amount").getString();
        drawText(graphics, label, contextMenuX + 10, contextMenuY + 12, COLOR_MUTED);
        String value = splitAmount + " / " + count;
        drawText(graphics, value, contextMenuX + CONTEXT_MENU_WIDTH - 10 - font.width(value),
                contextMenuY + 12, COLOR_TEXT);
        int left = contextMenuX + 38;
        int right = contextMenuX + CONTEXT_MENU_WIDTH - 38;
        int center = contextMenuY + 58;
        roundRect(modern, left, center - 2, right, center + 2, COLOR_CELL_BORDER, 2.0F);
        int knob = left + (int) Math.round((right - left) * ((double) (splitAmount - 1) / Math.max(1, count - 2)));
        roundRect(modern, left, center - 2, Math.max(left + 1, knob), center + 2, COLOR_ACCENT_SOFT, 2.0F);
        roundRect(modern, knob - 5, center - 7, knob + 5, center + 7, COLOR_ACCENT, 4.0F);
        drawSplitStep(graphics, modern, mouseX, mouseY, contextMenuX + 9, "−");
        drawSplitStep(graphics, modern, mouseX, mouseY, contextMenuX + CONTEXT_MENU_WIDTH - 31, "+");
        int top = contextMenuY + 77;
        boolean hovered = isInside(mouseX, mouseY, contextMenuX + 7, top,
                contextMenuX + CONTEXT_MENU_WIDTH - 7, top + 30);
        FieldInventoryTheme.control(modern, contextMenuX + 7, top,
                contextMenuX + CONTEXT_MENU_WIDTH - 7, top + 30, false, hovered, true);
        String confirm = Component.translatable("ui.examplemod.inventory.split").getString();
        drawText(graphics, confirm, contextMenuX + (CONTEXT_MENU_WIDTH - font.width(confirm)) / 2,
                top + 11, hovered ? COLOR_ACCENT : COLOR_TEXT);
    }

    private void drawSplitStep(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               int mouseX, int mouseY, int left, String label) {
        int top = contextMenuY + 47;
        boolean hovered = isInside(mouseX, mouseY, left, top, left + 22, top + 22);
        FieldInventoryTheme.control(modern, left, top, left + 22, top + 22,
                false, hovered, true);
        drawText(graphics, label, left + (22 - font.width(label)) / 2, top + 7,
                hovered ? COLOR_ACCENT : COLOR_TEXT);
    }

    private boolean splitSliderContains(double mouseX, double mouseY) {
        return isInside(mouseX, mouseY, contextMenuX + 33, contextMenuY + 47,
                contextMenuX + CONTEXT_MENU_WIDTH - 33, contextMenuY + 69);
    }

    private void updateSplitSlider(double mouseX) {
        int max = contextStackAt(contextMenuSlot).getCount() - 1;
        double fraction = Math.max(0.0D, Math.min(1.0D,
                (toDesignX(mouseX) - (contextMenuX + 38)) / (CONTEXT_MENU_WIDTH - 76)));
        splitAmount = 1 + (int) Math.round(fraction * (max - 1));
    }

    private void drawContextRow(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                int mouseX, int mouseY, int row, String label, boolean danger) {
        int left = contextMenuX + 7;
        int top = contextMenuY + CONTEXT_ACTION_TOP + row * CONTEXT_ROW_STEP;
        int right = contextMenuX + CONTEXT_MENU_WIDTH - 7;
        boolean hovered = contextRowContains(mouseX, mouseY, row);
        FieldInventoryTheme.control(modern, left, top, right, top + CONTEXT_ROW_HEIGHT,
                false, hovered, true);
        drawText(graphics, label, left + 10, top + 11,
                danger ? COLOR_DANGER : hovered ? COLOR_ACCENT : COLOR_TEXT);
    }

    private boolean contextRowContains(double mouseX, double mouseY, int row) {
        int top = contextMenuY + CONTEXT_ACTION_TOP + row * CONTEXT_ROW_STEP;
        return isInside(mouseX, mouseY, contextMenuX + 7, top,
                contextMenuX + CONTEXT_MENU_WIDTH - 7, top + CONTEXT_ROW_HEIGHT);
    }

    private boolean canSplitContextStack() {
        return contextMenuSlot >= 0 && contextMenuSlot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT
                && contextStackAt(contextMenuSlot).getCount() > 1 && menu.getCarried().isEmpty();
    }

    private void renderFloatingStack(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        ItemStack floating = heldMenuSlot >= 0 ? contextStackAt(heldMenuSlot) : menu.getCarried();
        if (!floating.isEmpty()) {
            InventoryItemSize size = InventoryItemSize.resolve(floating);
            int cell = gridCellSize();
            int stride = cell + GRID_GAP;
            int width = size.width() * stride - GRID_GAP;
            int height = size.height() * stride - GRID_GAP;
            int x = Math.round((mouseX - originX) / layoutScale);
            int y = Math.round((mouseY - originY) / layoutScale);
            // Match the backpack footprint and keep the grabbed cell under
            // the pointer, just as heldPlacementAt does for the drop preview.
            int left = x - cell / 2 - (heldMenuSlot >= 0 ? heldCellOffsetX * stride : 0);
            int top = y - cell / 2 - (heldMenuSlot >= 0 ? heldCellOffsetY * stride : 0);
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 400.0F);
            try {
                roundRect(modern, left + 2, top + 3, left + width + 2, top + height + 3,
                        COLOR_SHELL_SHADOW, 4.0F);
                FieldInventoryTheme.cell(modern, left, top, left + width, top + height,
                        true, false, true);
                drawGridStack(graphics, modern, floating, left, top, left + width, top + height, 1.0F);
                ContractItemMarker.drawBadge(graphics, floating, left, top, left + width, top + height);
            } finally {
                graphics.pose().popPose();
            }
        }
    }

    private void drawHeldPlacementPreview(GuiGraphics graphics, int mouseX, int mouseY) {
        int[] placement = heldPlacementAt(mouseX, mouseY);
        ItemStack held = contextStackAt(heldMenuSlot);
        if (heldMenuSlot >= ProjectYInventoryMenu.ARMOR_SLOT || placement == null || held.isEmpty()) {
            return;
        }
        InventoryItemSize size = InventoryItemSize.resolve(held);
        boolean valid = canPlaceOrSwap(placement[0], placement[1], heldMenuSlot);
        int color = valid ? withAlpha(COLOR_ACCENT, 0xCC) : 0xCCB84B45;
        int left = cellLeft(placement[0]);
        int top = cellTop(placement[1]);
        int right = cellLeft(placement[0] + size.width() - 1) + gridCellSize();
        int bottom = cellTop(placement[1] + size.height() - 1) + gridCellSize();
        graphics.fill(left + 2, top + 2, right - 2, bottom - 2,
                valid ? withAlpha(COLOR_ACCENT, 0x28) : 0x28B84B45);
        graphics.fill(left, top, right, top + 2, color);
        graphics.fill(left, bottom - 2, right, bottom, color);
        graphics.fill(left, top, left + 2, bottom, color);
        graphics.fill(right - 2, top, right, bottom, color);
    }

    private void drawPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           int left, int top, int right, int bottom) {
        FieldInventoryTheme.panel(graphics, modern, left, top, right, bottom);
    }

    private void drawPanelHeader(GuiGraphics graphics, int left, int right, int top, String title) {
        drawScaledLootText(graphics, title, left + 16, top + 13, 1.5F, COLOR_TEXT);
        graphics.fill(left + 16, top + 38, right - 16, top + 39, FieldInventoryTheme.DIVIDER);
    }

    /** Draws a softly filtered equipment icon while preserving its aspect ratio. */
    private void drawTextureIcon(GuiGraphics graphics, ResourceLocation texture,
                                 int textureWidth, int textureHeight,
                                 int centerX, int centerY, int maxWidth, int maxHeight,
                                 float opacity) {
        float scale = Math.min(maxWidth / (float) textureWidth,
                maxHeight / (float) textureHeight);
        int width = Math.max(1, Math.round(textureWidth * scale));
        int height = Math.max(1, Math.round(textureHeight * scale));
        SmoothGuiTextures.draw(graphics, texture, opacity, () ->
                graphics.blit(texture, centerX - width / 2, centerY - height / 2,
                        width, height, 0.0F, 0.0F,
                        textureWidth, textureHeight, textureWidth, textureHeight));
    }

    private float cellIconScale(int cellSize) {
        return Math.max(1.0F, (cellSize - 12) / 16.0F);
    }

    private String fitText(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text;
        }
        return font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("…"))) + "…";
    }

    private List<GridEntry> buildEntries() {
        List<GridEntry> result = new ArrayList<>();
        List<Integer> order = new ArrayList<>();
        Map<Integer, InventoryItemSize> sizes = new HashMap<>();
        for (int menuSlot = 0; menuSlot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT; menuSlot++) {
            if (isActiveWeaponHotbarSlot(menuSlot)) {
                continue;
            }
            ItemStack stack = stackAt(menuSlot);
            if (stack.isEmpty()) {
                continue;
            }
            order.add(menuSlot);
            sizes.put(menuSlot, InventoryItemSize.resolve(stack));
        }
        Map<Integer, ProjectYInventoryLayout.Placement> positions =
                ProjectYInventoryLayout.normalizeLayout(order, sizes, menu.getLayout());
        menu.applyLayout(positions);
        for (int menuSlot : order) {
            var position = positions.get(menuSlot);
            if (position != null) {
                InventoryItemSize size = sizes.get(menuSlot);
                result.add(new GridEntry(menuSlot, stackAt(menuSlot), position.x(), position.y(),
                        size.width(), size.height()));
            }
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

    private GridEntry entryAt(double mouseX, double mouseY) {
        GridEntry entry = gridEntryAt(mouseX, mouseY);
        return entry != null && backpackFilter.matches(entry.stack()) ? entry : null;
    }

    private GridEntry gridEntryAt(double mouseX, double mouseY) {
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
        backpackFilter = BackpackFilter.ALL;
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
        ProjectYUiSounds.itemPickup(stackAt(entry.menuSlot()));
    }

    private void placeHeldItem(double mouseX, double mouseY) {
        int equipment = equipmentSlotAt(mouseX, mouseY);
        if (equipment >= 0) {
            if (equipment == ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT
                    && (!menu.canEditArtefactEquipment() || !(stackAt(heldMenuSlot).getItem()
                            instanceof com.example.examplemod.content.artefact.ArtefactContainerItem))) {
                ProjectYUiSounds.itemDeny();
                return;
            }
            if (equipment != heldMenuSlot) {
                ModNetworking.sendToServer(new EquipInventoryItemPacket(heldMenuSlot, equipment));
                ProjectYUiSounds.equipMenuSlot(equipment);
            }
            return;
        }
        int loot = lootSlotAt(mouseX, mouseY);
        if (loot >= 0 && heldMenuSlot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT) {
            ModNetworking.sendToServer(new TransferInventoryItemPacket(heldMenuSlot, loot));
            ProjectYUiSounds.itemPlace(stackAt(heldMenuSlot));
            return;
        }
        int[] cell = gridCellAt(mouseX, mouseY);
        if (cell == null) return;
        if (heldMenuSlot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT) {
            requestGridMove(cell);
            return;
        }
        GridEntry entry = entryAt(mouseX, mouseY);
        int target = entry == null ? firstEmptyPlayerSlot() : entry.menuSlot();
        if (target >= 0) {
            ModNetworking.sendToServer(new EquipInventoryItemPacket(heldMenuSlot, target));
            if (entry == null) {
                ModNetworking.sendToServer(new SetInventoryGridPositionPacket(target, cell[0], cell[1]));
            }
            ProjectYUiSounds.itemPlace(stackAt(heldMenuSlot));
        } else {
            ProjectYUiSounds.itemDeny();
        }
    }

    private void requestGridMove(int[] hoveredCell) {
        if (heldMenuSlot < 0) {
            return;
        }
        int targetX = hoveredCell[0] - heldCellOffsetX;
        int targetY = hoveredCell[1] - heldCellOffsetY;
        if (!canPlaceOrSwap(targetX, targetY, heldMenuSlot)) {
            ProjectYUiSounds.itemDeny();
        } else {
            ProjectYUiSounds.itemPlace(stackAt(heldMenuSlot));
        }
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
                Math.min(SHELL_BOTTOM - contextMenuHeight() - 8, requestedY));
    }

    private int contextMenuHeight() {
        if (choosingSplit) return 114;
        int rows = 1 + (RaidIntelData.hasIntel(contextStackAt(contextMenuSlot)) ? 1 : 0)
                + (canSplitContextStack() ? 1 : 0) + (canOpenContextItem() ? 1 : 0)
                + (canUseContextItem() ? 1 : 0) + (canPlaceContextItem() ? 1 : 0);
        return CONTEXT_ACTION_TOP * 2 + CONTEXT_ROW_HEIGHT + (rows - 1) * CONTEXT_ROW_STEP;
    }

    private boolean canOpenContextItem() {
        return contextMenuSlot >= 0 && contextMenuSlot < ProjectYInventoryMenu.MENU_SLOT_COUNT
                && menu.getCarried().isEmpty()
                && contextStackAt(contextMenuSlot).getItem() instanceof InventoryOpenableItem;
    }

    private boolean canPlaceContextItem() {
        return contextMenuSlot >= 0 && contextMenuSlot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT
                && menu.getCarried().isEmpty() && ProjectYInventoryMenu.isFurniture(contextStackAt(contextMenuSlot));
    }

    private boolean canUseContextItem() {
        if (contextMenuSlot < 0 || contextMenuSlot >= ProjectYInventoryMenu.PLAYER_SLOT_COUNT
                || !menu.getCarried().isEmpty() || minecraft == null || minecraft.player == null) {
            return false;
        }
        ItemStack stack = contextStackAt(contextMenuSlot);
        return !stack.isEmpty() && ProjectYInventoryMenu.isConsumable(stack)
                && !minecraft.player.getCooldowns().isOnCooldown(stack.getItem());
    }

    private void closeContextMenu() {
        contextMenuSlot = -1;
        choosingSplit = false;
        draggingSplitSlider = false;
    }

    private ItemStack contextStackAt(int menuSlot) {
        if (isLoadoutMenuSlot(menuSlot)) {
            return displayedLoadoutItem(menuSlot);
        }
        return stackAt(menuSlot);
    }

    private int[] armorCardRect() {
        return new int[]{EQUIPMENT_CARD_LEFT, EQUIPMENT_CARD_TOP,
                EQUIPMENT_CARD_LEFT + EQUIPMENT_CARD_WIDTH, EQUIPMENT_CARD_TOP + EQUIPMENT_CARD_HEIGHT};
    }

    private int[] nvgCardRect() {
        int left = EQUIPMENT_CARD_LEFT + EQUIPMENT_CARD_WIDTH + EQUIPMENT_CARD_GAP;
        return new int[]{left, EQUIPMENT_CARD_TOP,
                left + EQUIPMENT_CARD_WIDTH, EQUIPMENT_CARD_TOP + EQUIPMENT_CARD_HEIGHT};
    }

    private int[] artefactContainerRect() {
        int left = EQUIPMENT_CARD_LEFT + 2 * (EQUIPMENT_CARD_WIDTH + EQUIPMENT_CARD_GAP);
        return new int[]{left, EQUIPMENT_CARD_TOP,
                left + EQUIPMENT_CARD_WIDTH, EQUIPMENT_CARD_TOP + EQUIPMENT_CARD_HEIGHT};
    }

    private int[] weaponCardRect(int loadoutIndex) {
        int top = loadoutIndex == 0 ? PRIMARY_WEAPON_TOP : SECONDARY_WEAPON_TOP;
        return new int[]{EQUIPMENT_LEFT + 16, top, EQUIPMENT_RIGHT - 16, top + WEAPON_SLOT_HEIGHT};
    }

    private int[] quickSlotRect(int loadoutSlot) {
        int index = loadoutSlot - ProjectYWeaponLoadout.QUICK_SLOT_START;
        int left = EQUIPMENT_LEFT + 16 + index * (QUICK_SLOT_SIZE + QUICK_SLOT_GAP);
        return new int[]{left, QUICK_SLOT_TOP, left + QUICK_SLOT_SIZE,
                QUICK_SLOT_TOP + QUICK_SLOT_HEIGHT};
    }

    /** Card rectangle of any visible active slot: weapon cards and quick slots. */
    private int[] loadoutCardRect(int loadoutSlot) {
        return loadoutSlot < ProjectYWeaponLoadout.WEAPON_SLOT_COUNT
                ? weaponCardRect(loadoutSlot)
                : quickSlotRect(loadoutSlot);
    }

    private boolean isLoadoutMenuSlot(int menuSlot) {
        return menuSlot >= ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT
                && menuSlot < ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT;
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
        if (isInsideRect(mouseX, mouseY, nvgCardRect())) {
            return ProjectYInventoryMenu.NVG_SLOT;
        }
        if (isInsideRect(mouseX, mouseY, artefactContainerRect())) {
            return ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT;
        }
        for (int loadoutSlot = 0; loadoutSlot < ProjectYWeaponLoadout.SLOT_COUNT; loadoutSlot++) {
            if (loadoutSlot == ProjectYWeaponLoadout.HAND_SLOT) {
                continue;
            }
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
        if (menu.hasLootContainer() || equipmentStatsTab) {
            return -1;
        }
        if (isInsideRect(mouseX, mouseY, armorCardRect())) {
            return ProjectYInventoryMenu.ARMOR_SLOT;
        }
        if (isInsideRect(mouseX, mouseY, nvgCardRect())) {
            return ProjectYInventoryMenu.NVG_SLOT;
        }
        if (isInsideRect(mouseX, mouseY, artefactContainerRect())) {
            return ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT;
        }
        for (int loadoutSlot = 0; loadoutSlot < ProjectYWeaponLoadout.SLOT_COUNT; loadoutSlot++) {
            if (loadoutSlot == ProjectYWeaponLoadout.HAND_SLOT) {
                continue;
            }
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
        if (!menu.hasLootContainer() || !isInside(mouseX, mouseY, lootGridLeft(), LOOT_TOP,
                lootGridLeft() + lootGridWidth(), lootGridBottom())) {
            return -1;
        }
        for (int slot = 0; slot < menu.getLootSlotCount(); slot++) {
            if (!lootLayout.slots().get(slot).visible()) continue;
            int[] rect = lootSlotRect(slot);
            if (isInside(mouseX, mouseY, rect[0], rect[1], rect[2], rect[3])) {
                return lootSlotRevealed(slot) ? menu.getLootSlotStart() + slot : -1;
            }
        }
        return -1;
    }

    private ItemStack lootStackAt(double mouseX, double mouseY) {
        int slot = lootSlotAt(mouseX, mouseY);
        return slot < 0 ? ItemStack.EMPTY : stackAt(slot);
    }

    private void updateLootLayout() {
        List<InventoryItemSize> sizes = new ArrayList<>();
        for (int slot = 0; slot < menu.getLootSlotCount(); slot++) {
            ItemStack stack = stackAt(menu.getLootSlotStart() + slot);
            InventoryItemSize size = stack.isEmpty() ? null : InventoryItemSize.resolve(stack);
            sizes.add(size);
        }
        lootLayout = LootGridLayout.pack(LootGridLayout.COLUMNS, sizes);
        int columns = lootLayout.columns();
        int rows = lootLayout.capacityRows();
        int widthCell = (lootPanelInnerWidth() - (columns - 1) * GRID_GAP) / columns;
        int bestCell = menu.getLootKind() == LootContainerKind.CRATE ? widthCell : Math.min(widthCell,
                (LOOT_GRID_BOTTOM - LOOT_TOP - (rows - 1) * GRID_GAP) / rows);
        lootCell = Math.max(LOOT_MIN_CELL, Math.min(GRID_CELL_LOOT, bestCell));
        lootScroll = Math.max(0, Math.min(lootScroll, lootMaxScroll()));
    }

    private int lootColumns() {
        return lootLayout.columns();
    }

    private int lootRows() {
        return lootLayout.rows();
    }

    private int lootPanelInnerWidth() {
        return LOOT_PANEL_RIGHT - EQUIPMENT_LEFT - 32;
    }

    private int lootCellSize() {
        return lootCell;
    }

    private int lootGridWidth() {
        int columns = lootColumns();
        return columns * lootCellSize() + (columns - 1) * GRID_GAP;
    }

    private int lootGridLeft() {
        return EQUIPMENT_LEFT + 16 + (lootPanelInnerWidth() - lootGridWidth()) / 2;
    }

    private int lootGridBottom() {
        return Math.min(LOOT_GRID_BOTTOM, LOOT_TOP + lootContentHeight());
    }

    private int lootContentHeight() {
        return lootRows() * (lootCellSize() + GRID_GAP) - GRID_GAP;
    }

    private int lootMaxScroll() {
        return Math.max(0, lootContentHeight() - (LOOT_GRID_BOTTOM - LOOT_TOP));
    }

    private int[] lootSlotRect(int slot) {
        LootGridLayout.Cell cell = lootLayout.slots().get(slot);
        return new int[]{lootCellLeft(cell.x()), lootCellTop(cell.y()),
                lootCellLeft(cell.x() + cell.width() - 1) + lootCellSize(),
                lootCellTop(cell.y() + cell.height() - 1) + lootCellSize()};
    }

    private int lootCellLeft(int column) {
        return lootGridLeft() + column * (lootCellSize() + GRID_GAP);
    }

    private int lootCellTop(int row) {
        return LOOT_TOP + row * (lootCellSize() + GRID_GAP) - lootScroll;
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
        if (RaidLootTracker.compatible(movingStack, collision.stack())
                && collision.stack().getCount() < collision.stack().getMaxStackSize()) {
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

    private boolean occupiedCell(int column, int row) {
        for (GridEntry entry : entries) {
            if (column >= entry.x() && column < entry.x() + entry.width()
                    && row >= entry.y() && row < entry.y() + entry.height()) {
                return true;
            }
        }
        return false;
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

    private static int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(0xFF, alpha)) << 24) | (color & 0xFFFFFF);
    }

    private void drawText(GuiGraphics graphics, String text, int x, int y, int color) {
        graphics.drawString(font, Component.literal(text), x, y, color, false);
    }

    /** One status line for the backpack panel: whichever action spoke last. */
    private Component inventoryStatusMessage() {
        Component open = menu.inventoryActionError();
        return open.getString().isEmpty() ? menu.artefactActionError() : open;
    }

    private String formatRoubles(int roubles) {
        return String.format(java.util.Locale.ROOT, "%,d", roubles).replace(',', ' ');
    }

    private record GridEntry(int menuSlot, ItemStack stack, int x, int y, int width, int height) {
    }
}
