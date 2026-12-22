package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.content.artefact.ArtefactContainerItem;
import com.raidpack.content.artefact.ArtefactItem;
import com.raidpack.content.artefact.ArtefactProperties;
import com.raidpack.content.discovery.RaidIntelData;
import com.raidpack.inventory.InventoryItemSize;
import com.raidpack.inventory.InventoryOpenableItem;
import com.raidpack.inventory.LootContainerKind;
import com.raidpack.inventory.LootGridLayout;
import com.raidpack.inventory.LootNpcIdentity;
import com.raidpack.inventory.LootSearchOrder;
import com.raidpack.inventory.ProjectYInventoryLayout;
import com.raidpack.inventory.ProjectYInventoryMenu;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.inventory.RaidLootTracker;
import com.raidpack.medical.MedicalItem;
import com.tacz.guns.api.item.IAmmo;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.CompleteLootSearchPacket;
import com.raidpack.network.DrawWeaponPacket;
import com.raidpack.network.DropInventoryItemPacket;
import com.raidpack.network.ReadRaidIntelPacket;
import com.raidpack.network.EquipInventoryItemPacket;
import com.raidpack.network.SetInventoryGridPositionPacket;
import com.raidpack.network.SortInventoryPacket;
import com.raidpack.network.MoveArtefactEquipmentPacket;
import com.raidpack.network.SplitInventoryStackPacket;
import com.raidpack.network.TakeAllLootPacket;
import com.raidpack.network.TransferInventoryItemPacket;
import com.raidpack.network.UseInventoryConsumablePacket;
import com.raidpack.simulation.api.Faction;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.language.I18n;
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
    // The standalone backpack uses generous 58x58 square cards inside the
    // expanded open obsidian tray; next to a loot container it shifts to 52x52
    // square cards so no item card is ever vertically stretched.
    private static final int GRID_CELL_NORMAL = 58;
    private static final int GRID_CELL_LOOT = 52;
    private static final int GRID_GAP = 5;
    private static final int TRAY_PAD = 10;

    private static final int SHELL_LEFT = 16;
    private static final int SHELL_TOP = 22;
    private static final int SHELL_RIGHT = 944;
    private static final int SHELL_BOTTOM = 530;

    private static final int EQUIPMENT_LEFT = 16;
    private static final int EQUIPMENT_TOP = 90;
    private static final int EQUIPMENT_RIGHT = 274;
    private static final int EQUIPMENT_BOTTOM = 476;
    private static final int WEAPON_SLOT_HEIGHT = 86;
    private static final int PRIMARY_WEAPON_TOP = 186;
    private static final int SECONDARY_WEAPON_TOP = 284;
    private static final int EQUIPMENT_CARD_WIDTH = 72;
    private static final int EQUIPMENT_CARD_HEIGHT = 68;
    private static final int CHAMBER_CELL_SIZE = 19;
    private static final int CHAMBER_CELL_GAP = 3;
    private static final int EQUIPMENT_CARD_GAP = 7;
    private static final int EQUIPMENT_CARD_LEFT = (EQUIPMENT_LEFT + EQUIPMENT_RIGHT
            - 3 * EQUIPMENT_CARD_WIDTH - 2 * EQUIPMENT_CARD_GAP) / 2;
    private static final int EQUIPMENT_CARD_TOP = EQUIPMENT_TOP + 14;
    // The chest-rig row ("РАЗГРУЗКА"): seven tactical pouch compartments under the two weapon bays.
    // Seven pouches of QUICK_SLOT_SIZE plus gaps span 228 px inside the 258 px equipment panel.
    private static final int QUICK_SLOT_SIZE = 30;
    private static final int QUICK_SLOT_GAP = 3;
    private static final int QUICK_SLOT_HEIGHT = 44;
    private static final int QUICK_SLOT_TOP = 412;
    private static final int QUICK_SLOT_LABEL_TOP = 388;

    // Navigation above the panels: gear and armor protection share the left body.
    private static final String TAB_GEAR_KEY = "g1.inventory.tab_gear";
    private static final String TAB_STATS_KEY = "g1.inventory.tab_stats";
    private static final int EQUIPMENT_TAB_TOP = 56;
    private static final int EQUIPMENT_TAB_HEIGHT = 26;
    private static final int EQUIPMENT_TAB_GAP = 6;
    private static final int EQUIPMENT_TAB_PAD = 12;
    private static final int EQUIPMENT_TAB_ICON_SIZE = 14;
    private static final int EQUIPMENT_TAB_ICON_GAP = 4;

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
    private static final int ICON_EMPTY_PRIMARY_HEIGHT = 352;
    private static final int ICON_EMPTY_SECONDARY_WIDTH = 512;
    private static final int ICON_EMPTY_SECONDARY_HEIGHT = 384;
    private static final int ICON_EMPTY_ARMOR_SIZE = 512;
    private static final float EMPTY_EQUIPMENT_OPACITY = 0.65F;
    private static final float EMPTY_EQUIPMENT_HOVER_OPACITY = 0.9F;
    // The container wraps a compact header, an open obsidian tray and one action.
    // Backpack toolbar spacing does not reserve empty space in this panel.
    private static final int LOOT_PANEL_RIGHT = 332;
    private static final int LOOT_BACKPACK_PANEL_LEFT = 344;
    private static final int LOOT_TRAY_TOP = EQUIPMENT_TOP + 54;
    private static final int LOOT_TRAY_PAD = 8;
    private static final int LOOT_TOP = LOOT_TRAY_TOP + LOOT_TRAY_PAD;
    private static final int LOOT_GRID_BOTTOM = 412;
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
    /** Eased reveal of the artefact container's chambers, driven by frame time. */
    private float containerExpandProgress;
    private long containerFrameNanos = System.nanoTime();
    private float containerFrameDt;

    private static String tr(String key, Object... args) { return I18n.get(key, args); }

    private static final int GRID_PANEL_LEFT = 282;
    private static final int GRID_PANEL_TOP = EQUIPMENT_TOP;
    private static final int GRID_PANEL_RIGHT = 944;
    private static final int GRID_PANEL_BOTTOM = EQUIPMENT_BOTTOM;
    private static final int TOOLBAR_TOP = GRID_PANEL_TOP + 12;
    private static final int TOOLBAR_HEIGHT = 26;
    private static final int TRAY_TOP = TOOLBAR_TOP + TOOLBAR_HEIGHT + 10;
    private static final int TRAY_BOTTOM = GRID_PANEL_BOTTOM - 12;

    // Local obsidian + Project Y amber theme; other screens keep FieldInventoryTheme.
    private static final int COLOR_SHELL_SHADOW = GlassTheme.SHELL_SHADOW;
    private static final int COLOR_CELL_BORDER = FieldInventoryTheme.CELL_BORDER;
    private static final int COLOR_CELL_HOVER = FieldInventoryTheme.CELL_HOVER;
    private static final int COLOR_CHIP = FieldInventoryTheme.CHIP;
    private static final int COLOR_TEXT = FieldInventoryTheme.TEXT;
    private static final int COLOR_MUTED = FieldInventoryTheme.MUTED;
    private static final int COLOR_DIM = FieldInventoryTheme.DIM;
    private static final int COLOR_ACCENT = FieldInventoryTheme.ACCENT;
    private static final int COLOR_ACCENT_SOFT = FieldInventoryTheme.ACCENT_SOFT;
    private static final int COLOR_DANGER = GlassTheme.DANGER;
    private static final int COLOR_CONTEXT_DANGER = 0xFFD9645A;
    private static final int COLOR_CONTEXT_DANGER_HOVER = 0xFFF58276;
    private static final int CONTEXT_TEXT_SIZE = 8;
    private static final int CONTEXT_PAD_X = 4;
    private static final int CONTEXT_PAD_Y = 4;
    private static final int CONTEXT_ROW_HEIGHT = 19;
    private static final int CONTEXT_ROW_GAP = 1;
    private static final int CONTEXT_DANGER_EXTRA_GAP = 3;
    private static final int CONTEXT_ROW_TEXT_PAD_LEFT = 8;
    private static final int CONTEXT_ROW_TEXT_PAD_RIGHT = 10;
    private static final int CONTEXT_MIN_WIDTH = 92;
    private static final int CONTEXT_MAX_WIDTH = 144;
    private static final int CONTEXT_SPLIT_WIDTH = 128;
    private static final int CONTEXT_SPLIT_HEIGHT = 76;
    private static final int CONTEXT_SPLIT_STEP_Y = 23;
    private static final int CONTEXT_SPLIT_STEP_SIZE = 16;
    private static final int CONTEXT_SPLIT_CONFIRM_TOP = 47;
    private static final int CONTEXT_SPLIT_CONFIRM_HEIGHT = 22;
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
    private int contextMenuWidth = CONTEXT_MIN_WIDTH;
    private boolean choosingSplit;
    private boolean draggingSplitSlider;
    private int splitAmount;
    private final ContextMenuAnimator<ContextMenuSnapshot> contextMenuAnimator = new ContextMenuAnimator<>();
    private final UiAnim.HoverMap<Integer> gridCardHover = new UiAnim.HoverMap<>();
    private final UiAnim.HoverMap<Integer> lootCardHover = new UiAnim.HoverMap<>();
    private final float[] filterHover = new float[BackpackFilter.values().length];
    private final float[] slotFilterDim = new float[ProjectYInventoryMenu.PLAYER_SLOT_COUNT];
    private boolean placementPreviewActive;
    private float previewLeft, previewTop, previewRight, previewBottom;
    private float previewValidMix = 1.0F;
    private float previewAlpha;
    private float statusShakeElapsed = 1.0F;
    private static final float STATUS_SHAKE_SEC = 0.26F;
    /** Click target of the "E — ЗАКРЫТЬ" chip inside the backpack panel. */
    private double lastMouseX;
    private double lastMouseY;
    /** Equipment panel tab: false shows the loadout cards, true the character stats. */
    private boolean equipmentStatsTab;
    private final CharacterStatsPanel statsPanel = new CharacterStatsPanel();
    private BackpackFilter backpackFilter = BackpackFilter.ALL;

    private enum BackpackFilter {
        ALL("g1.inventory.filter_all", InventoryUiIcons.Icon.ALL), AMMO("g1.inventory.filter_ammo", InventoryUiIcons.Icon.AMMO),
        MEDICAL("g1.inventory.filter_medical", InventoryUiIcons.Icon.MEDICAL), OTHER("g1.inventory.filter_other", InventoryUiIcons.Icon.CRATE);

        private final String labelKey;
        private final InventoryUiIcons.Icon icon;

        BackpackFilter(String labelKey, InventoryUiIcons.Icon icon) {
            this.labelKey = labelKey;
            this.icon = icon;
        }

        String label() { return tr(labelKey); }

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
    private static final long STATUS_VISIBLE_MS = 3800L;
    private static final long STATUS_FADE_MS = 350L;
    private static final int STATUS_TOP = GRID_PANEL_BOTTOM + 10;
    private static final int STATUS_HEIGHT = 24;
    private static final int STATUS_PAD_X = 12;
    private String lastStatusText = "";
    private long statusShownAtMs;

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

    /** Cap the step so a stalled frame does not jump the container open or shut. */
    private float frameDeltaSeconds() {
        long now = System.nanoTime();
        float dt = Math.max(0.0F, Math.min(0.05F, (now - containerFrameNanos) / 1_000_000_000.0F));
        containerFrameNanos = now;
        return dt;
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
        containerFrameDt = frameDeltaSeconds();
        // Every occupied cell is visible while placing an item, including
        // server-carried stacks taken from equipment or a loot container.
        if (heldMenuSlot >= 0 || !menu.getCarried().isEmpty()) {
            backpackFilter = BackpackFilter.ALL;
        }

        FieldInventoryTheme.drawBackdrop(graphics, width, height);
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
            drawInventoryStatus(graphics, modern);
            renderFloatingStack(graphics, modern, mouseX, mouseY);
            drawContextMenu(graphics, modern, mouseX, mouseY);
            if (contextMenuSlot < 0) {
                ItemStack tooltipStack;
                int[] anchorRect = null;
                GridEntry hovered = entryAt(mouseX, mouseY);
                boolean containerArea = false;
                if (hovered != null) {
                    tooltipStack = hovered.stack();
                    int cellW = gridCellWidth();
                    int cellH = gridCellHeight();
                    anchorRect = new int[]{
                            cellLeft(hovered.x()),
                            cellTop(hovered.y()),
                            cellLeft(hovered.x() + hovered.width() - 1) + cellW,
                            cellTop(hovered.y() + hovered.height() - 1) + cellH
                    };
                } else if (menu.hasLootContainer()) {
                    int lootSlot = lootSlotAt(mouseX, mouseY);
                    tooltipStack = lootSlot >= 0 ? stackAt(lootSlot) : ItemStack.EMPTY;
                    if (lootSlot >= 0) {
                        anchorRect = lootSlotRect(lootSlot - menu.getLootSlotStart());
                    }
                } else {
                    int equipSlot = equipmentSlotAt(mouseX, mouseY);
                    if (equipSlot == ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT) {
                        // A fitted artefact answers for itself; the container card
                        // is only for the container's own body.
                        containerArea = true;
                        int chamber = chamberAt(mouseX, mouseY);
                        tooltipStack = chamber >= 0 && !chamberStack(chamber).isEmpty()
                                ? chamberStack(chamber)
                                : equipmentStackAt(mouseX, mouseY);
                        anchorRect = artefactContainerRect();
                    } else {
                        tooltipStack = equipmentStackAt(mouseX, mouseY);
                        if (equipSlot == ProjectYInventoryMenu.ARMOR_SLOT) {
                            anchorRect = armorCardRect();
                        } else if (equipSlot == ProjectYInventoryMenu.NVG_SLOT) {
                            anchorRect = nvgCardRect();
                        } else if (equipSlot >= ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT
                                && equipSlot < ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT
                                        + ProjectYWeaponLoadout.SLOT_COUNT) {
                            anchorRect = loadoutCardRect(equipSlot - ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT);
                        }
                    }
                }
                if (!tooltipStack.isEmpty()) {
                    GlassHoverCard.Content hoverCard = GlassHoverCard.ofItem(tooltipStack);
                    boolean containerShown = tooltipStack.getItem() instanceof ArtefactContainerItem;
                    if (containerShown && containerArea) {
                        String hint;
                        if (!menu.canEditArtefactEquipment()) {
                            hint = Component.translatable("artefact.raidpack.slot.view_hint").getString();
                        } else {
                            hint = Component.translatable("artefact.raidpack.slot.extract_hint").getString()
                                    + " " + Component.translatable("artefact.raidpack.slot.insert_hint").getString();
                        }
                        hoverCard = hoverCard.withFooter(hint, COLOR_MUTED);
                    }
                    int preferredTop = hovered != null ? gridTop() : EQUIPMENT_TOP;
                    GlassHoverCard.drawFieldAnchored(graphics, modern, font, hoverCard,
                            anchorRect, toDesignX(mouseX), toDesignY(mouseY),
                            SHELL_LEFT, EQUIPMENT_TOP, SHELL_RIGHT, EQUIPMENT_BOTTOM,
                            preferredTop, COLOR_ACCENT, COLOR_ACCENT_SOFT);
                } else if (!menu.hasLootContainer() && equipmentStatsTab && heldMenuSlot < 0
                        && statsPanel.hoveredStat() != null) {
                    CharacterStatsPanel.HoveredStat statHover = statsPanel.hoveredStat();
                    GlassHoverCard.drawFieldAnchored(graphics, modern, font, statHover.card(),
                            statHover.anchorRect(), toDesignX(mouseX), toDesignY(mouseY),
                            SHELL_LEFT, EQUIPMENT_TOP, SHELL_RIGHT, EQUIPMENT_BOTTOM,
                            EQUIPMENT_TOP, COLOR_ACCENT, COLOR_ACCENT_SOFT);
                } else {
                    GlassHoverCard.drawIdle(graphics, modern, font,
                            toDesignX(mouseX), toDesignY(mouseY));
                }
            } else {
                GlassHoverCard.dismiss();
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
                if (button == 0 && isInside(mouseX, mouseY,
                        contextMenuX + 7, contextMenuY + CONTEXT_SPLIT_STEP_Y,
                        contextMenuX + 7 + CONTEXT_SPLIT_STEP_SIZE,
                        contextMenuY + CONTEXT_SPLIT_STEP_Y + CONTEXT_SPLIT_STEP_SIZE)) {
                    splitAmount = Math.max(1, splitAmount - 1);
                    return true;
                }
                if (button == 0 && isInside(mouseX, mouseY,
                        contextMenuX + contextMenuWidth - 7 - CONTEXT_SPLIT_STEP_SIZE,
                        contextMenuY + CONTEXT_SPLIT_STEP_Y,
                        contextMenuX + contextMenuWidth - 7,
                        contextMenuY + CONTEXT_SPLIT_STEP_Y + CONTEXT_SPLIT_STEP_SIZE)) {
                    splitAmount = Math.min(contextStackAt(contextMenuSlot).getCount() - 1, splitAmount + 1);
                    return true;
                }
                if (button == 0 && isInside(mouseX, mouseY,
                        contextMenuX + 7, contextMenuY + CONTEXT_SPLIT_CONFIRM_TOP,
                        contextMenuX + contextMenuWidth - 7,
                        contextMenuY + CONTEXT_SPLIT_CONFIRM_TOP + CONTEXT_SPLIT_CONFIRM_HEIGHT)) {
                    confirmSplitStack();
                    return true;
                }
                if (isInside(mouseX, mouseY, contextMenuX, contextMenuY,
                        contextMenuX + contextMenuWidth, contextMenuY + CONTEXT_SPLIT_HEIGHT)) {
                    return true;
                }
                closeContextMenu();
                return true;
            }
            ItemStack stack = contextStackAt(contextMenuSlot);
            if (stack.isEmpty()) {
                closeContextMenu();
                return button == 0;
            }
            List<ContextAction> actions = buildContextActions(stack);
            int menuHeight = contextMenuHeightFor(actions);
            int clickedRow = contextRowAt(actions, mouseX, mouseY);
            if (button == 0 && clickedRow >= 0) {
                executeContextAction(actions.get(clickedRow).kind());
                return true;
            }
            if (button == 0 && isInside(mouseX, mouseY, contextMenuX, contextMenuY,
                    contextMenuX + contextMenuWidth, contextMenuY + menuHeight)) {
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
                statsPanel.clearHover();
                ProjectYUiSounds.click();
                return true;
            }
            if (isInsideRect(mouseX, mouseY, statsTabRect())) {
                if (!equipmentStatsTab) {
                    statsPanel.resetScroll();
                }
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
                && targetEntry.stack().getItem() instanceof com.raidpack.content.artefact.ArtefactContainerItem) {
            if (menu.canEditArtefactEquipment()) ModNetworking.sendToServer(new EquipInventoryItemPacket(
                    targetEntry.menuSlot(), ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT));
            else ProjectYUiSounds.itemDeny();
            return true;
        }

        // Shift+ЛКМ по броне или ПНВ надевает предмет на его карточку одним
        // пакетом, как перетаскивание на карточку. Без этой ветки клик ниже
        // просто брал бы предмет в руку, а серверный quick move искал бы
        // карточку линнейным проходом по всем слотам.
        if (button == 0 && hasShiftDown() && heldMenuSlot < 0 && menu.getCarried().isEmpty()
                && !menu.hasLootContainer() && targetEntry != null) {
            int targetSlot = menu.quickEquipTarget(targetEntry.stack());
            if (targetSlot >= 0) {
                ModNetworking.sendToServer(new EquipInventoryItemPacket(
                        targetEntry.menuSlot(), targetSlot));
                ProjectYUiSounds.equipMenuSlot(targetSlot);
                return true;
            }
        }

        boolean altDown = minecraft != null
                && (InputConstants.isKeyDown(minecraft.getWindow().getWindow(), GLFW.GLFW_KEY_LEFT_ALT)
                        || InputConstants.isKeyDown(minecraft.getWindow().getWindow(), GLFW.GLFW_KEY_RIGHT_ALT));
        if (button == 0 && altDown && !menu.hasLootContainer() && heldMenuSlot < 0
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
                    && container.acceptsInto(containerStack, held, chamber);
            if (chamber < 0 || !menu.canEditArtefactEquipment()) {
                ProjectYUiSounds.itemDeny();
            } else if (!accepts) {
                ModNetworking.sendToServer(new MoveArtefactEquipmentPacket(heldMenuSlot, chamber));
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
                contextMenuX, contextMenuY,
                contextMenuX + contextMenuWidth, contextMenuY + CONTEXT_SPLIT_HEIGHT)) {
            splitAmount = Math.max(1, Math.min(contextStackAt(contextMenuSlot).getCount() - 1,
                    splitAmount + (int) Math.signum(scrollDelta)));
            return true;
        }
        if (menu.hasLootContainer() && isInside(mouseX, mouseY,
                EQUIPMENT_LEFT, LOOT_TRAY_TOP, LOOT_PANEL_RIGHT, lootTrayBottom())) {
            lootScroll = Math.max(0, Math.min(lootMaxScroll(),
                    lootScroll - (int) Math.signum(scrollDelta) * (lootCellSize() + GRID_GAP)));
            return true;
        }
        if (!menu.hasLootContainer() && equipmentStatsTab
                && statsPanel.handleScroll(toDesignX(mouseX), toDesignY(mouseY), scrollDelta,
                EQUIPMENT_LEFT, EQUIPMENT_TOP, EQUIPMENT_RIGHT, EQUIPMENT_BOTTOM)) {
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
        contextMenuAnimator.reset();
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
        contextMenuAnimator.reset();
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
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && contextMenuSlot >= 0 && choosingSplit) {
            confirmSplitStack();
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
            statsPanel.render(graphics, modern, font,
                    stackAt(ProjectYInventoryMenu.ARMOR_SLOT),
                    stackAt(ProjectYInventoryMenu.ARTEFACT_CONTAINER_SLOT),
                    EQUIPMENT_LEFT, EQUIPMENT_TOP, EQUIPMENT_RIGHT, EQUIPMENT_BOTTOM,
                    toDesignX(mouseX), toDesignY(mouseY),
                    originX, originY, layoutScale,
                    contextMenuSlot < 0 && heldMenuSlot < 0);
            return;
        }
        statsPanel.clearHover();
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
                tr("g1.inventory.primary_weapon"), weaponCardRect(0), mouseX, mouseY);
        drawWeaponLoadoutSlot(graphics, modern, ProjectYInventoryMenu.SECONDARY_WEAPON_SLOT, 1,
                tr("g1.inventory.secondary_weapon"), weaponCardRect(1), mouseX, mouseY);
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
                gearTabRect(), tr(TAB_GEAR_KEY), !equipmentStatsTab, InventoryUiIcons.Icon.GEAR);
        drawEquipmentTab(graphics, modern, mouseX, mouseY,
                statsTabRect(), tr(TAB_STATS_KEY), equipmentStatsTab, InventoryUiIcons.Icon.STATS);
    }

    private void drawEquipmentTab(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                  int mouseX, int mouseY, int[] rect, String label, boolean selected,
                                  InventoryUiIcons.Icon glyph) {
        boolean hovered = !selected && isInsideRect(mouseX, mouseY, rect);
        roundRect(modern, rect[0], rect[1], rect[2], rect[3],
                selected ? FieldInventoryTheme.TAB_ACTIVE
                        : hovered ? FieldInventoryTheme.CHIP_HOVER : FieldInventoryTheme.TAB, 4.0F);
        modern.setColor(selected ? FieldInventoryTheme.PANEL_BORDER : COLOR_CELL_BORDER);
        modern.setStrokeWidth(0.6F);
        modern.strokeRoundRect(rect[0] + 0.5F, rect[1] + 0.5F, rect[2] - 0.5F, rect[3] - 0.5F, 4.0F);
        if (selected) {
            graphics.fill(rect[0] + 2, rect[3] - 2, rect[2] - 2, rect[3], COLOR_ACCENT);
        }
        int iconOffset = EQUIPMENT_TAB_ICON_SIZE + EQUIPMENT_TAB_ICON_GAP;
        int contentWidth = iconOffset + font.width(label);
        int contentLeft = rect[0] + (rect[2] - rect[0] - contentWidth) / 2;
        int tabColor = selected || hovered ? COLOR_TEXT : COLOR_MUTED;
        InventoryUiIcons.draw(graphics, glyph, contentLeft,
                rect[1] + (EQUIPMENT_TAB_HEIGHT - EQUIPMENT_TAB_ICON_SIZE) / 2, EQUIPMENT_TAB_ICON_SIZE,
                tabColor);
        drawText(graphics, label, contentLeft + iconOffset,
                rect[1] + (EQUIPMENT_TAB_HEIGHT - font.lineHeight) / 2,
                tabColor);
    }

    private int[] gearTabRect() {
        int gearLeft = EQUIPMENT_LEFT;
        int gearWidth = font.width(tr(TAB_GEAR_KEY)) + EQUIPMENT_TAB_PAD * 2
                + EQUIPMENT_TAB_ICON_SIZE + EQUIPMENT_TAB_ICON_GAP;
        return new int[]{gearLeft, EQUIPMENT_TAB_TOP,
                gearLeft + gearWidth, EQUIPMENT_TAB_TOP + EQUIPMENT_TAB_HEIGHT};
    }

    private int[] statsTabRect() {
        int statsWidth = font.width(tr(TAB_STATS_KEY)) + EQUIPMENT_TAB_PAD * 2
                + EQUIPMENT_TAB_ICON_SIZE + EQUIPMENT_TAB_ICON_GAP;
        int statsLeft = gearTabRect()[2] + EQUIPMENT_TAB_GAP;
        return new int[]{statsLeft, EQUIPMENT_TAB_TOP,
                statsLeft + statsWidth, EQUIPMENT_TAB_TOP + EQUIPMENT_TAB_HEIGHT};
    }

    private void drawQuickSlots(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int keyLeft = EQUIPMENT_LEFT + 16;
        String radialKey = QuickRadialClient.keyLabel();
        int keyWidth = Math.max(16, font.width(radialKey) + 8);
        FieldInventoryTheme.control(modern, keyLeft, QUICK_SLOT_LABEL_TOP - 2,
                keyLeft + keyWidth, QUICK_SLOT_LABEL_TOP + 12, false, false, true);
        drawText(graphics, radialKey, keyLeft + (keyWidth - font.width(radialKey)) / 2,
                QUICK_SLOT_LABEL_TOP + 1, COLOR_ACCENT);
        drawText(graphics, tr("g1.inventory.quick_slots"), keyLeft + keyWidth + 7, QUICK_SLOT_LABEL_TOP + 1, COLOR_MUTED);

        // Tactical chest-rig carrier housing wrapping all 7 pouch compartments.
        FieldInventoryTheme.rigCarrier(modern,
                EQUIPMENT_LEFT + 11, QUICK_SLOT_TOP - 5,
                EQUIPMENT_RIGHT - 11, QUICK_SLOT_TOP + QUICK_SLOT_HEIGHT + 5);

        for (int loadoutSlot = ProjectYWeaponLoadout.QUICK_SLOT_START;
             loadoutSlot < ProjectYWeaponLoadout.SLOT_COUNT; loadoutSlot++) {
            int[] rect = quickSlotRect(loadoutSlot);
            int menuSlot = ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT + loadoutSlot;
            boolean hovered = isInsideRect(mouseX, mouseY, rect);
            boolean active = menu.getWeaponLoadout().getActiveSlot() == loadoutSlot;

            ItemStack stack = displayedLoadoutItem(menuSlot);
            FieldInventoryTheme.rigPouch(modern, rect[0], rect[1], rect[2], rect[3],
                    !stack.isEmpty(), hovered, active);

            if (stack.isEmpty()) {
                continue;
            }
            ItemStack iconStack = stack.getCount() > 1 ? stack.copyWithCount(1) : stack;
            int pocketCenterY = rect[1] + 7 + (QUICK_SLOT_HEIGHT - 7) / 2;
            GlassItemIcons.renderScaled(graphics, font, iconStack,
                    (rect[0] + rect[2]) / 2, pocketCenterY,
                    cellIconScale(QUICK_SLOT_SIZE + 2));
            drawCountBadge(graphics, stack, rect[2], rect[3]);
            ContractItemMarker.drawBadge(graphics, stack, rect[0], rect[1], rect[2], rect[3]);
            ArmorUpgradeIcon.drawUniqueBadge(graphics, stack, rect[0], rect[1], rect[2], rect[3]);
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
        drawEquipmentCard(modern, rect, hovered, false);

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
        float expandTarget = hovered && !stack.isEmpty() ? 1.0F : 0.0F;
        float expandRate = Math.min(1.0F, containerFrameDt * 16.0F);
        containerExpandProgress += (expandTarget - containerExpandProgress) * expandRate;
        if (Math.abs(expandTarget - containerExpandProgress) < 0.002F) {
            containerExpandProgress = expandTarget;
        }
        float expand = easeOutCubic(containerExpandProgress);
        drawEquipmentCard(modern, rect, hovered, false);
        int centerX = (rect[0] + rect[2]) / 2;
        float idleCenterY = (rect[1] + rect[3]) / 2.0F;
        // The icon slides up and shrinks as the chambers take the lower half.
        float centerY = idleCenterY + (rect[1] + 23 - idleCenterY) * expand;
        if (stack.isEmpty()) {
            drawTextureIcon(graphics, ICON_EMPTY_ARTEFACT_CONTAINER,
                    ICON_EMPTY_ARTEFACT_CONTAINER_SIZE, ICON_EMPTY_ARTEFACT_CONTAINER_SIZE,
                    centerX, Math.round(centerY),
                    EQUIPMENT_CARD_HEIGHT - 14, EQUIPMENT_CARD_HEIGHT - 14,
                    hovered ? EMPTY_EQUIPMENT_HOVER_OPACITY : EMPTY_EQUIPMENT_OPACITY);
        } else {
            float idleScale = cellIconScale(EQUIPMENT_CARD_WIDTH - 10);
            float expandedScale = cellIconScale(46);
            GlassItemIcons.renderScaled(graphics, font, stack,
                    centerX, Math.round(centerY),
                    idleScale + (expandedScale - idleScale) * expand);
        }
        if (containerExpandProgress > 0.001F) {
            drawChambers(graphics, modern, mouseX, mouseY);
        }
    }

    private static float easeOutCubic(float t) {
        float inv = 1.0F - Math.max(0.0F, Math.min(1.0F, t));
        return 1.0F - inv * inv * inv;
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
                && (InputConstants.isKeyDown(minecraft.getWindow().getWindow(), GLFW.GLFW_KEY_LEFT_ALT)
                        || InputConstants.isKeyDown(minecraft.getWindow().getWindow(), GLFW.GLFW_KEY_RIGHT_ALT));
        int insertTarget = -1;
        if (editable && heldMenuSlot >= 0 && stackAt(heldMenuSlot).getItem() instanceof ArtefactItem) {
            insertTarget = hoveredChamber >= 0 ? hoveredChamber : firstEmptyChamber();
        }
        for (int chamber = 0; chamber < ArtefactProperties.CAPACITY; chamber++) {
            // Each cell trails the previous one, so the row opens as a small cascade.
            float delay = 0.07F * chamber;
            float local = clamp01((containerExpandProgress - delay) / Math.max(0.01F, 1.0F - delay));
            if (local <= 0.005F) {
                continue;
            }
            float revealed = easeOutCubic(local);
            int[] cell = chamberRect(chamber);
            ItemStack stack = chamberStack(chamber);
            boolean selected = (editable && altDown && hoveredChamber == chamber)
                    || insertTarget == chamber;
            int width = cell[2] - cell[0];
            int height = cell[3] - cell[1];
            float lift = (1.0F - revealed) * 3.0F;
            float scale = 0.9F + 0.1F * revealed;
            graphics.pose().pushPose();
            graphics.pose().translate(cell[0] + width / 2.0F, cell[1] + height / 2.0F - lift, 0.0F);
            graphics.pose().scale(scale, scale, 1.0F);
            try {
                FieldInventoryTheme.cell(modern, -width / 2, -height / 2, width / 2, height / 2,
                        !stack.isEmpty(), hoveredChamber == chamber, selected, revealed);
                if (!stack.isEmpty()) {
                    graphics.setColor(1, 1, 1, revealed);
                    try {
                        GlassItemIcons.renderScaled(graphics, font, stack, 0, 0,
                                cellIconScale(CHAMBER_CELL_SIZE));
                    } finally {
                        graphics.setColor(1, 1, 1, 1);
                    }
                }
            } finally {
                graphics.pose().popPose();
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
        if (stack.isEmpty()) {
            ResourceLocation icon = loadoutIndex == 0
                    ? ICON_EMPTY_PRIMARY : ICON_EMPTY_SECONDARY;
            int iconWidth = loadoutIndex == 0
                    ? ICON_EMPTY_PRIMARY_WIDTH : ICON_EMPTY_SECONDARY_WIDTH;
            int iconHeight = loadoutIndex == 0
                    ? ICON_EMPTY_PRIMARY_HEIGHT : ICON_EMPTY_SECONDARY_HEIGHT;
            int iconCenterY = rect[1] + (loadoutIndex == 0 ? 54 : 53);
            int maxIconHeight = loadoutIndex == 0 ? 48 : 42;
            drawTextureIcon(graphics, icon, iconWidth, iconHeight,
                    centerX, iconCenterY, rect[2] - rect[0] - 28, maxIconHeight,
                    hovered ? EMPTY_EQUIPMENT_HOVER_OPACITY : EMPTY_EQUIPMENT_OPACITY);
        } else {
            int modelTop = rect[1] + 32;
            int modelBottom = rect[3] - 11;
            GlassItemIcons.renderModel(graphics, font, stack, centerX,
                    (modelTop + modelBottom) / 2, rect[2] - rect[0] - 22,
                    modelBottom - modelTop);
            drawCondition(graphics, stack, rect[0] + 12, rect[3] - 9, rect[2] - 12);
            ArmorUpgradeIcon.drawUniqueBadge(graphics, stack, rect[0], rect[1], rect[2], rect[3]);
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
            int color = ratio >= 0.75F ? 0xFFD2D0C8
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
                takeAllButtonRect()[3] + 14);
        drawLootHeader(graphics, modern, mouseX, mouseY);

        int lTrayLeft = lootTrayLeft();
        int lTrayRight = lootTrayRight();
        int lTrayTop = LOOT_TRAY_TOP;
        int lTrayBottom = lootTrayBottom();
        FieldInventoryTheme.openTray(modern, lTrayLeft, lTrayTop, lTrayRight, lTrayBottom);

        // Flush any buffered batches before changing scissor: Screen.render runs unmanaged,
        // so GuiGraphics.enableScissor/disableScissor will not flush queued cache quads.
        graphics.flush();
        graphics.enableScissor((int) Math.floor(originX + (lTrayLeft + 1) * layoutScale),
                (int) Math.floor(originY + (lTrayTop + 1) * layoutScale),
                (int) Math.ceil(originX + (lTrayRight - 1) * layoutScale),
                (int) Math.ceil(originY + (lTrayBottom - 1) * layoutScale));
        try {
            // Pass 1: revealed item cards inside the clean open obsidian tray.
            int hoveredLootSlot = lootSlotAt(mouseX, mouseY);
            lootCardHover.step(containerFrameDt, 20.0F, hoveredLootSlot >= 0 ? hoveredLootSlot : null);
            for (int slot = 0; slot < slotCount; slot++) {
                ItemStack stack = stackAt(menu.getLootSlotStart() + slot);
                if (stack.isEmpty() || !lootSlotRevealed(slot)) {
                    continue;
                }
                int[] rect = lootSlotRect(slot);
                if (rect[3] <= lTrayTop || rect[1] >= lTrayBottom) {
                    continue;
                }
                float hover = lootCardHover.get(menu.getLootSlotStart() + slot);
                Integer revealedAt = lootRevealTick.get(slot);
                float pop = revealedAt == null ? 1.0F
                        : Math.min(1.0F, (lootScreenTicks - revealedAt + animPartialTick) / LOOT_POP_TICKS);
                FieldInventoryTheme.itemCard(graphics, modern, rect[0], rect[1], rect[2], rect[3],
                        hover, pop < 1.0F);
            }

            if (lootLayout.hasOverflow()) {
                drawText(graphics, tr("g1.inventory.overflow"), lootGridLeft(),
                        lootCellTop(lootLayout.capacityRows()) + 8, COLOR_ACCENT);
            }
            // Pass 2: draw all revealed item icons and badges.
            boolean anyLootContract = false;
            for (int slot = 0; slot < slotCount; slot++) {
                ItemStack stack = stackAt(menu.getLootSlotStart() + slot);
                if (stack.isEmpty() || !lootSlotRevealed(slot)) {
                    continue;
                }
                drawRevealedLootStack(graphics, modern, slot);
                if (!anyLootContract && ContractItemMarker.needed(stack)) {
                    anyLootContract = true;
                }
            }
            // Pass 3: draw all contract stars in one batched flush.
            if (anyLootContract) {
                ContractItemMarker.drawBadges(graphics, () -> {
                    for (int slot = 0; slot < slotCount; slot++) {
                        ItemStack stack = stackAt(menu.getLootSlotStart() + slot);
                        if (stack.isEmpty() || !lootSlotRevealed(slot)) {
                            continue;
                        }
                        int[] rect = lootSlotRect(slot);
                        if (rect[3] <= lTrayTop || rect[1] >= lTrayBottom) {
                            continue;
                        }
                        ContractItemMarker.emitBadge(graphics, stack, rect[0], rect[1], rect[2], rect[3]);
                    }
                });
            }
        } finally {
            graphics.flush();
            graphics.disableScissor();
        }

        if (lootMaxScroll() > 0) {
            int trackX = lTrayRight - 5;
            int trackTop = lTrayTop + 6;
            int trackBottom = lTrayBottom - 6;
            int trackHeight = Math.max(1, trackBottom - trackTop);
            int thumbHeight = Math.max(18, trackHeight * trackHeight / Math.max(1, lootContentHeight()));
            int thumbTop = trackTop + (trackHeight - thumbHeight) * lootScroll / lootMaxScroll();
            graphics.fill(trackX, trackTop, trackX + 2, trackBottom, COLOR_CHIP);
            graphics.fill(trackX, thumbTop, trackX + 2, thumbTop + thumbHeight, COLOR_ACCENT_SOFT);
        }
        drawTakeAllButton(graphics, modern, mouseX, mouseY);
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
        String bodyPrefix = tr("g1.inventory.body_prefix");
        if (title.startsWith(bodyPrefix)) {
            title = title.substring(bodyPrefix.length()).trim();
        } else if (title.startsWith("Тело // ")) {
            title = title.substring("Тело // ".length()).trim();
        }
        LootNpcIdentity identity = menu.getLootNpcIdentity();
        int accent = identity == null ? menu.getLootKind().accent() : COLOR_ACCENT;

        if (identity == null) {
            drawLootEmblem(graphics, modern, accent);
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
            drawScaledLootText(graphics, tr("g1.inventory.searching"), textLeft, LOOT_HEADER_META_TOP,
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
            String rank = identity.rankTitle().isEmpty() ? "\u2014" : identity.rankTitle();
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
    private void drawLootEmblem(GuiGraphics graphics, ExtendedGuiGraphics modern, int accent) {
        int left = LOOT_HEADER_EMBLEM_LEFT;
        int top = LOOT_HEADER_EMBLEM_TOP;
        if (menu.getLootKind() == LootContainerKind.BODY) {
            FactionHudGlyphs.drawMonochrome(graphics, Faction.STALKER, left, top, LOOT_HEADER_EMBLEM_SIZE, accent);
            return;
        }
        InventoryUiIcons.draw(graphics, lootKindIcon(), left, top, LOOT_HEADER_EMBLEM_SIZE, accent);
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

    private InventoryUiIcons.Icon lootKindIcon() {
        return switch (menu.getLootKind()) {
            case BACKPACK -> InventoryUiIcons.Icon.BACKPACK;
            case SAFE -> InventoryUiIcons.Icon.SAFE;
            case MUTANT -> InventoryUiIcons.Icon.CLAWS;
            default -> InventoryUiIcons.Icon.CRATE;
        };
    }

    private String lootHeading(String title) {
        if (title.isEmpty() || title.equalsIgnoreCase(tr("g1.inventory.container_upper"))
                || title.equalsIgnoreCase("КОНТЕЙНЕР")) {
            return switch (menu.getLootKind()) {
                case BACKPACK -> tr("g1.inventory.loot_backpack");
                case BODY -> tr("g1.inventory.loot_body");
                case SAFE -> tr("g1.inventory.loot_safe");
                case MUTANT -> tr("g1.inventory.loot_remains");
                default -> tr("g1.inventory.container_upper");
            };
        }
        return title;
    }

    private static String factionTitle(Faction faction) {
        if (faction == Faction.STALKER) {
            return tr("g1.inventory.faction_loners");
        }
        if (faction == Faction.NONE) {
            return tr("g1.inventory.faction_unknown");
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

    /** Plural form: Russian needs three forms, English two. */
    private static String itemCountLabel(int count) {
        if (count <= 0) {
            return tr("g1.inventory.empty");
        }
        boolean russian = !I18n.get("g1.inventory.count_one").equals("g1.inventory.count_one");
        int lastTwo = count % 100;
        int last = count % 10;
        String word;
        if (russian) {
            if (last == 1 && lastTwo != 11) {
                word = tr("g1.inventory.count_one");
            } else if (last >= 2 && last <= 4 && (lastTwo < 12 || lastTwo > 14)) {
                word = tr("g1.inventory.count_few");
            } else {
                word = tr("g1.inventory.count_many");
            }
        } else {
            word = tr(count == 1 ? "g1.inventory.count_one" : "g1.inventory.count_other");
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
    private void drawRevealedLootStack(GuiGraphics graphics, ExtendedGuiGraphics modern, int slot) {
        ItemStack stack = stackAt(menu.getLootSlotStart() + slot);
        int[] rect = lootSlotRect(slot);
        int left = rect[0];
        int top = rect[1];
        int right = rect[2];
        int bottom = rect[3];
        if (bottom <= LOOT_TRAY_TOP || top >= lootTrayBottom()) {
            return;
        }
        // Slots filled after the reveal (e.g. items moved in later) just
        // render settled instead of popping.
        Integer revealedAt = lootRevealTick.get(slot);
        float pop = revealedAt == null ? 1.0F
                : Math.min(1.0F, (lootScreenTicks - revealedAt + animPartialTick) / LOOT_POP_TICKS);
        // The stack settles instead of bouncing: a short ease-out keeps the
        // arrival readable without a springy overshoot.
        float eased = 1.0F - (1.0F - pop) * (1.0F - pop) * (1.0F - pop);
        float scale = 0.9F + 0.1F * eased;

        drawGridStack(graphics, modern, stack, left, top, right, bottom, scale);
    }

    private void drawInventoryGrid(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int panelLeft = backpackPanelLeft();
        int cellW = gridCellWidth();
        int cellH = gridCellHeight();
        drawPanel(graphics, modern, panelLeft, GRID_PANEL_TOP, GRID_PANEL_RIGHT, GRID_PANEL_BOTTOM);

        drawFilters(graphics, modern, mouseX, mouseY);
        drawSortButton(graphics, modern, mouseX, mouseY);

        // Single open recessed obsidian tray replacing the 50 empty cell squares.
        FieldInventoryTheme.openTray(modern, trayLeft(), TRAY_TOP, trayRight(), TRAY_BOTTOM);

        boolean carrying = heldMenuSlot >= 0 || !menu.getCarried().isEmpty();
        GridEntry hoveredEntry = entryAt(mouseX, mouseY);
        Integer hoveredSlotKey = (contextMenuSlot < 0 && hoveredEntry != null) ? hoveredEntry.menuSlot() : null;
        gridCardHover.step(containerFrameDt, 20.0F, hoveredSlotKey);

        // Snap dots and empty-cell placement highlights appear ONLY while dragging an item.
        if (carrying) {
            drawTraySnapDots(modern, cellW, cellH);
        }

        // Pass 1: placed item cards inside the clean open obsidian tray.
        for (GridEntry entry : entries) {
            int left = cellLeft(entry.x());
            int top = cellTop(entry.y());
            int right = cellLeft(entry.x() + entry.width() - 1) + cellW;
            int bottom = cellTop(entry.y() + entry.height() - 1) + cellH;
            float hover = contextMenuSlot < 0 ? gridCardHover.get(entry.menuSlot()) : 0.0F;
            boolean selected = entry.menuSlot() == heldMenuSlot || entry.menuSlot() == contextMenuSlot;
            FieldInventoryTheme.itemCard(graphics, modern, left, top, right, bottom, hover, selected);
        }

        // Pass 2: draw all stack icons and lightweight badges.
        boolean anyContract = false;
        for (GridEntry entry : entries) {
            int left = cellLeft(entry.x());
            int top = cellTop(entry.y());
            int right = cellLeft(entry.x() + entry.width() - 1) + cellW;
            int bottom = cellTop(entry.y() + entry.height() - 1) + cellH;
            drawGridStack(graphics, modern, entry.stack(), left, top, right, bottom, 1.0F);
            if (!anyContract && ContractItemMarker.needed(entry.stack())) {
                anyContract = true;
            }
        }

        // Pass 3: draw all contract stars in one batched flush.
        if (anyContract) {
            ContractItemMarker.drawBadges(graphics, () -> {
                for (GridEntry entry : entries) {
                    int left = cellLeft(entry.x());
                    int top = cellTop(entry.y());
                    int right = cellLeft(entry.x() + entry.width() - 1) + cellW;
                    int bottom = cellTop(entry.y() + entry.height() - 1) + cellH;
                    ContractItemMarker.emitBadge(graphics, entry.stack(), left, top, right, bottom);
                }
            });
        }

        // Pass 4: smoothly dim stacks excluded by an active backpack filter.
        for (GridEntry entry : entries) {
            int slot = entry.menuSlot();
            boolean excluded = backpackFilter != BackpackFilter.ALL && !backpackFilter.matches(entry.stack());
            float dim = (slot >= 0 && slot < slotFilterDim.length)
                    ? (slotFilterDim[slot] = UiAnim.approach(slotFilterDim[slot], excluded ? 1.0F : 0.0F, containerFrameDt, 20.0F))
                    : (excluded ? 1.0F : 0.0F);
            if (dim <= 0.01F) {
                continue;
            }
            int left = cellLeft(entry.x());
            int top = cellTop(entry.y());
            int right = cellLeft(entry.x() + entry.width() - 1) + cellW;
            int bottom = cellTop(entry.y() + entry.height() - 1) + cellH;
            // Keep the occupied footprint recognizable instead of making
            // excluded stacks look like free drop targets.
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 250.0F);
            roundRect(modern, left, top, right, bottom, UiAnim.scaleAlpha(0xD60C0D0F, dim), 4.0F);
            graphics.pose().popPose();
        }

        drawHeldPlacementPreview(graphics, modern, mouseX, mouseY);
    }

    /** Whisper-quiet center dots shown only while dragging an item across the open tray. */
    private void drawTraySnapDots(ExtendedGuiGraphics modern, int cellW, int cellH) {
        modern.setColor(0x3C686E78);
        for (int row = 0; row < GRID_ROWS; row++) {
            float cy = cellTop(row) + cellH * 0.5F;
            for (int column = 0; column < GRID_COLUMNS; column++) {
                if (occupiedCell(column, row)) {
                    continue;
                }
                float cx = cellLeft(column) + cellW * 0.5F;
                modern.fillRoundRect(cx - 1.0F, cy - 1.0F, cx + 1.0F, cy + 1.0F, 0.8F);
            }
        }
    }

    private int[] filterRect(BackpackFilter target) {
        int left = trayLeft();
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
        return font.width(filter.label()) + 20 + (filter.icon == null ? 0 : 18);
    }

    private void drawFilters(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        boolean disabled = heldMenuSlot >= 0 || !menu.getCarried().isEmpty();
        BackpackFilter[] filters = BackpackFilter.values();
        int hoveredFilterIdx = -1;
        if (!disabled) {
            for (int i = 0; i < filters.length; i++) {
                if (isInsideRect(mouseX, mouseY, filterRect(filters[i]))) {
                    hoveredFilterIdx = i;
                    break;
                }
            }
        }
        UiAnim.stepHoverArray(filterHover, hoveredFilterIdx, containerFrameDt, 20.0F);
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
            drawText(graphics, fitText(filter.label(), rect[2] - textLeft - 10),
                    textLeft, rect[1] + 9, color);
        }
    }

    private void drawGridStack(GuiGraphics graphics, ExtendedGuiGraphics modern, ItemStack stack,
                               int left, int top, int right, int bottom, float popScale) {
        String caliber = AmmoLabels.of(stack);
        int iconTop = top + (caliber.isEmpty() ? 7 : 15);
        int iconBottom = bottom - 7;
        int iconX = (left + right) / 2;
        int iconY = (iconTop + iconBottom) / 2;
        ItemStack iconStack = stack.getCount() > 1 ? stack.copyWithCount(1) : stack;
        if (!caliber.isEmpty()) {
            int badgeBottom = top + 14;
            int iconSize = Math.max(16, Math.min(right - left - 12, bottom - badgeBottom - 4));
            GlassItemIcons.renderScaled(graphics, font, iconStack,
                    iconX, (badgeBottom + bottom - 2) / 2, iconSize / 16.0F * popScale);
        } else if (right - left <= GRID_CELL_NORMAL + 2 && bottom - top <= GRID_CELL_NORMAL + 2) {
            GlassItemIcons.renderScaled(graphics, font, iconStack, iconX, iconY,
                    cellIconScale(Math.min(right - left, bottom - top)) * popScale, !ArmorConditionDisplay.applies(stack));
        } else {
            int boxW = Math.max(1, right - left - 14);
            int boxH = Math.max(1, iconBottom - iconTop);
            if (popScale < 0.999F) {
                graphics.pose().pushPose();
                graphics.pose().translate(iconX, iconY, 0.0F);
                graphics.pose().scale(popScale, popScale, 1.0F);
                GlassItemIcons.renderModel(graphics, font, iconStack, 0, 0,
                        boxW, boxH, !ArmorConditionDisplay.applies(stack));
                graphics.pose().popPose();
            } else {
                GlassItemIcons.renderModel(graphics, font, iconStack, iconX, iconY,
                        boxW, boxH, !ArmorConditionDisplay.applies(stack));
            }
        }
        ArmorConditionDisplay.drawBadge(graphics, font, stack, right, bottom);
        if (!ArmorConditionDisplay.applies(stack)) {
            drawCountBadge(graphics, stack, right, bottom);
        }
        if (stack.getItem() instanceof ArtefactContainerItem) {
            long occupied = ArtefactContainerItem.contents(stack).stream()
                    .filter(item -> !item.isEmpty()).count();
            drawContainerPips(graphics, modern, left, bottom, (int) occupied, ArtefactProperties.CAPACITY);
        }
        ArmorUpgradeIcon.drawCellBadge(graphics, stack, left, top, right, bottom);
        ArmorUpgradeIcon.drawUniqueBadge(graphics, stack, left, top, right, bottom);
        if (!caliber.isEmpty()) {
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 210.0F);
            fillPill(graphics, left + 3, top + 3, right - 3, top + 13, 0xD80D0E10);
            float textScale = Math.min(0.82F, (right - left - 10) / (float) Math.max(1, font.width(caliber)));
            graphics.pose().translate(iconX, top + 5.0F, 1.0F);
            graphics.pose().scale(textScale, textScale, 1.0F);
            drawText(graphics, caliber, -font.width(caliber) / 2, 0, COLOR_TEXT);
            graphics.pose().popPose();
        }
    }

    /** Crisp dark-backed stack count in the bottom-right corner so counts read on bright items. */
    private void drawCountBadge(GuiGraphics graphics, ItemStack stack, int right, int bottom) {
        if (stack.isEmpty() || stack.getCount() <= 1) {
            return;
        }
        String text = String.valueOf(stack.getCount());
        int textWidth = font.width(text);
        int x = right - 4 - textWidth;
        int y = bottom - 11;
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 220.0F);
        fillPill(graphics, x - 3, y - 1, right - 2, y + 9, 0xCC0B0C0E);
        drawText(graphics, text, x, y, COLOR_TEXT);
        graphics.pose().popPose();
    }

    /** Lightweight 1px-chamfered badge plate that batches into GuiGraphics without Modern UI flushes. */
    private static void fillPill(GuiGraphics graphics, int left, int top, int right, int bottom, int color) {
        if (right - left <= 2 || bottom - top <= 2) {
            graphics.fill(left, top, right, bottom, color);
            return;
        }
        graphics.fill(left + 1, top, right - 1, top + 1, color);
        graphics.fill(left, top + 1, right, bottom - 1, color);
        graphics.fill(left + 1, bottom - 1, right - 1, bottom, color);
    }

    /** Small chamber pips on backpack/loot artefact containers showing occupied slots at a glance. */
    private void drawContainerPips(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   int left, int bottom, int occupied, int capacity) {
        int pipSize = 5;
        int gap = 3;
        int startX = left + 6;
        int pipTop = bottom - 6 - pipSize;
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 215.0F);
        for (int i = 0; i < capacity; i++) {
            int x = startX + i * (pipSize + gap);
            roundRect(modern, x, pipTop, x + pipSize, pipTop + pipSize,
                    i < occupied ? COLOR_ACCENT : 0x554A4D52, 1.2F);
        }
        graphics.pose().popPose();
    }

    private static final String SORT_KEY = "R";
    private static final String SORT_LABEL_KEY = "g1.inventory.sort";

    private int[] sortButtonRect() {
        int top = TOOLBAR_TOP;
        int keyWidth = font.width(SORT_KEY) + 6;
        int width = 6 + keyWidth + 6 + 14 + 5 + font.width(tr(SORT_LABEL_KEY)) + 10;
        int right = trayRight();
        return new int[]{right - width, top, right, top + TOOLBAR_HEIGHT};
    }

    private void drawSortButton(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                int mouseX, int mouseY) {
        int[] rect = sortButtonRect();
        boolean disabled = heldMenuSlot >= 0 || !menu.getCarried().isEmpty();
        boolean hovered = !disabled && isInsideRect(mouseX, mouseY, rect);
        FieldInventoryTheme.control(modern, rect[0], rect[1], rect[2], rect[3],
                false, hovered, !disabled);
        int keyLeft = rect[0] + 6;
        int keyWidth = font.width(SORT_KEY) + 6;
        int textY = rect[1] + 9;
        FieldInventoryTheme.control(modern, keyLeft, rect[1] + 5,
                keyLeft + keyWidth, rect[3] - 5,
                false, false, !disabled);
        drawText(graphics, SORT_KEY, keyLeft + 3, textY,
                disabled ? COLOR_DIM : hovered ? COLOR_ACCENT : COLOR_MUTED);
        int iconLeft = keyLeft + keyWidth + 6;
        int labelColor = disabled ? COLOR_DIM : hovered ? COLOR_TEXT : COLOR_MUTED;
        InventoryUiIcons.draw(graphics, InventoryUiIcons.Icon.SORT, iconLeft, rect[1] + 6, 14, labelColor);
        drawText(graphics, tr(SORT_LABEL_KEY), iconLeft + 19, textY, labelColor);
    }

    private void requestSort() {
        if (heldMenuSlot >= 0 || !menu.getCarried().isEmpty() || contextMenuSlot >= 0) {
            return;
        }
        ModNetworking.sendToServer(new SortInventoryPacket());
    }

    private static final String TAKE_ALL_KEY = "X";
    private static final String TAKE_ALL_LABEL_KEY = "g1.inventory.take_all";

    private int[] takeAllButtonRect() {
        int top = lootTrayBottom() + 10;
        return new int[]{lootTrayLeft(), top, lootTrayRight(), top + 32};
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
        int groupWidth = keyWidth + 10 + font.width(tr(TAKE_ALL_LABEL_KEY));
        int startX = rect[0] + (rect[2] - rect[0] - groupWidth) / 2;
        FieldInventoryTheme.control(modern, startX, rect[1] + 6, startX + keyWidth,
                rect[3] - 6, false, false, ready);
        drawText(graphics, TAKE_ALL_KEY, startX + (keyWidth - font.width(TAKE_ALL_KEY)) / 2, textY,
                ready ? COLOR_TEXT : COLOR_DIM);
        drawText(graphics, tr(TAKE_ALL_LABEL_KEY), startX + keyWidth + 10, textY,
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
        long nowNanos = System.nanoTime();
        int hoveredRow = -1;
        float hoveredRowY = 0.0F;
        boolean hoveredDanger = false;

        if (contextMenuSlot >= 0) {
            ItemStack stack = contextStackAt(contextMenuSlot);
            if (stack.isEmpty() || (choosingSplit && !canSplitContextStack())) {
                closeContextMenu();
            } else if (choosingSplit) {
                int count = stack.getCount();
                splitAmount = Math.max(1, Math.min(count - 1, splitAmount));
                contextMenuWidth = CONTEXT_SPLIT_WIDTH;
                contextMenuX = Math.max(SHELL_LEFT + 8,
                        Math.min(SHELL_RIGHT - contextMenuWidth - 8, contextMenuX));
                contextMenuY = Math.max(SHELL_TOP + 8,
                        Math.min(SHELL_BOTTOM - CONTEXT_SPLIT_HEIGHT - 8, contextMenuY));
                contextMenuAnimator.setTargets(
                        new ContextMenuSnapshot(List.of(), true, splitAmount, count),
                        contextMenuX, contextMenuY, contextMenuWidth, CONTEXT_SPLIT_HEIGHT, true, 0);
            } else {
                List<ContextAction> actions = buildContextActions(stack);
                contextMenuWidth = contextMenuWidthFor(actions);
                int height = contextMenuHeightFor(actions);
                contextMenuX = Math.max(SHELL_LEFT + 8,
                        Math.min(SHELL_RIGHT - contextMenuWidth - 8, contextMenuX));
                contextMenuY = Math.max(SHELL_TOP + 8,
                        Math.min(SHELL_BOTTOM - height - 8, contextMenuY));
                contextMenuAnimator.setTargets(
                        new ContextMenuSnapshot(actions, false, 0, stack.getCount()),
                        contextMenuX, contextMenuY, contextMenuWidth, height, false, actions.size());
                hoveredRow = contextRowAt(actions, mouseX, mouseY);
                if (hoveredRow >= 0) {
                    hoveredRowY = contextRowTop(actions, hoveredRow);
                    hoveredDanger = actions.get(hoveredRow).danger();
                }
            }
        }

        if (!contextMenuAnimator.isVisible() && !contextMenuAnimator.isOpen()) {
            return;
        }
        ContextMenuAnimator.RenderState<ContextMenuSnapshot> state = contextMenuAnimator.update(
                nowNanos, hoveredRow, hoveredRowY, CONTEXT_ROW_HEIGHT, hoveredDanger);
        if (state == null || state.alpha() < 0.015F) {
            return;
        }

        float alpha = state.alpha();
        int drawWidth = Math.max(16, Math.round(state.width()));
        int drawHeight = Math.max(16, Math.round(state.height()));

        // Item renderers (especially TaCZ's large 3D models) use their own
        // positive Z offset. Put the complete popup above the item layer so
        // depth testing cannot let an icon punch through its background.
        graphics.pose().pushPose();
        if (state.settled()) {
            graphics.pose().translate(Math.round(state.x()), Math.round(state.y()), 500.0F);
        } else {
            float pivotX = state.flippedX() ? state.width() : 0.0F;
            float pivotY = state.flippedY() ? state.height() : 0.0F;
            graphics.pose().translate(state.x() + pivotX, state.y() + state.offsetY() + pivotY, 500.0F);
            graphics.pose().scale(state.scale(), state.scale(), 1.0F);
            graphics.pose().translate(-pivotX, -pivotY, 0.0F);
        }
        try {
            FieldInventoryTheme.contextPopup(graphics, modern, 0, 0, drawWidth, drawHeight, alpha);
            ContextMenuSnapshot snap = state.snapshot();
            if (snap.splitMode()) {
                float heightFit = Math.max(0.0F, Math.min(1.0F,
                        (state.height() - (CONTEXT_SPLIT_HEIGHT - 12.0F)) / 12.0F));
                float contentReveal = state.closing()
                        ? 1.0F
                        : smoothstep((state.modeBlend() - 0.20F) / 0.80F) * heightFit;
                drawSplitChooser(graphics, modern, mouseX, mouseY, drawWidth,
                        snap.splitAmount(), snap.splitMaxCount(), alpha * contentReveal, !state.closing());
                return;
            }

            float pillAlpha = state.hoverAlpha() * alpha;
            if (pillAlpha > 0.01F) {
                float pillY = state.hoverY();
                float pillH = state.hoverHeight() > 0.0F ? state.hoverHeight() : CONTEXT_ROW_HEIGHT;
                int fill = lerpColor(0x4E3A2B14, 0x5C6E2520, state.hoverDangerMix());
                int stroke = lerpColor(0x9EFFAF32, 0xB0E05E52, state.hoverDangerMix());
                modern.setColor(fadeColor(fill, pillAlpha));
                modern.fillRoundRect(CONTEXT_PAD_X, pillY, drawWidth - CONTEXT_PAD_X, pillY + pillH, 3.5F);
                modern.setColor(fadeColor(stroke, pillAlpha));
                modern.setStrokeWidth(0.65F);
                modern.strokeRoundRect(CONTEXT_PAD_X + 0.5F, pillY + 0.5F,
                        drawWidth - CONTEXT_PAD_X - 0.5F, pillY + pillH - 0.5F, 3.5F);
            }

            List<ContextAction> actions = snap.actions();
            for (int i = 0; i < actions.size(); i++) {
                ContextAction action = actions.get(i);
                float reveal = state.rowReveal(i);
                float rowAlpha = alpha * reveal;
                if (rowAlpha < 0.02F) {
                    continue;
                }
                float rowTop = contextRowTop(actions, i) + state.rowOffsetY(i);
                float rowHover = state.rowHoverAt(i);
                int textColor = action.danger()
                        ? lerpColor(COLOR_CONTEXT_DANGER, COLOR_CONTEXT_DANGER_HOVER, rowHover)
                        : lerpColor(COLOR_TEXT, COLOR_ACCENT, rowHover);
                float textX = CONTEXT_PAD_X + CONTEXT_ROW_TEXT_PAD_LEFT + rowHover * 1.5F;
                float textY = rowTop + (CONTEXT_ROW_HEIGHT - CONTEXT_TEXT_SIZE) * 0.5F;
                drawScaledText(graphics, action.label(), textX, textY,
                        fadeColor(textColor, rowAlpha), CONTEXT_TEXT_SIZE);
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawSplitChooser(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                  int mouseX, int mouseY, int width,
                                  int amount, int count, float alpha, boolean interactive) {
        if (alpha < 0.02F) {
            return;
        }
        int safeCount = Math.max(2, count);
        int safeAmount = Math.max(1, Math.min(safeCount - 1, amount));

        String label = Component.translatable("ui.raidpack.inventory.split_amount").getString();
        drawScaledText(graphics, label, 8.0F, 7.0F, fadeColor(COLOR_MUTED, alpha), CONTEXT_TEXT_SIZE);

        String countPart = " / " + safeCount;
        String amountPart = String.valueOf(safeAmount);
        int countWidth = scaledTextWidth(countPart, CONTEXT_TEXT_SIZE);
        int amountWidth = scaledTextWidth(amountPart, CONTEXT_TEXT_SIZE);
        drawScaledText(graphics, amountPart, width - 8.0F - countWidth - amountWidth, 7.0F,
                fadeColor(COLOR_ACCENT, alpha), CONTEXT_TEXT_SIZE);
        drawScaledText(graphics, countPart, width - 8.0F - countWidth, 7.0F,
                fadeColor(COLOR_DIM, alpha), CONTEXT_TEXT_SIZE);

        int trackLeft = 29;
        int trackRight = width - 29;
        float trackCenter = CONTEXT_SPLIT_STEP_Y + CONTEXT_SPLIT_STEP_SIZE * 0.5F;
        boolean sliderHovered = interactive && (draggingSplitSlider || splitSliderContains(mouseX, mouseY));
        modern.setColor(fadeColor(COLOR_CELL_BORDER, alpha));
        modern.fillRoundRect(trackLeft, trackCenter - 1.5F, trackRight, trackCenter + 1.5F, 1.5F);
        float fraction = (float) (safeAmount - 1) / Math.max(1, safeCount - 2);
        float knobX = trackLeft + (trackRight - trackLeft) * fraction;
        modern.setColor(fadeColor(sliderHovered ? COLOR_ACCENT : COLOR_ACCENT_SOFT, alpha));
        modern.fillRoundRect(trackLeft, trackCenter - 1.5F, Math.max(trackLeft + 1.0F, knobX),
                trackCenter + 1.5F, 1.5F);
        modern.setColor(fadeColor(sliderHovered ? FieldInventoryTheme.ACCENT_BRIGHT : COLOR_ACCENT, alpha));
        modern.fillRoundRect(knobX - 3.0F, trackCenter - 5.0F, knobX + 3.0F, trackCenter + 5.0F, 3.0F);

        drawSplitStep(graphics, modern, mouseX, mouseY, 7, "\u2212", alpha, interactive);
        drawSplitStep(graphics, modern, mouseX, mouseY, width - 7 - CONTEXT_SPLIT_STEP_SIZE, "+", alpha, interactive);

        int confirmLeft = 7;
        int confirmRight = width - 7;
        int confirmTop = CONTEXT_SPLIT_CONFIRM_TOP;
        int confirmBottom = confirmTop + CONTEXT_SPLIT_CONFIRM_HEIGHT;
        boolean hovered = interactive && isInside(mouseX, mouseY,
                contextMenuX + confirmLeft, contextMenuY + confirmTop,
                contextMenuX + confirmRight, contextMenuY + confirmBottom);
        modern.setColor(fadeColor(hovered ? 0x643E2D14 : 0x521E1F23, alpha));
        modern.fillRoundRect(confirmLeft, confirmTop, confirmRight, confirmBottom, 3.5F);
        modern.setColor(fadeColor(hovered ? COLOR_ACCENT : 0x88966B2B, alpha));
        modern.setStrokeWidth(hovered ? 0.8F : 0.65F);
        modern.strokeRoundRect(confirmLeft + 0.5F, confirmTop + 0.5F,
                confirmRight - 0.5F, confirmBottom - 0.5F, 3.5F);

        String confirm = Component.translatable("ui.raidpack.inventory.split").getString();
        float confirmWidth = scaledTextWidth(confirm, CONTEXT_TEXT_SIZE);
        drawScaledText(graphics, confirm, (width - confirmWidth) * 0.5F,
                confirmTop + (CONTEXT_SPLIT_CONFIRM_HEIGHT - CONTEXT_TEXT_SIZE) * 0.5F,
                fadeColor(hovered ? COLOR_ACCENT : COLOR_TEXT, alpha), CONTEXT_TEXT_SIZE);
    }

    private void drawSplitStep(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               int mouseX, int mouseY, int localLeft, String label,
                               float alpha, boolean interactive) {
        int top = CONTEXT_SPLIT_STEP_Y;
        int size = CONTEXT_SPLIT_STEP_SIZE;
        boolean hovered = interactive && isInside(mouseX, mouseY,
                contextMenuX + localLeft, contextMenuY + top,
                contextMenuX + localLeft + size, contextMenuY + top + size);
        modern.setColor(fadeColor(hovered ? 0x583A2B14 : 0x501B1C20, alpha));
        modern.fillRoundRect(localLeft, top, localLeft + size, top + size, 3.5F);
        modern.setColor(fadeColor(hovered ? COLOR_ACCENT_SOFT : COLOR_CELL_BORDER, alpha));
        modern.setStrokeWidth(0.6F);
        modern.strokeRoundRect(localLeft + 0.5F, top + 0.5F,
                localLeft + size - 0.5F, top + size - 0.5F, 3.5F);
        float labelWidth = scaledTextWidth(label, CONTEXT_TEXT_SIZE);
        drawScaledText(graphics, label, localLeft + (size - labelWidth) * 0.5F,
                top + (size - CONTEXT_TEXT_SIZE) * 0.5F,
                fadeColor(hovered ? COLOR_ACCENT : COLOR_TEXT, alpha), CONTEXT_TEXT_SIZE);
    }

    private boolean splitSliderContains(double mouseX, double mouseY) {
        return isInside(mouseX, mouseY,
                contextMenuX + 25, contextMenuY + CONTEXT_SPLIT_STEP_Y - 2,
                contextMenuX + contextMenuWidth - 25,
                contextMenuY + CONTEXT_SPLIT_STEP_Y + CONTEXT_SPLIT_STEP_SIZE + 2);
    }

    private void updateSplitSlider(double mouseX) {
        int max = contextStackAt(contextMenuSlot).getCount() - 1;
        double trackWidth = Math.max(1.0D, contextMenuWidth - 58);
        double fraction = Math.max(0.0D, Math.min(1.0D,
                (toDesignX(mouseX) - (contextMenuX + 29)) / trackWidth));
        splitAmount = 1 + (int) Math.round(fraction * (max - 1));
    }

    private List<ContextAction> buildContextActions(ItemStack stack) {
        List<ContextAction> actions = new ArrayList<>(6);
        if (RaidIntelData.hasIntel(stack)) {
            actions.add(new ContextAction(ContextActionKind.READ_INTEL,
                    Component.translatable("ui.raidpack.intel.read").getString(), false));
        }
        if (canOpenContextItem()) {
            actions.add(new ContextAction(ContextActionKind.OPEN_CASE,
                    Component.translatable("ui.raidpack.inventory.open_case").getString(), false));
        }
        if (canUseContextItem()) {
            actions.add(new ContextAction(ContextActionKind.USE_ITEM,
                    Component.translatable("ui.raidpack.inventory.use_item").getString(), false));
        }
        if (canPlaceContextItem()) {
            actions.add(new ContextAction(ContextActionKind.PLACE_ITEM,
                    Component.translatable("ui.raidpack.inventory.place").getString(), false));
        }
        if (canSplitContextStack()) {
            actions.add(new ContextAction(ContextActionKind.SPLIT_STACK,
                    Component.translatable("ui.raidpack.inventory.split").getString(), false));
        }
        actions.add(new ContextAction(ContextActionKind.DROP_STACK,
                stack.getCount() > 1 ? tr("g1.inventory.drop_stack") : tr("g1.inventory.drop"), true));
        return List.copyOf(actions);
    }

    private int contextMenuWidthFor(List<ContextAction> actions) {
        if (choosingSplit) {
            return CONTEXT_SPLIT_WIDTH;
        }
        int maxTextWidth = 0;
        for (ContextAction action : actions) {
            maxTextWidth = Math.max(maxTextWidth, scaledTextWidth(action.label(), CONTEXT_TEXT_SIZE));
        }
        int desired = maxTextWidth + CONTEXT_PAD_X * 2
                + CONTEXT_ROW_TEXT_PAD_LEFT + CONTEXT_ROW_TEXT_PAD_RIGHT + 4;
        return Math.max(CONTEXT_MIN_WIDTH, Math.min(CONTEXT_MAX_WIDTH, desired));
    }

    private int contextRowTop(List<ContextAction> actions, int index) {
        int y = CONTEXT_PAD_Y;
        for (int i = 0; i < index; i++) {
            y += CONTEXT_ROW_HEIGHT + CONTEXT_ROW_GAP;
        }
        if (index > 0 && index < actions.size() && actions.get(index).danger()) {
            y += CONTEXT_DANGER_EXTRA_GAP;
        }
        return y;
    }

    private int contextMenuHeightFor(List<ContextAction> actions) {
        if (choosingSplit) {
            return CONTEXT_SPLIT_HEIGHT;
        }
        if (actions.isEmpty()) {
            return CONTEXT_PAD_Y * 2 + CONTEXT_ROW_HEIGHT;
        }
        int last = actions.size() - 1;
        return contextRowTop(actions, last) + CONTEXT_ROW_HEIGHT + CONTEXT_PAD_Y;
    }

    private int contextRowAt(List<ContextAction> actions, double mouseX, double mouseY) {
        for (int i = 0; i < actions.size(); i++) {
            int top = contextMenuY + contextRowTop(actions, i);
            if (isInside(mouseX, mouseY,
                    contextMenuX + CONTEXT_PAD_X, top,
                    contextMenuX + contextMenuWidth - CONTEXT_PAD_X, top + CONTEXT_ROW_HEIGHT)) {
                return i;
            }
        }
        return -1;
    }

    private void executeContextAction(ContextActionKind kind) {
        switch (kind) {
            case READ_INTEL -> {
                ModNetworking.sendToServer(new ReadRaidIntelPacket(menu.containerId, contextMenuSlot));
                closeContextMenu();
            }
            case OPEN_CASE -> {
                lastStatusText = "";
                statusShownAtMs = 0L;
                if (minecraft != null && minecraft.gameMode != null) {
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                            ProjectYInventoryMenu.OPEN_ITEM_BUTTON + contextMenuSlot);
                }
                closeContextMenu();
            }
            case USE_ITEM -> {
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
            }
            case PLACE_ITEM -> {
                ItemStack expected = contextStackAt(contextMenuSlot).copy();
                ModNetworking.sendToServer(new UseInventoryConsumablePacket(
                        menu.containerId, contextMenuSlot, true));
                ProjectYUiSounds.itemPickup(expected);
                closeContextMenu();
                onClose();
            }
            case SPLIT_STACK -> enterSplitChooser();
            case DROP_STACK -> {
                ModNetworking.sendToServer(new DropInventoryItemPacket(contextMenuSlot));
                ProjectYUiSounds.itemDrop();
                closeContextMenu();
            }
        }
    }

    private void enterSplitChooser() {
        ItemStack stack = contextStackAt(contextMenuSlot);
        if (stack.getCount() <= 1) {
            return;
        }
        choosingSplit = true;
        int count = stack.getCount();
        splitAmount = count / 2 + count % 2;
        contextMenuWidth = CONTEXT_SPLIT_WIDTH;
        contextMenuX = Math.max(SHELL_LEFT + 8,
                Math.min(SHELL_RIGHT - contextMenuWidth - 8, contextMenuX));
        contextMenuY = Math.max(SHELL_TOP + 8,
                Math.min(SHELL_BOTTOM - CONTEXT_SPLIT_HEIGHT - 8, contextMenuY));
        contextMenuAnimator.setTargets(
                new ContextMenuSnapshot(List.of(), true, splitAmount, count),
                contextMenuX, contextMenuY, contextMenuWidth, CONTEXT_SPLIT_HEIGHT, true, 0);
        ProjectYUiSounds.click();
    }

    private void confirmSplitStack() {
        if (!canSplitContextStack()) {
            closeContextMenu();
            return;
        }
        ItemStack expected = contextStackAt(contextMenuSlot).copy();
        int count = expected.getCount();
        expected.setCount(1);
        ModNetworking.sendToServer(new SplitInventoryStackPacket(menu.containerId,
                contextMenuSlot, Math.min(splitAmount, count - 1), count, expected));
        backpackFilter = BackpackFilter.ALL;
        ProjectYUiSounds.itemPickup(expected);
        closeContextMenu();
    }

    private boolean canSplitContextStack() {
        return contextMenuSlot >= 0 && contextMenuSlot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT
                && contextStackAt(contextMenuSlot).getCount() > 1 && menu.getCarried().isEmpty();
    }

    private void renderFloatingStack(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        ItemStack floating = heldMenuSlot >= 0 ? contextStackAt(heldMenuSlot) : menu.getCarried();
        if (!floating.isEmpty()) {
            InventoryItemSize size = InventoryItemSize.resolve(floating);
            int cellW = gridCellWidth();
            int cellH = gridCellHeight();
            int strideX = cellW + GRID_GAP;
            int strideY = cellH + GRID_GAP;
            int width = size.width() * strideX - GRID_GAP;
            int height = size.height() * strideY - GRID_GAP;
            int x = Math.round((mouseX - originX) / layoutScale);
            int y = Math.round((mouseY - originY) / layoutScale);
            // Match the backpack footprint and keep the grabbed cell under
            // the pointer, just as heldPlacementAt does for the drop preview.
            int left = x - cellW / 2 - (heldMenuSlot >= 0 ? heldCellOffsetX * strideX : 0);
            int top = y - cellH / 2 - (heldMenuSlot >= 0 ? heldCellOffsetY * strideY : 0);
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

    private void drawHeldPlacementPreview(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                          int mouseX, int mouseY) {
        ItemStack held;
        int[] placement;
        boolean valid;
        if (heldMenuSlot >= 0 && heldMenuSlot < ProjectYInventoryMenu.ARMOR_SLOT) {
            held = contextStackAt(heldMenuSlot);
            placement = heldPlacementAt(mouseX, mouseY);
            if (placement == null || held.isEmpty()) {
                placementPreviewActive = false;
                previewAlpha = UiAnim.approach(previewAlpha, 0.0F, containerFrameDt, 28.0F);
                return;
            }
            valid = canPlaceOrSwap(placement[0], placement[1], heldMenuSlot);
        } else {
            held = heldMenuSlot >= 0 ? contextStackAt(heldMenuSlot) : menu.getCarried();
            placement = gridCellAt(mouseX, mouseY);
            if (placement == null || held.isEmpty()) {
                placementPreviewActive = false;
                previewAlpha = UiAnim.approach(previewAlpha, 0.0F, containerFrameDt, 28.0F);
                return;
            }
            valid = isPlacementAvailable(placement[0], placement[1], held, -1);
        }
        InventoryItemSize size = InventoryItemSize.resolve(held);
        float targetLeft = cellLeft(placement[0]);
        float targetTop = cellTop(placement[1]);
        float targetRight = cellLeft(placement[0] + size.width() - 1) + gridCellWidth();
        float targetBottom = cellTop(placement[1] + size.height() - 1) + gridCellHeight();
        if (!placementPreviewActive || previewAlpha <= 0.02F) {
            previewLeft = targetLeft;
            previewTop = targetTop;
            previewRight = targetRight;
            previewBottom = targetBottom;
            previewValidMix = valid ? 1.0F : 0.0F;
            placementPreviewActive = true;
        } else {
            previewLeft = UiAnim.approach(previewLeft, targetLeft, containerFrameDt, 30.0F, 0.25F);
            previewTop = UiAnim.approach(previewTop, targetTop, containerFrameDt, 30.0F, 0.25F);
            previewRight = UiAnim.approach(previewRight, targetRight, containerFrameDt, 30.0F, 0.25F);
            previewBottom = UiAnim.approach(previewBottom, targetBottom, containerFrameDt, 30.0F, 0.25F);
            previewValidMix = UiAnim.approach(previewValidMix, valid ? 1.0F : 0.0F, containerFrameDt, 22.0F);
        }
        previewAlpha = UiAnim.approach(previewAlpha, 1.0F, containerFrameDt, 24.0F);

        int fill = UiAnim.scaleAlpha(UiAnim.lerpArgb(0x32D94038, 0x2AFFAF32, previewValidMix), previewAlpha);
        int rim = UiAnim.scaleAlpha(UiAnim.lerpArgb(0xB8D94038, 0x98FFAF32, previewValidMix), previewAlpha);
        int brackets = UiAnim.scaleAlpha(UiAnim.lerpArgb(0xFFFF6E66, FieldInventoryTheme.ACCENT_BRIGHT, previewValidMix), previewAlpha);
        int left = Math.round(previewLeft);
        int top = Math.round(previewTop);
        int right = Math.round(previewRight);
        int bottom = Math.round(previewBottom);
        roundRect(modern, left + 1, top + 1, right - 1, bottom - 1, fill, 3.5F);
        modern.setColor(rim);
        modern.setStrokeWidth(0.85F);
        modern.strokeRoundRect(previewLeft + 0.5F, previewTop + 0.5F, previewRight - 0.5F, previewBottom - 0.5F, 4.0F);
        FieldInventoryTheme.cornerBrackets(modern, previewLeft, previewTop, previewRight, previewBottom, 4.0F, 9.0F, brackets, 1.35F);
    }

    private void drawPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           int left, int top, int right, int bottom) {
        FieldInventoryTheme.panel(graphics, modern, left, top, right, bottom);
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
        return font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("\u2026"))) + "\u2026";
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
        int cellW = gridCellWidth();
        int cellH = gridCellHeight();
        for (GridEntry entry : entries) {
            int left = cellLeft(entry.x());
            int top = cellTop(entry.y());
            int right = cellLeft(entry.x() + entry.width() - 1) + cellW;
            int bottom = cellTop(entry.y() + entry.height() - 1) + cellH;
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
        int strideX = gridCellWidth() + GRID_GAP;
        int strideY = gridCellHeight() + GRID_GAP;
        heldCellOffsetX = Math.max(0, Math.min(entry.width() - 1,
                (int) (localX / strideX)));
        heldCellOffsetY = Math.max(0, Math.min(entry.height() - 1,
                (int) (localY / strideY)));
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
                            instanceof com.raidpack.content.artefact.ArtefactContainerItem))) {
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
        ItemStack stack = contextStackAt(menuSlot);
        if (stack.isEmpty()) {
            return;
        }
        clearHeldItem();
        contextMenuSlot = menuSlot;
        choosingSplit = false;
        draggingSplitSlider = false;
        List<ContextAction> actions = buildContextActions(stack);
        contextMenuWidth = contextMenuWidthFor(actions);
        int height = contextMenuHeightFor(actions);
        int cursorX = (int) Math.round(toDesignX(mouseX));
        int cursorY = (int) Math.round(toDesignY(mouseY));
        boolean flippedX = cursorX + 4 + contextMenuWidth > SHELL_RIGHT - 8;
        boolean flippedY = cursorY + 2 + height > SHELL_BOTTOM - 8;
        int rawX = flippedX ? cursorX - contextMenuWidth - 4 : cursorX + 4;
        int rawY = flippedY ? cursorY - height - 2 : cursorY + 2;
        contextMenuX = Math.max(SHELL_LEFT + 8, Math.min(SHELL_RIGHT - contextMenuWidth - 8, rawX));
        contextMenuY = Math.max(SHELL_TOP + 8, Math.min(SHELL_BOTTOM - height - 8, rawY));
        contextMenuAnimator.open(System.nanoTime(),
                new ContextMenuSnapshot(actions, false, 0, stack.getCount()),
                contextMenuX, contextMenuY, contextMenuWidth, height,
                flippedX, flippedY, actions.size());
        ProjectYUiSounds.click();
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
        contextMenuAnimator.close(System.nanoTime());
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
        int left = EQUIPMENT_LEFT + 15 + index * (QUICK_SLOT_SIZE + QUICK_SLOT_GAP);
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
        List<ItemStack> stacks = new ArrayList<>(menu.getLootSlotCount());
        for (int slot = 0; slot < menu.getLootSlotCount(); slot++) {
            stacks.add(stackAt(menu.getLootSlotStart() + slot));
        }
        lootLayout = LootGridLayout.packStacks(LootGridLayout.COLUMNS, stacks);
        int columns = lootLayout.columns();
        int widthCell = (lootPanelInnerWidth() - (columns - 1) * GRID_GAP) / columns;
        // Every container shares the standard cell size; extra slots scroll
        // inside the fixed panel instead of stretching or shrinking it.
        lootCell = Math.max(LOOT_MIN_CELL, Math.min(GRID_CELL_LOOT, widthCell));
        lootScroll = Math.max(0, Math.min(lootScroll, lootMaxScroll()));
    }

    private int lootColumns() {
        return lootLayout.columns();
    }

    private int lootRows() {
        return lootLayout.rows();
    }

    private int lootTrayLeft() {
        return EQUIPMENT_LEFT + TRAY_PAD;
    }

    private int lootTrayRight() {
        return LOOT_PANEL_RIGHT - TRAY_PAD;
    }

    private int lootTrayBottom() {
        return lootGridBottom() + LOOT_TRAY_PAD;
    }

    private int lootPanelInnerWidth() {
        return (lootTrayRight() - lootTrayLeft()) - LOOT_TRAY_PAD * 2;
    }

    private int lootCellSize() {
        return lootCell;
    }

    private int lootGridWidth() {
        int columns = lootColumns();
        return columns * lootCellSize() + (columns - 1) * GRID_GAP;
    }

    private int lootGridLeft() {
        return lootTrayLeft() + LOOT_TRAY_PAD + (lootPanelInnerWidth() - lootGridWidth()) / 2;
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

    private int trayLeft() {
        return backpackPanelLeft() + TRAY_PAD;
    }

    private int trayRight() {
        return GRID_PANEL_RIGHT - TRAY_PAD;
    }

    private int gridCellWidth() {
        return menu.hasLootContainer() ? GRID_CELL_LOOT : GRID_CELL_NORMAL;
    }

    private int gridCellHeight() {
        return gridCellWidth();
    }

    private int gridTop() {
        int gridHeight = GRID_ROWS * gridCellHeight() + (GRID_ROWS - 1) * GRID_GAP;
        return TRAY_TOP + ((TRAY_BOTTOM - TRAY_TOP) - gridHeight) / 2;
    }

    private int gridWidth() {
        return GRID_COLUMNS * (gridCellWidth() + GRID_GAP) - GRID_GAP;
    }

    private int gridLeft() {
        return trayLeft() + ((trayRight() - trayLeft()) - gridWidth()) / 2;
    }

    private int[] gridCellAt(double mouseX, double mouseY) {
        double x = toDesignX(mouseX) - gridLeft();
        double y = toDesignY(mouseY) - gridTop();
        int strideX = gridCellWidth() + GRID_GAP;
        int strideY = gridCellHeight() + GRID_GAP;
        int gridWidth = GRID_COLUMNS * strideX - GRID_GAP;
        int gridHeight = GRID_ROWS * strideY - GRID_GAP;
        if (x < 0 || y < 0 || x >= gridWidth || y >= gridHeight) {
            return null;
        }
        int column = (int) (x / strideX);
        int row = (int) (y / strideY);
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
        return gridLeft() + column * (gridCellWidth() + GRID_GAP);
    }

    private int cellTop(int row) {
        return gridTop() + row * (gridCellHeight() + GRID_GAP);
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

    private static int fadeColor(int color, float alpha) {
        int baseAlpha = (color >>> 24) & 0xFF;
        int scaled = Math.round(baseAlpha * Math.max(0.0F, Math.min(1.0F, alpha)));
        return (scaled << 24) | (color & 0xFFFFFF);
    }

    private static int lerpColor(int from, int to, float t) {
        float k = Math.max(0.0F, Math.min(1.0F, t));
        int a = Math.round(((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * k);
        int r = Math.round(((from >>> 16) & 0xFF) + (((to >>> 16) & 0xFF) - ((from >>> 16) & 0xFF)) * k);
        int g = Math.round(((from >>> 8) & 0xFF) + (((to >>> 8) & 0xFF) - ((from >>> 8) & 0xFF)) * k);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * k);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static float smoothstep(float value) {
        float t = Math.max(0.0F, Math.min(1.0F, value));
        return t * t * (3.0F - 2.0F * t);
    }

    private int scaledTextWidth(String text, int size) {
        return Math.round(font.width(text) * (size / 9.0F));
    }

    private void drawScaledText(GuiGraphics graphics, String text, float x, float y, int color, int size) {
        // Minecraft treats text alpha < 4 as unspecified (0xFF opaque); skip tiny alpha to avoid flashes.
        if (((color >>> 24) & 0xFF) < 4) {
            return;
        }
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, Component.literal(text), 0, 0, color, false);
        graphics.pose().popPose();
    }

    private void drawText(GuiGraphics graphics, String text, int x, int y, int color) {
        graphics.drawString(font, Component.literal(text), x, y, color, false);
    }

    /** One status line for the backpack panel: whichever action spoke last. */
    private Component inventoryStatusMessage() {
        Component open = menu.inventoryActionError();
        return open.getString().isEmpty() ? menu.artefactActionError() : open;
    }

    private void drawInventoryStatus(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        String text = inventoryStatusMessage().getString();
        if (text.isEmpty()) {
            lastStatusText = "";
            statusShownAtMs = 0L;
            return;
        }
        long now = System.currentTimeMillis();
        if (!text.equals(lastStatusText)) {
            lastStatusText = text;
            statusShownAtMs = now;
            statusShakeElapsed = 0.0F;
        }
        if (statusShakeElapsed < STATUS_SHAKE_SEC) {
            statusShakeElapsed += containerFrameDt;
        }
        long elapsed = now - statusShownAtMs;
        if (elapsed >= STATUS_VISIBLE_MS + STATUS_FADE_MS) {
            return;
        }
        float fadeIn = UiAnim.easeOutCubic(elapsed / 120.0F);
        float fadeOut = elapsed > STATUS_VISIBLE_MS
                ? 1.0F - (elapsed - STATUS_VISIBLE_MS) / (float) STATUS_FADE_MS
                : 1.0F;
        float alpha = Math.max(0.0F, Math.min(1.0F, Math.min(fadeIn, fadeOut)));
        if (alpha < 0.02F) {
            return;
        }
        int maxWidth = (trayRight() - trayLeft()) - STATUS_PAD_X * 2 - 4;
        String shown = fitText(text, maxWidth);
        int textWidth = font.width(shown);
        int plateWidth = textWidth + STATUS_PAD_X * 2 + 4;
        int centerX = (trayLeft() + trayRight()) / 2;
        int shakeX = Math.round(UiAnim.dampedShake(statusShakeElapsed, STATUS_SHAKE_SEC, 2.5F, 3.0F));
        int slideY = Math.round((1.0F - fadeIn) * 4.0F);
        int left = centerX - plateWidth / 2 + shakeX;
        int right = left + plateWidth;
        int top = STATUS_TOP + slideY;
        int bottom = top + STATUS_HEIGHT;

        FieldInventoryTheme.contextPopup(graphics, modern, left, top, right, bottom, alpha);
        int barAlpha = Math.round(230 * alpha);
        GlassTheme.fillRoundRect(modern, left + 1, top + 5, left + 3, bottom - 5,
                withAlpha(COLOR_ACCENT, barAlpha), 1.0F);
        int textAlpha = Math.round(255 * alpha);
        drawText(graphics, shown, left + STATUS_PAD_X + 4, top + (STATUS_HEIGHT - font.lineHeight) / 2 + 1,
                withAlpha(COLOR_TEXT, textAlpha));
    }

    private enum ContextActionKind {
        READ_INTEL, OPEN_CASE, USE_ITEM, PLACE_ITEM, SPLIT_STACK, DROP_STACK
    }

    private record ContextAction(ContextActionKind kind, String label, boolean danger) {
    }

    private record ContextMenuSnapshot(List<ContextAction> actions, boolean splitMode,
                                       int splitAmount, int splitMaxCount) {
    }

    private record GridEntry(int menuSlot, ItemStack stack, int x, int y, int width, int height) {
    }
}
