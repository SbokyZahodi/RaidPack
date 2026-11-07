package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.armor.ArmorStats;
import com.example.examplemod.content.discovery.RaidIntelData;
import com.example.examplemod.inventory.InventoryItemSize;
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
import com.example.examplemod.network.SplitInventoryStackPacket;
import com.example.examplemod.network.TakeAllLootPacket;
import com.example.examplemod.network.TransferInventoryItemPacket;
import com.example.examplemod.simulation.api.Faction;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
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
    private static final int GRID_TOP = 152;

    private static final int SHELL_LEFT = 28;
    private static final int SHELL_TOP = 22;
    private static final int SHELL_RIGHT = 932;
    private static final int SHELL_BOTTOM = 530;

    private static final int EQUIPMENT_LEFT = 28;
    private static final int EQUIPMENT_TOP = 76;
    private static final int EQUIPMENT_RIGHT = 302;
    private static final int EQUIPMENT_BOTTOM = 492;
    private static final int WEAPON_SLOT_HEIGHT = 92;
    private static final int PRIMARY_WEAPON_TOP = 194;
    private static final int SECONDARY_WEAPON_TOP = 294;
    private static final int ARMOR_CARD_LEFT = EQUIPMENT_LEFT + 22;
    private static final int ARMOR_CARD_TOP = EQUIPMENT_TOP + 22;
    private static final int ARMOR_CARD_SIZE = 66;
    // The active-slot row: seven quick slots under the two weapon cards.
    // Seven cells of QUICK_SLOT_SIZE plus gaps span exactly the panel width
    // used by the weapon cards above.
    private static final int QUICK_SLOT_SIZE = 30;
    private static final int QUICK_SLOT_GAP = 5;
    private static final int QUICK_SLOT_HEIGHT = 54;
    private static final int QUICK_SLOT_TOP = 416;
    private static final int QUICK_SLOT_LABEL_TOP = 398;

    // Navigation above the panels: gear and armor protection share the left body.
    private static final String TAB_GEAR_LABEL = "ЭКИПИРОВКА";
    private static final String TAB_STATS_LABEL = "СТАТЫ";
    private static final int EQUIPMENT_TAB_TOP = 36;
    private static final int EQUIPMENT_TAB_HEIGHT = 32;
    private static final int EQUIPMENT_TAB_GAP = 6;
    private static final int EQUIPMENT_TAB_PAD = 14;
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
    private static final int ICON_EMPTY_PRIMARY_WIDTH = 768;
    private static final int ICON_EMPTY_PRIMARY_HEIGHT = 256;
    private static final int ICON_EMPTY_SECONDARY_WIDTH = 512;
    private static final int ICON_EMPTY_SECONDARY_HEIGHT = 341;
    private static final int ICON_EMPTY_ARMOR_WIDTH = 512;
    private static final int ICON_EMPTY_ARMOR_HEIGHT = 512;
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
    private static final float LOOT_SEARCH_SOUND_VOLUME = 0.7F;
    private static final float LOOT_FOUND_VOLUME = 0.28F;
    private static final int LOOT_POP_TICKS = 6;
    private static final int LOOT_REVEAL_SOUNDS = 6;

    private LootSearchPhase lootSearchPhase = LootSearchPhase.DONE;
    private boolean lootSearchStarted;
    private int lootScreenTicks;
    private int lootSearchTicks;
    private int lootSearchDuration;
    private int lootSearchRustlesLeft;
    private int lootRevealSoundsLeft;
    private int lootLastRevealSoundTick = -10;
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
    private static final int TOOLBAR_TOP = GRID_PANEL_TOP + 42;
    private static final int TOOLBAR_HEIGHT = 26;
    private static final String GRID_TITLE = "ИНВЕНТАРЬ";

    // Inventory-specific charcoal surfaces; other glass screens keep their palette.
    private static final int COLOR_SHELL_SHADOW = GlassTheme.SHELL_SHADOW;
    private static final int COLOR_PANEL = 0xD9101518;
    private static final int COLOR_PANEL_BORDER = 0x99626A6C;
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
            playLootSearchRustle();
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
        lootLastRevealSoundTick = -10;
        lootSearchOrder = LootSearchOrder.empty();
        lootSearchOrderLayout = null;
        lootSearchDuration = menu.getLootKind().searchTicks(menu.countLootItems());
        lootSearchRustlesLeft = menu.isLootSkinning() || lootSearchDuration <= LootContainerKind.EMPTY_TICKS
                ? 0 : 1;
        lootRevealSoundsLeft = LOOT_REVEAL_SOUNDS;
        playUiSound(menu.isLootSkinning() ? ExampleMod.LOOT_SKIN.get() : ExampleMod.LOOT_SEARCH.get(),
                1.0F, LOOT_SEARCH_SOUND_VOLUME);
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

    /** A quieter second rustle in the middle of the pass; skinning keeps its single gesture. */
    private void playLootSearchRustle() {
        if (lootSearchRustlesLeft <= 0 || lootSearchTicks < lootSearchDuration / 2) {
            return;
        }
        lootSearchRustlesLeft--;
        playUiSound(ExampleMod.LOOT_SEARCH.get(), 1.0F, LOOT_SEARCH_SOUND_VOLUME * 0.8F);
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
        if (lootRevealSoundsLeft <= 0 || lootSearchTicks - lootLastRevealSoundTick < 2) {
            return;
        }
        ItemStack stack = stackAt(menu.getLootSlotStart() + slot);
        Rarity rarity = stack.getRarity();
        float pitch = rarity == Rarity.RARE || rarity == Rarity.EPIC
                ? 0.92F : 1.08F + (lootRevealedCount % 3) * 0.03F;
        lootRevealSoundsLeft--;
        lootLastRevealSoundTick = lootSearchTicks;
        playUiSound(ExampleMod.LOOT_FOUND.get(), pitch, LOOT_FOUND_VOLUME);
    }

    private void finishLootSearch() {
        lootSearchPhase = LootSearchPhase.DONE;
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

    private void playUiSound(SoundEvent event, float pitch, float volume) {
        if (minecraft != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
        }
    }

    private void playLootSlotSound(ItemStack carriedBefore, ItemStack slotBefore, ClickType clickType) {
        if (clickType == ClickType.QUICK_MOVE) {
            ProjectYUiSounds.itemPlace();
            return;
        }
        if (!carriedBefore.isEmpty()) {
            ProjectYUiSounds.itemPlace();
        } else if (!slotBefore.isEmpty()) {
            ProjectYUiSounds.itemPickup();
        }
    }

    private void playEquipmentSlotSound(ItemStack carriedBefore, int menuSlot) {
        if (menuSlot == ProjectYInventoryMenu.ARMOR_SLOT) {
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
                && menuSlot < ProjectYInventoryMenu.MENU_SLOT_COUNT) {
            if (carriedBefore.isEmpty()) {
                if (!displayedLoadoutItem(menuSlot).isEmpty()) {
                    ProjectYUiSounds.itemPickup();
                }
            } else {
                ProjectYUiSounds.equipMenuSlot(menuSlot);
            }
            return;
        }
        if (!carriedBefore.isEmpty()) {
            ProjectYUiSounds.itemPlace();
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
                    GlassHoverCard.draw(graphics, modern, font, hoverCard,
                            toDesignX(mouseX), toDesignY(mouseY),
                            SHELL_LEFT, EQUIPMENT_TOP, SHELL_RIGHT, EQUIPMENT_BOTTOM,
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
                    ProjectYUiSounds.itemPickup();
                    closeContextMenu();
                    return true;
                }
                if (isInside(mouseX, mouseY, contextMenuX, contextMenuY,
                        contextMenuX + CONTEXT_MENU_WIDTH, contextMenuY + contextMenuHeight())) return true;
                closeContextMenu();
                return true;
            }
            boolean readable = RaidIntelData.hasIntel(contextStackAt(contextMenuSlot));
            boolean splittable = canSplitContextStack();
            if (readable && button == 0 && isInside(mouseX, mouseY,
                    contextMenuX + 7, contextMenuY + CONTEXT_ACTION_TOP,
                    contextMenuX + CONTEXT_MENU_WIDTH - 7, contextMenuY + CONTEXT_ACTION_TOP + CONTEXT_ROW_HEIGHT)) {
                ModNetworking.sendToServer(new ReadRaidIntelPacket(menu.containerId, contextMenuSlot));
                closeContextMenu();
                return true;
            }
            int splitRow = readable ? 1 : 0;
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
            ModNetworking.sendToServer(new TransferInventoryItemPacket(
                    heldMenuSlot, targetLootSlot));
            ProjectYUiSounds.itemPlace();
            clearHeldItem();
            return true;
        }

        if (targetLootSlot >= 0) {
            if (minecraft.gameMode != null && minecraft.player != null) {
                ItemStack carriedBefore = menu.getCarried();
                ItemStack slotBefore = stackAt(targetLootSlot);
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
                minecraft.gameMode.handleInventoryMouseClick(
                        menu.containerId, targetEntry.menuSlot(), button,
                        ClickType.QUICK_MOVE, minecraft.player);
                ProjectYUiSounds.itemPlace();
            }
            return true;
        }

        if (button == 0 && heldMenuSlot >= 0 && targetCell != null) {
            placeHeldItem(mouseX, mouseY);
            clearHeldItem();
            return true;
        }

        if (button == 0 && heldMenuSlot >= 0 && targetEquipmentSlot >= 0) {
            ModNetworking.sendToServer(new EquipInventoryItemPacket(
                    heldMenuSlot, targetEquipmentSlot));
            ProjectYUiSounds.equipMenuSlot(targetEquipmentSlot);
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
            ProjectYUiSounds.itemPickup();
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
        drawPanel(modern, EQUIPMENT_LEFT, EQUIPMENT_TOP, EQUIPMENT_RIGHT, EQUIPMENT_BOTTOM);

        if (equipmentStatsTab) {
            drawArmorStats(graphics, modern);
            return;
        }
        drawArmorCard(graphics, modern, mouseX, mouseY);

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
                selected ? 0xCC352B19 : hovered ? COLOR_CELL_HOVER : COLOR_CELL, 3.0F);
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
                    rect[1] + 10, EQUIPMENT_TAB_ICON_SIZE,
                    selected ? COLOR_ACCENT : COLOR_MUTED);
        }
        drawText(graphics, label, contentLeft + iconOffset, rect[1] + 12,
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
        ArmorStats stats = com.example.examplemod.armor.ArmorModifications.adjusted(
                com.example.examplemod.armor.ArmorModifications.module(stack),
                ArmorStats.get(ArmorStats.suitIdOf(stack)));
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
        drawText(graphics, "АКТИВНЫЕ СЛОТЫ", EQUIPMENT_LEFT + 18, QUICK_SLOT_LABEL_TOP, COLOR_MUTED);
        for (int loadoutSlot = ProjectYWeaponLoadout.QUICK_SLOT_START;
             loadoutSlot < ProjectYWeaponLoadout.SLOT_COUNT; loadoutSlot++) {
            int[] rect = quickSlotRect(loadoutSlot);
            int menuSlot = ProjectYInventoryMenu.PRIMARY_WEAPON_SLOT + loadoutSlot;
            boolean hovered = isInsideRect(mouseX, mouseY, rect);
            boolean active = menu.getWeaponLoadout().getActiveSlot() == loadoutSlot;

            roundRect(modern, rect[0] - 1, rect[1] - 1, rect[2] + 1, rect[3] + 1,
                    active || hovered ? COLOR_ACCENT : COLOR_CELL_BORDER, 4.0F);
            roundRect(modern, rect[0], rect[1], rect[2], rect[3],
                    active || hovered ? COLOR_CELL_HOVER : COLOR_CELL, 3.0F);

            String badge = String.valueOf(loadoutSlot + 1);
            drawText(graphics, badge, rect[0] + 4, rect[1] + 3,
                    active ? COLOR_ACCENT : COLOR_MUTED);

            ItemStack stack = displayedLoadoutItem(menuSlot);
            if (stack.isEmpty()) {
                drawEmptyCell(modern, rect[0] + 6, rect[1] + 21, rect[2] - 6, rect[3] - 6);
                continue;
            }
            GlassItemIcons.renderScaled(graphics, font, stack,
                    (rect[0] + rect[2]) / 2, rect[1] + 33,
                    cellIconScale(QUICK_SLOT_SIZE + 4));
        }
    }

    private void drawArmorCard(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int[] rect = armorCardRect();
        int left = ARMOR_CARD_LEFT;
        int top = ARMOR_CARD_TOP;
        int right = left + ARMOR_CARD_SIZE;
        boolean hovered = isInsideRect(mouseX, mouseY, rect);
        drawEquipmentCard(modern, rect, hovered, false);
        roundRect(modern, left, top, right, top + ARMOR_CARD_SIZE, COLOR_CELL, 4.0F);

        ItemStack stack = stackAt(ProjectYInventoryMenu.ARMOR_SLOT);
        if (stack.isEmpty()) {
            drawTextureIcon(graphics, ICON_EMPTY_ARMOR,
                    ICON_EMPTY_ARMOR_WIDTH, ICON_EMPTY_ARMOR_HEIGHT,
                    left + ARMOR_CARD_SIZE / 2, top + ARMOR_CARD_SIZE / 2 + 4,
                    ARMOR_CARD_SIZE - 10, ARMOR_CARD_SIZE - 10,
                    hovered ? 1.0F : 0.82F);
        } else {
            GlassItemIcons.renderScaled(graphics, font, stack, left + ARMOR_CARD_SIZE / 2,
                    top + ARMOR_CARD_SIZE / 2 + 2, cellIconScale(ARMOR_CARD_SIZE - 6));
            if (ArmorUpgradeIcon.hasModule(stack)) {
                // Same chevron as the hover card, so the fitted module is visible at a glance.
                ArmorUpgradeIcon.drawBadge(graphics, right - 3, top + 3, 12);
            }
        }

        if (!stack.isEmpty()) {
            int textLeft = right + 14;
            float titleScale = 1.3F;
            int availableWidth = (int) ((rect[2] - textLeft - 12) / titleScale);
            String title = fitText(GlassHoverCard.titleOf(stack), availableWidth);
            int textTop = top + (ARMOR_CARD_SIZE - Math.round(font.lineHeight * titleScale)) / 2;
            drawScaledLootText(graphics, title, textLeft, textTop, titleScale, COLOR_TEXT);
        }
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
        roundRect(modern, badgeX, badgeY, badgeX + 20, badgeY + 20,
                active ? COLOR_ACCENT : COLOR_CELL_BORDER, 3.0F);
        roundRect(modern, badgeX + 1, badgeY + 1, badgeX + 19, badgeY + 19, COLOR_CHIP, 2.0F);
        drawText(graphics, badge, badgeX + (20 - font.width(badge)) / 2, badgeY + 6,
                active ? COLOR_ACCENT : COLOR_MUTED);
        drawText(graphics, label, badgeX + 30, badgeY + 6, COLOR_MUTED);
        roundRect(modern, rect[0] + 8, rect[1] + 31, rect[2] - 8, rect[3] - 8, COLOR_CELL, 4.0F);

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
                    centerX, centerY, rect[2] - rect[0] - 32, 44, hovered ? 0.9F : 0.65F);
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
        roundRect(modern, rect[0] - 1, rect[1] - 1, rect[2] + 1, rect[3] + 1,
                hovered || active ? COLOR_ACCENT_SOFT : COLOR_PANEL_BORDER, 5.0F);
        roundRect(modern, rect[0], rect[1], rect[2], rect[3],
                hovered ? COLOR_CELL_HOVER : COLOR_CHIP, 4.0F);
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
            graphics.fill(left, top, left + fill, top + 3, COLOR_ACCENT);
        }
    }

    private void drawLootContainer(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   int mouseX, int mouseY) {
        int slotCount = menu.getLootSlotCount();
        drawPanel(modern, EQUIPMENT_LEFT, EQUIPMENT_TOP, LOOT_PANEL_RIGHT,
                takeAllButtonRect()[3] + 16);
        drawLootHeader(graphics, modern, mouseX, mouseY);

        boolean searching = lootSearchPhase == LootSearchPhase.SEARCHING;

        graphics.enableScissor((int) Math.floor(originX + lootGridLeft() * layoutScale),
                (int) Math.floor(originY + LOOT_TOP * layoutScale),
                (int) Math.ceil(originX + (lootGridLeft() + lootGridWidth()) * layoutScale),
                (int) Math.ceil(originY + lootGridBottom() * layoutScale));
        try {
            // Keep an empty grid under the item cards, just like the backpack.
            for (int row = 0; row < lootRows(); row++) {
                for (int column = 0; column < lootColumns(); column++) {
                    if (!lootLayout.hasSlotAt(column, row)) continue;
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
                drawText(graphics, "ПЕРЕПОЛНЕНИЕ — ЗАБЕРИТЕ ПРЕДМЕТЫ", lootGridLeft(),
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

        drawLootEmblem(graphics, modern, identity, accent);
        drawLootCloseButton(modern, mouseX, mouseY);

        int textLeft = LOOT_HEADER_TEXT_LEFT;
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
            // Identity and rank stay in one quiet line; the item count shares
            // the right edge instead of competing with the name.
            int rankX = textLeft;
            int chevrons = identity.rankTier();
            if (chevrons > 0) {
                rankX += drawRankChevrons(modern, textLeft, LOOT_HEADER_META_TOP + 4,
                        chevrons, accent) + 6;
            }
            String rank = "РАНГ: " + (identity.rankTitle().isEmpty() ? "—"
                    : identity.rankTitle().toUpperCase(java.util.Locale.ROOT));
            String count = itemCountLabel(menu.countLootItems());
            int countWidth = (int) Math.ceil(font.width(count) * LOOT_HEADER_META_SCALE);
            int rankMax = (int) Math.floor(
                    (textRight - countWidth - 12 - rankX) / LOOT_HEADER_META_SCALE);
            drawScaledLootText(graphics, fitText(rank, rankMax), rankX,
                    LOOT_HEADER_META_TOP, LOOT_HEADER_META_SCALE, COLOR_MUTED);
            drawScaledLootText(graphics, count, textRight - countWidth,
                    LOOT_HEADER_META_TOP, LOOT_HEADER_META_SCALE, COLOR_MUTED);
        }
    }

    /** A single emblem carries the container kind or the dead NPC's faction. */
    private void drawLootEmblem(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                LootNpcIdentity identity, int accent) {
        int left = LOOT_HEADER_EMBLEM_LEFT;
        int top = LOOT_HEADER_EMBLEM_TOP;
        if (identity != null) {
            if (identity.faction() == Faction.NONE) {
                drawScaledLootText(graphics, "?", left + 8, top + 6, 1.2F, COLOR_MUTED);
            } else {
                FactionHudGlyphs.draw(modern, identity.faction(), left + 2, top + 2, accent);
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

    private int drawRankChevrons(ExtendedGuiGraphics modern, int left, int centerY,
                                 int count, int color) {
        for (int index = 0; index < count; index++) {
            float x = left + index * 7;
            FieldHudArt.line(modern, x, centerY + 2, x + 3, centerY - 2, 1.0F, color);
            FieldHudArt.line(modern, x + 3, centerY - 2, x + 6, centerY + 2, 1.0F, color);
        }
        return count * 7;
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

        roundRect(modern, left, top, right, bottom,
                hovered ? COLOR_ACCENT
                        : settling ? menu.getLootKind().accent() : COLOR_ACCENT_SOFT, 4.0F);
        roundRect(modern, left + 1, top + 1, right - 1, bottom - 1,
                hovered ? COLOR_CELL_HOVER : COLOR_ITEM_CARD, 3.0F);

        drawGridStack(graphics, modern, stack, left, top, right, bottom, scale);
    }

    private void drawInventoryGrid(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        int panelLeft = backpackPanelLeft();
        int cell = gridCellSize();
        drawPanel(modern, panelLeft, GRID_PANEL_TOP, GRID_PANEL_RIGHT, GRID_PANEL_BOTTOM);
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
                    roundRect(modern, x, y, x + cell, y + cell, COLOR_ACCENT_SOFT, 4.0F);
                    roundRect(modern, x + 1, y + 1, x + cell - 1, y + cell - 1,
                            COLOR_CELL_HOVER, 3.0F);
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
            roundRect(modern, left, top, right, bottom,
                    held || hovered ? COLOR_ACCENT : COLOR_PANEL_BORDER, 4.0F);
            roundRect(modern, left + 1, top + 1, right - 1, bottom - 1,
                    held ? 0xEC352B1C : hovered ? COLOR_CELL_HOVER : COLOR_ITEM_CARD, 3.0F);

            drawGridStack(graphics, modern, entry.stack(), left, top, right, bottom, 1.0F);
            if (!matches) {
                // Keep the occupied footprint recognizable instead of making
                // excluded stacks look like free drop targets.
                graphics.pose().pushPose();
                graphics.pose().translate(0.0F, 0.0F, 250.0F);
                roundRect(modern, left, top, right, bottom, 0xD6101518, 4.0F);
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
        int fill = dimmed ? withAlpha(COLOR_CELL, 0x2A) : COLOR_CELL;
        int border = dimmed ? withAlpha(COLOR_CELL_BORDER, 0x3A) : COLOR_CELL_BORDER;
        roundRect(modern, left + 1, top + 1, right - 1, bottom - 1, fill, 3.0F);
        modern.setColor(border);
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

    private void drawFilters(GuiGraphics graphics, ExtendedGuiGraphics modern, int mouseX, int mouseY) {
        boolean disabled = heldMenuSlot >= 0 || !menu.getCarried().isEmpty();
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

    /** Balance shares the header with the title; the second row is reserved for actions. */
    private void drawBalance(GuiGraphics graphics) {
        String money = formatRoubles(menu.getRoubles()) + " ₽";
        String label = "БАЛАНС";
        int moneyX = backpackPanelLeft() + 16 + font.width(GRID_TITLE) + 24;
        int moneyY = GRID_PANEL_TOP + 13;
        drawText(graphics, label, moneyX, moneyY, COLOR_MUTED);
        drawText(graphics, money, moneyX + font.width(label) + 6, moneyY, COLOR_ACCENT);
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
        int outer = hovered ? COLOR_ACCENT : ready ? COLOR_ACCENT_SOFT : COLOR_CELL_BORDER;
        roundRect(modern, rect[0], rect[1], rect[2], rect[3], outer, 5.0F);
        roundRect(modern, rect[0] + 1, rect[1] + 1, rect[2] - 1, rect[3] - 1,
                hovered ? 0xE845361F : ready ? 0xDE352B19 : COLOR_CELL, 4.0F);
        int keyWidth = Math.max(20, font.width(TAKE_ALL_KEY) + 10);
        int textY = rect[1] + (rect[3] - rect[1] - 9) / 2;
        int groupWidth = keyWidth + 10 + font.width(TAKE_ALL_LABEL);
        int startX = rect[0] + (rect[2] - rect[0] - groupWidth) / 2;
        roundRect(modern, startX, rect[1] + 6, startX + keyWidth, rect[3] - 6,
                ready ? COLOR_ACCENT_SOFT : COLOR_CELL_BORDER, 2.0F);
        roundRect(modern, startX + 1, rect[1] + 7, startX + keyWidth - 1, rect[3] - 7,
                COLOR_CHIP, 1.0F);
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
            roundRect(modern, contextMenuX, contextMenuY,
                    contextMenuX + CONTEXT_MENU_WIDTH, contextMenuY + height,
                    0x99626A6C, 7.0F);
            roundRect(modern, contextMenuX + 1, contextMenuY + 1,
                    contextMenuX + CONTEXT_MENU_WIDTH - 1, contextMenuY + height - 1,
                    0xF0141B1E, 6.0F);
            if (choosingSplit && canSplitContextStack()) {
                drawSplitChooser(graphics, modern, mouseX, mouseY, stack.getCount());
                return;
            }
            int row = 0;
            if (readable) {
                drawContextRow(graphics, modern, mouseX, mouseY, row++,
                        Component.translatable("ui.examplemod.intel.read").getString(), false);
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
        roundRect(modern, left, center - 2, right, center + 2, 0x70414B4D, 2.0F);
        int knob = left + (int) Math.round((right - left) * ((double) (splitAmount - 1) / Math.max(1, count - 2)));
        roundRect(modern, left, center - 2, Math.max(left + 1, knob), center + 2, COLOR_ACCENT_SOFT, 2.0F);
        roundRect(modern, knob - 5, center - 7, knob + 5, center + 7, COLOR_ACCENT, 4.0F);
        drawSplitStep(graphics, modern, mouseX, mouseY, contextMenuX + 9, "−");
        drawSplitStep(graphics, modern, mouseX, mouseY, contextMenuX + CONTEXT_MENU_WIDTH - 31, "+");
        int top = contextMenuY + 77;
        boolean hovered = isInside(mouseX, mouseY, contextMenuX + 7, top,
                contextMenuX + CONTEXT_MENU_WIDTH - 7, top + 30);
        roundRect(modern, contextMenuX + 7, top, contextMenuX + CONTEXT_MENU_WIDTH - 7, top + 30,
                hovered ? COLOR_ACCENT_SOFT : 0x70414B4D, 4.0F);
        roundRect(modern, contextMenuX + 8, top + 1, contextMenuX + CONTEXT_MENU_WIDTH - 8, top + 29,
                hovered ? 0xE82C3536 : 0xC4182023, 3.0F);
        String confirm = Component.translatable("ui.examplemod.inventory.split").getString();
        drawText(graphics, confirm, contextMenuX + (CONTEXT_MENU_WIDTH - font.width(confirm)) / 2,
                top + 11, hovered ? COLOR_ACCENT : COLOR_TEXT);
    }

    private void drawSplitStep(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               int mouseX, int mouseY, int left, String label) {
        int top = contextMenuY + 47;
        boolean hovered = isInside(mouseX, mouseY, left, top, left + 22, top + 22);
        roundRect(modern, left, top, left + 22, top + 22, hovered ? COLOR_ACCENT_SOFT : 0x70414B4D, 3.0F);
        roundRect(modern, left + 1, top + 1, left + 21, top + 21, 0xC4182023, 2.0F);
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
        roundRect(modern, left, top, right, top + CONTEXT_ROW_HEIGHT,
                hovered ? COLOR_ACCENT_SOFT : 0x70414B4D, 4.0F);
        roundRect(modern, left + 1, top + 1, right - 1, top + CONTEXT_ROW_HEIGHT - 1,
                hovered ? 0xE82C3536 : 0xC4182023, 3.0F);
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
                roundRect(modern, left, top, left + width, top + height, COLOR_ACCENT, 4.0F);
                roundRect(modern, left + 1, top + 1, left + width - 1, top + height - 1,
                        COLOR_ITEM_CARD, 3.0F);
                drawGridStack(graphics, modern, floating, left, top, left + width, top + height, 1.0F);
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
        drawText(graphics, title, left + 16, top + 14, COLOR_TEXT);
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
        ProjectYUiSounds.itemPickup();
    }

    private void placeHeldItem(double mouseX, double mouseY) {
        int equipment = equipmentSlotAt(mouseX, mouseY);
        if (equipment >= 0) {
            if (equipment != heldMenuSlot) {
                ModNetworking.sendToServer(new EquipInventoryItemPacket(heldMenuSlot, equipment));
                ProjectYUiSounds.equipMenuSlot(equipment);
            }
            return;
        }
        int loot = lootSlotAt(mouseX, mouseY);
        if (loot >= 0 && heldMenuSlot < ProjectYInventoryMenu.PLAYER_SLOT_COUNT) {
            ModNetworking.sendToServer(new TransferInventoryItemPacket(heldMenuSlot, loot));
            ProjectYUiSounds.itemPlace();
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
            ProjectYUiSounds.itemPlace();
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
            ProjectYUiSounds.itemPlace();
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
                + (canSplitContextStack() ? 1 : 0);
        return CONTEXT_ACTION_TOP * 2 + CONTEXT_ROW_HEIGHT + (rows - 1) * CONTEXT_ROW_STEP;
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
        return new int[]{EQUIPMENT_LEFT + 16, EQUIPMENT_TOP + 16,
                EQUIPMENT_RIGHT - 16, PRIMARY_WEAPON_TOP - 12};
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
        if (menu.hasLootContainer() || equipmentStatsTab) {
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
        int bestCell = Math.min(
                (lootPanelInnerWidth() - (columns - 1) * GRID_GAP) / columns,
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

    private String formatRoubles(int roubles) {
        return String.format(java.util.Locale.ROOT, "%,d", roubles).replace(',', ' ');
    }

    private record GridEntry(int menuSlot, ItemStack stack, int x, int y, int width, int height) {
    }
}
