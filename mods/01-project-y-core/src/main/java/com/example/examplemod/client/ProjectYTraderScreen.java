package com.example.examplemod.client;

import com.example.examplemod.inventory.InventoryItemSize;
import com.example.examplemod.network.BuyTraderOfferPacket;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import com.example.examplemod.trade.ProjectYTradeCatalog.Sub;
import com.example.examplemod.trade.TraderTrade;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Base trader storefront.
 *
 * <p>Drawn in the shared 960x540 design space like the PDA and inventory.
 * The header carries the trader brand mark and the rouble balance; the left
 * column holds the category tabs with stock badges. Rating stays
 * internal to purchase eligibility. The right panel is an inventory-style grid:
 * equipment keeps its backpack footprint, while ammo has a wider caliber/bundle card. A left-click
 * on an unlocked card sends an authoritative purchase request. The grid
 * scrolls with the mouse wheel when stock exceeds the viewport.</p>
 */
public final class ProjectYTraderScreen extends Screen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = 28;
    private static final int SHELL_TOP = 34;
    private static final int SHELL_RIGHT = 932;
    private static final int SHELL_BOTTOM = 522;
    private static final int HEADER_BOTTOM = 86;
    private static final int FOOTER_TOP = 488;

    private static final int NAV_LEFT = SHELL_LEFT;
    private static final int NAV_RIGHT = 216;
    private static final int NAV_TOP = 94;
    private static final int NAV_BOTTOM = 480;
    private static final int NAV_TAB_OFFSET = 38;
    private static final int NAV_TAB_HEIGHT = 44;
    private static final int NAV_TAB_PITCH = 52;
    private static final int LIST_LEFT = 224;
    private static final int LIST_RIGHT = SHELL_RIGHT;
    private static final int LIST_TOP = NAV_TOP;
    private static final int CHIP_TOP = LIST_TOP + 34;
    private static final int CHIP_HEIGHT = 26;
    private static final int CHIP_PITCH = CHIP_HEIGHT + 4;
    private static final int LIST_VIEW_BOTTOM = NAV_BOTTOM - 12;

    private static final int GRID_COLUMNS = 10;
    private static final int GRID_CELL = 60;
    private static final int GRID_GAP = 6;
    private static final int GRID_STRIDE = GRID_CELL + GRID_GAP;
    private static final int PRICE_BAR = 14;
    private static final int SCROLL_LEFT = LIST_RIGHT - 14;
    private static final int SCROLL_RIGHT = LIST_RIGHT - 10;

    private static final int CLOSE_LEFT = LIST_RIGHT - 102;
    private static final int CLOSE_RIGHT = LIST_RIGHT - 10;
    private static final int CLOSE_TOP = 44;
    private static final int CLOSE_BOTTOM = 74;

    // Charcoal glass and amber match the approved inventory art direction.
    private static final int COLOR_PANEL = 0xD9101518;
    private static final int COLOR_PANEL_BORDER = 0x99626A6C;
    private static final int COLOR_ROW = 0xC4182023;
    private static final int COLOR_ROW_HOVER = 0xE82C3536;
    private static final int COLOR_ROW_ACTIVE = 0xDE352B19;
    private static final int COLOR_ROW_LOCKED = 0xC0101518;
    private static final int COLOR_CELL_BORDER = 0x70414B4D;
    private static final int COLOR_TEXT = GlassTheme.TEXT;
    private static final int COLOR_MUTED = GlassTheme.MUTED;
    private static final int COLOR_DIM = GlassTheme.DIM;
    private static final int COLOR_ACCENT = GlassTheme.ACCENT;
    private static final int COLOR_ACCENT_BRIGHT = 0xFFFFC566;
    private static final int COLOR_ACCENT_SOFT = GlassTheme.ACCENT_SOFT;
    private static final int COLOR_LOCK = GlassTheme.DANGER;
    private static final int COLOR_LOCK_CHIP = 0xD12B211D;
    private static final int COLOR_SCROLL_TRACK = 0xB3182023;
    private static final int COLOR_SCROLL_THUMB = GlassTheme.ACCENT;
    private static final int COLOR_CARD = 0xDA212A2C;
    private static final int COLOR_CARD_LOCKED = 0xDA171D20;

    private record ChipRect(Sub sub, int left, int top, int right, int bottom) {
    }

    private record GridOffer(ProjectYTradeCatalog.Offer offer, int x, int y, int width, int height) {
        int left() {
            return cellLeft(x);
        }

        int top(int scrollPixels, int gridTop) {
            return gridTop + y * GRID_STRIDE - scrollPixels;
        }

        int right() {
            return cellLeft(x + width - 1) + GRID_CELL;
        }

        int bottom(int scrollPixels, int gridTop) {
            return top(scrollPixels, gridTop) + height * GRID_STRIDE - GRID_GAP;
        }
    }

    private final String traderId;
    private final int factionIndex;
    private int rating;
    private int roubles;
    private ProjectYTradeCatalog.Category activeTab = ProjectYTradeCatalog.Category.WEAPONS;
    private ProjectYTradeCatalog.Sub activeSub;
    private List<ChipRect> chipRects = List.of();
    private int chipRowCount = 1;
    private List<GridOffer> gridOffers = List.of();
    private int gridRowCount;
    private int scrollPixels;
    private float layoutScale = 1.0F;
    private float originX;
    private float originY;

    public ProjectYTraderScreen(String traderId, int factionIndex, int rating, int roubles) {
        super(Component.translatable("screen.examplemod.trader"));
        this.traderId = traderId == null ? "" : traderId;
        this.factionIndex = factionIndex;
        this.rating = rating;
        this.roubles = roubles;
    }

    public String traderId() {
        return traderId;
    }

    public void onSync(int nextRating, int nextRoubles) {
        rating = nextRating;
        roubles = nextRoubles;
        refreshGrid();
        scrollPixels = Math.min(scrollPixels, maxScroll());
    }

    @Override
    protected void init() {
        updateLayout();
        refreshGrid();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        refreshGrid();
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        GlassTheme.drawBackdrop(graphics, width, height);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawHeader(graphics, modern, designMouseX, designMouseY);
            drawNavigation(graphics, modern, designMouseX, designMouseY);
            drawOffers(graphics, modern, designMouseX, designMouseY);
            drawFooter(graphics, modern);
            GridOffer hovered = offerAt(designMouseX, designMouseY);
            if (hovered != null) {
                GlassHoverCard.draw(graphics, modern, font, hoverContent(hovered.offer()),
                        designMouseX, designMouseY, SHELL_LEFT, NAV_TOP, SHELL_RIGHT, FOOTER_TOP,
                        COLOR_ACCENT, COLOR_ACCENT_SOFT);
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return true;
        }
        refreshGrid();
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        if (inside(designMouseX, designMouseY, CLOSE_LEFT, CLOSE_TOP, CLOSE_RIGHT, CLOSE_BOTTOM)) {
            onClose();
            return true;
        }

        ProjectYTradeCatalog.Category tab = tabAt(designMouseX, designMouseY);
        if (tab != null) {
            if (activeTab != tab) {
                activeSub = null;
                ProjectYUiSounds.click();
            }
            activeTab = tab;
            scrollPixels = 0;
            refreshGrid();
            return true;
        }

        ChipRect chip = chipAt(designMouseX, designMouseY);
        if (chip != null) {
            if (activeSub != chip.sub()) {
                ProjectYUiSounds.click();
            }
            activeSub = chip.sub();
            scrollPixels = 0;
            refreshGrid();
            return true;
        }

        GridOffer entry = offerAt(designMouseX, designMouseY);
        if (entry != null) {
            ProjectYTradeCatalog.Offer offer = entry.offer();
            if (offer.isUnlocked(rating) && roubles >= offer.price()) {
                ProjectYUiSounds.coin();
                ModNetworking.sendToServer(new BuyTraderOfferPacket(traderId, offer.id()));
            } else {
                ProjectYUiSounds.itemDeny();
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollDelta) {
        refreshGrid();
        double designMouseY = toDesignY(mouseY);
        double designMouseX = toDesignX(mouseX);
        if (designMouseX >= LIST_LEFT && designMouseX < LIST_RIGHT
                && designMouseY >= listViewTop() && designMouseY < LIST_VIEW_BOTTOM
                && maxScroll() > 0) {
            scrollPixels = clampScroll(scrollPixels - (int) Math.signum(scrollDelta) * GRID_STRIDE);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollDelta);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_E) {
            onClose();
            return true;
        }
        if (keyCode >= GLFW.GLFW_KEY_1
                && keyCode < GLFW.GLFW_KEY_1 + ProjectYTradeCatalog.Category.values().length) {
            ProjectYTradeCatalog.Category next =
                    ProjectYTradeCatalog.Category.values()[keyCode - GLFW.GLFW_KEY_1];
            if (activeTab != next) {
                ProjectYUiSounds.click();
            }
            activeTab = next;
            activeSub = null;
            scrollPixels = 0;
            refreshGrid();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private List<ProjectYTradeCatalog.Offer> visibleOffers() {
        return ProjectYTradeCatalog.visible(activeTab, activeSub, rating);
    }

    private int listViewTop() {
        return CHIP_TOP + chipRowCount * CHIP_PITCH + 8;
    }

    private int gridTop() {
        return listViewTop() + 4;
    }

    private static int cellLeft(int column) {
        return LIST_LEFT + 14 + column * GRID_STRIDE;
    }

    private int maxScroll() {
        if (gridRowCount <= 0) {
            return 0;
        }
        int totalHeight = gridRowCount * GRID_STRIDE - GRID_GAP;
        return Math.max(0, totalHeight - (LIST_VIEW_BOTTOM - gridTop()));
    }

    private int clampScroll(int value) {
        return Math.max(0, Math.min(maxScroll(), value));
    }

    private void refreshGrid() {
        chipRects = layoutChips();
        List<ProjectYTradeCatalog.Offer> offers = visibleOffers();
        List<boolean[]> occupied = new ArrayList<>();
        List<GridOffer> packed = new ArrayList<>(offers.size());
        int maxRow = 0;
        for (ProjectYTradeCatalog.Offer offer : offers) {
            InventoryItemSize size = InventoryItemSize.resolve(offer.previewStack());
            // Caliber is the primary identifier: give ammo a full-size header
            // above the sprite instead of squeezing it into a small side column.
            int cardWidth = offer.ammoId() != null ? 2 : size.width();
            int cardHeight = offer.ammoId() != null ? 2 : size.height();
            int[] position = findFreePosition(occupied, cardWidth, cardHeight);
            occupy(occupied, position[0], position[1], cardWidth, cardHeight);
            packed.add(new GridOffer(offer, position[0], position[1], cardWidth, cardHeight));
            maxRow = Math.max(maxRow, position[1] + cardHeight);
        }
        gridOffers = List.copyOf(packed);
        gridRowCount = maxRow;
        scrollPixels = clampScroll(scrollPixels);
    }

    private static int[] findFreePosition(List<boolean[]> occupied, int itemWidth, int itemHeight) {
        int row = 0;
        while (true) {
            ensureRows(occupied, row + itemHeight);
            for (int column = 0; column <= GRID_COLUMNS - itemWidth; column++) {
                if (fits(occupied, column, row, itemWidth, itemHeight)) {
                    return new int[]{column, row};
                }
            }
            row++;
        }
    }

    private static void ensureRows(List<boolean[]> occupied, int count) {
        while (occupied.size() < count) {
            occupied.add(new boolean[GRID_COLUMNS]);
        }
    }

    private static boolean fits(List<boolean[]> occupied, int x, int y, int width, int height) {
        for (int row = y; row < y + height; row++) {
            boolean[] cells = occupied.get(row);
            for (int column = x; column < x + width; column++) {
                if (cells[column]) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void occupy(List<boolean[]> occupied, int x, int y, int width, int height) {
        ensureRows(occupied, y + height);
        for (int row = y; row < y + height; row++) {
            boolean[] cells = occupied.get(row);
            for (int column = x; column < x + width; column++) {
                cells[column] = true;
            }
        }
    }

    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            double mouseX, double mouseY) {
        drawSurface(modern, SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, HEADER_BOTTOM);
        GlassTheme.fillRoundRect(modern, 40, 44, 74, 76, COLOR_ROW, 4);
        PdaGlyphs.draw(modern, PdaGlyphs.Icon.COIN, 46, 49, 22, COLOR_ACCENT);
        drawText(graphics, Component.translatable("trader.examplemod.title",
                TraderTrade.displayName(traderId)), 88, 54, COLOR_TEXT, 12);
        Component traderRole = TraderTrade.roleName(traderId);
        if (!traderRole.getString().isBlank()) {
            drawText(graphics, traderRole, 88, 72, COLOR_MUTED, 7);
        }

        drawTextRight(graphics, Component.translatable("trader.examplemod.balance"),
                CLOSE_LEFT - 22, 45, COLOR_MUTED, 7);
        drawTextRight(graphics, Component.literal(formatRoubles(roubles) + " ₽"),
                CLOSE_LEFT - 22, 60, COLOR_ACCENT, 12);

        boolean hovered = inside(mouseX, mouseY, CLOSE_LEFT, CLOSE_TOP, CLOSE_RIGHT, CLOSE_BOTTOM);
        GlassTheme.fillRoundRect(modern, CLOSE_LEFT, CLOSE_TOP, CLOSE_RIGHT, CLOSE_BOTTOM,
                hovered ? COLOR_ACCENT_SOFT : COLOR_CELL_BORDER, 4);
        modern.setColor(hovered ? COLOR_ROW_HOVER : COLOR_ROW);
        modern.fillRoundRect(CLOSE_LEFT + 1, CLOSE_TOP + 1, CLOSE_RIGHT - 1, CLOSE_BOTTOM - 1, 3.0F);
        int labelX = drawKeycap(graphics, modern, "Esc", CLOSE_LEFT + 11, CLOSE_TOP + 12);
        drawText(graphics, Component.translatable("trader.examplemod.close").getString().toUpperCase(Locale.ROOT),
                labelX + 7, CLOSE_TOP + 12, hovered ? COLOR_TEXT : COLOR_MUTED, 8);
    }

    private void drawNavigation(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                double mouseX, double mouseY) {
        drawSurface(modern, NAV_LEFT, NAV_TOP, NAV_RIGHT, NAV_BOTTOM);
        ProjectYTradeCatalog.Category[] tabs = ProjectYTradeCatalog.Category.values();
        for (int index = 0; index < tabs.length; index++) {
            int top = NAV_TOP + NAV_TAB_OFFSET + index * NAV_TAB_PITCH;
            boolean selected = activeTab == tabs[index];
            boolean hovered = inside(mouseX, mouseY, NAV_LEFT + 8, top,
                    NAV_RIGHT - 8, top + NAV_TAB_HEIGHT);
            GlassTheme.fillRoundRect(modern, NAV_LEFT + 10, top, NAV_RIGHT - 10, top + NAV_TAB_HEIGHT,
                    selected ? COLOR_ACCENT : hovered ? COLOR_PANEL_BORDER : COLOR_CELL_BORDER, 4);
            GlassTheme.fillRoundRect(modern, NAV_LEFT + 11, top + 1, NAV_RIGHT - 11, top + NAV_TAB_HEIGHT - 1,
                    selected ? COLOR_ROW_ACTIVE : hovered ? COLOR_ROW_HOVER : COLOR_ROW, 3);
            PdaGlyphs.draw(modern, categoryIcon(tabs[index]), NAV_LEFT + 18, top + 12, 17,
                    selected ? COLOR_ACCENT : COLOR_MUTED);
            drawText(graphics, Component.translatable(tabKey(tabs[index])),
                    NAV_LEFT + 48, top + 17, selected || hovered ? COLOR_TEXT : COLOR_MUTED, 9);
            drawTextRight(graphics, Component.literal(String.valueOf(
                            ProjectYTradeCatalog.visibleCount(tabs[index], rating))),
                    NAV_RIGHT - 20, top + 17, COLOR_MUTED, 8);
        }
    }

    private void drawOffers(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            double mouseX, double mouseY) {
        drawSurface(modern, LIST_LEFT, LIST_TOP, LIST_RIGHT, NAV_BOTTOM);
        drawTextRight(graphics, Component.translatable("trader.examplemod.stock", gridOffers.size()),
                LIST_RIGHT - 16, LIST_TOP + 15, COLOR_MUTED, 7);
        drawSubChips(graphics, modern, mouseX, mouseY);

        int viewTop = gridTop();
        int clipLeft = Math.round(originX + LIST_LEFT * layoutScale);
        int clipTop = Math.round(originY + viewTop * layoutScale);
        int clipRight = Math.round(originX + SCROLL_LEFT * layoutScale);
        int clipBottom = Math.round(originY + LIST_VIEW_BOTTOM * layoutScale);
        graphics.enableScissor(clipLeft, clipTop, clipRight, clipBottom);
        try {
            drawGridCells(modern, viewTop);
            for (GridOffer entry : gridOffers) {
                int top = entry.top(scrollPixels, viewTop);
                int bottom = entry.bottom(scrollPixels, viewTop);
                if (bottom <= viewTop || top >= LIST_VIEW_BOTTOM) {
                    continue;
                }
                drawOfferCard(graphics, modern, entry, top, mouseX, mouseY);
            }
        } finally {
            graphics.disableScissor();
        }
        if (gridOffers.isEmpty()) {
            drawText(graphics, Component.translatable("trader.examplemod.empty"),
                    LIST_LEFT + 24, viewTop + 18, COLOR_DIM, 9);
        }
        drawScrollbar(modern);
    }

    private void drawGridCells(ExtendedGuiGraphics modern, int viewTop) {
        int firstRow = Math.max(0, scrollPixels / GRID_STRIDE);
        int lastRow = Math.min(Math.max(gridRowCount, 1) - 1,
                (scrollPixels + LIST_VIEW_BOTTOM - viewTop) / GRID_STRIDE);
        for (int row = firstRow; row <= lastRow; row++) {
            int top = viewTop + row * GRID_STRIDE - scrollPixels;
            for (int column = 0; column < GRID_COLUMNS; column++) {
                int left = cellLeft(column);
                GlassTheme.fillRoundRect(modern, left, top, left + GRID_CELL, top + GRID_CELL,
                        0x6610171A, 4);
            }
        }
    }

    private void drawOfferCard(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               GridOffer entry, int top, double mouseX, double mouseY) {
        ProjectYTradeCatalog.Offer offer = entry.offer();
        ItemStack stack = offer.previewStack();
        int left = entry.left();
        int right = entry.right();
        int bottom = top + entry.height() * GRID_STRIDE - GRID_GAP;
        boolean unlocked = offer.isUnlocked(rating);
        boolean afford = roubles >= offer.price();
        boolean hovered = inside(mouseX, mouseY, left, top, right, bottom);

        GlassTheme.fillRoundRect(modern, left, top, right, bottom,
                hovered ? COLOR_ACCENT : COLOR_PANEL_BORDER, 4);
        GlassTheme.fillRoundRect(modern, left + 1, top + 1, right - 1, bottom - 1,
                !unlocked ? COLOR_CARD_LOCKED : hovered ? COLOR_ROW_HOVER : COLOR_CARD, 3);

        int iconX = left + (right - left) / 2;
        int iconY = top + (bottom - top - PRICE_BAR) / 2 + 1;
        int modelWidth = right - left - 14;
        int modelHeight = bottom - top - PRICE_BAR - 10;
        boolean ammo = offer.ammoId() != null;
        if (ammo) {
            GlassTheme.fillRoundRect(modern, left + 3, top + 3, right - 3, top + 28,
                    0xF0182025, 3);
            // Count has a separate row, so the sprite has no tiny overlay.
            ItemStack iconStack = stack.copyWithCount(1);
            GlassItemIcons.renderScaled(graphics, font, iconStack, iconX, top + 53, 2.6F);
        } else if (entry.width() > 1 || entry.height() > 1) {
            GlassItemIcons.renderModel(graphics, font, stack, iconX, iconY, modelWidth, modelHeight);
        } else {
            GlassItemIcons.renderScaled(graphics, font, stack, iconX, iconY,
                    cellIconScale(GRID_CELL - PRICE_BAR));
        }

        if (!unlocked) {
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 250.0F);
            modern.setColor(COLOR_ROW_LOCKED);
            modern.fillRoundRect(left + 2, top + 2, right - 2, bottom - 2, 4.0F);
            graphics.pose().popPose();
        }
        // Labels stay in front of the item model and the lock veil.
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 300.0F);
        try {
            if (ammo) {
                drawTextFittedCentered(graphics, ammoLabel(offer), left + 8, right - 8, top + 9,
                        unlocked ? GlassTheme.TEXT : COLOR_MUTED, 13);
                drawTextCentered(graphics,
                        Component.translatable("trader.examplemod.ammo_bundle", offer.ammoCount()),
                        left + 8, right - 8, top + 80, COLOR_MUTED, 9);
            }

            modern.setColor(!unlocked ? COLOR_LOCK_CHIP : 0xE0101518);
            modern.fillRoundRect(left + 4, bottom - PRICE_BAR - 3, right - 4, bottom - 4, 3.0F);
            Component priceLabel = !unlocked
                    ? Component.translatable(offer.minRank().titleKey())
                    : Component.literal(formatRoubles(offer.price()) + " ₽");
            int priceColor = !unlocked ? COLOR_LOCK : !afford ? COLOR_MUTED
                    : hovered ? COLOR_ACCENT_BRIGHT : COLOR_ACCENT;
            drawTextFittedCentered(graphics, priceLabel, left + 6, right - 6,
                    bottom - PRICE_BAR - 1, priceColor, 7);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawSubChips(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY) {
        for (ChipRect chip : chipRects) {
            boolean selected = activeSub == chip.sub();
            boolean hovered = inside(mouseX, mouseY,
                    chip.left(), chip.top(), chip.right(), chip.bottom());
            GlassTheme.fillRoundRect(modern, chip.left(), chip.top(), chip.right(), chip.bottom(),
                    selected ? COLOR_ACCENT : hovered ? COLOR_PANEL_BORDER : COLOR_CELL_BORDER, 4);
            GlassTheme.fillRoundRect(modern, chip.left() + 1, chip.top() + 1,
                    chip.right() - 1, chip.bottom() - 1,
                    selected ? COLOR_ROW_ACTIVE : hovered ? COLOR_ROW_HOVER : COLOR_ROW, 3);
            Component label = chip.sub() == null
                    ? Component.translatable("trader.examplemod.sub.all")
                    : Component.translatable(chip.sub().key());
            drawTextCentered(graphics, label, chip.left(), chip.right(),
                    chip.top() + 9, selected ? COLOR_ACCENT
                            : hovered ? COLOR_TEXT : COLOR_MUTED, 8);
        }
    }

    private List<ChipRect> layoutChips() {
        List<ChipRect> rects = new ArrayList<>();
        int left = LIST_LEFT + 14;
        int rightEdge = LIST_RIGHT - 24;
        int x = left;
        int row = 0;
        for (ProjectYTradeCatalog.Sub sub : allChipSubs()) {
            Component label = sub == null
                    ? Component.translatable("trader.examplemod.sub.all")
                    : Component.translatable(sub.key());
            int width = Math.max(30, Math.round(font.width(label) * (8.0F / 9.0F)) + 20);
            if (x + width > rightEdge) {
                x = left;
                row++;
            }
            int top = CHIP_TOP + row * CHIP_PITCH;
            rects.add(new ChipRect(sub, x, top, x + width, top + CHIP_HEIGHT));
            x += width + 6;
        }
        chipRowCount = row + 1;
        return rects;
    }

    private List<ProjectYTradeCatalog.Sub> allChipSubs() {
        List<ProjectYTradeCatalog.Sub> subs = new ArrayList<>();
        subs.add(null);
        subs.addAll(ProjectYTradeCatalog.subsOf(activeTab));
        return subs;
    }

    private ChipRect chipAt(double x, double y) {
        for (ChipRect chip : chipRects) {
            if (inside(x, y, chip.left(), chip.top(), chip.right(), chip.bottom())) {
                return chip;
            }
        }
        return null;
    }

    private void drawScrollbar(ExtendedGuiGraphics modern) {
        int max = maxScroll();
        if (max <= 0) {
            return;
        }
        modern.setColor(COLOR_SCROLL_TRACK);
        modern.fillRoundRect(SCROLL_LEFT, gridTop(), SCROLL_RIGHT, LIST_VIEW_BOTTOM, 3.0F);
        int viewHeight = LIST_VIEW_BOTTOM - gridTop();
        int thumbHeight = Math.max(24, viewHeight * viewHeight / (viewHeight + max));
        int thumbTop = gridTop() + (viewHeight - thumbHeight) * scrollPixels / max;
        modern.setColor(COLOR_SCROLL_THUMB);
        modern.fillRoundRect(SCROLL_LEFT, thumbTop, SCROLL_RIGHT, thumbTop + thumbHeight, 3.0F);
    }

    private static PdaGlyphs.Icon categoryIcon(ProjectYTradeCatalog.Category category) {
        return switch (category) {
            case WEAPONS -> PdaGlyphs.Icon.WEAPON;
            case ARMOR -> PdaGlyphs.Icon.ARMOR;
            case CONSUMABLES -> PdaGlyphs.Icon.MEDICAL;
            case FURNITURE -> PdaGlyphs.Icon.FURNITURE;
            case DEVICES -> PdaGlyphs.Icon.SIGNAL;
        };
    }

    private void drawSurface(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        GlassTheme.fillRoundRect(modern, left - 1, top - 1, right + 1, bottom + 1,
                COLOR_PANEL_BORDER, 5);
        GlassTheme.fillRoundRect(modern, left, top, right, bottom, COLOR_PANEL, 4);
    }

    private void drawFooter(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        drawSurface(modern, SHELL_LEFT, FOOTER_TOP, SHELL_RIGHT, SHELL_BOTTOM);
        int y = FOOTER_TOP + 13;
        int x = drawControl(graphics, modern, "1–" + ProjectYTradeCatalog.Category.values().length,
                "trader.examplemod.control.categories", SHELL_LEFT + 16, y);
        x = drawControl(graphics, modern,
                Component.translatable("trader.examplemod.control.wheel").getString(),
                "trader.examplemod.control.scroll", x + 20, y);
        x = drawControl(graphics, modern, "Esc", "trader.examplemod.close", x + 20, y);
        drawControl(graphics, modern,
                Component.translatable("trader.examplemod.control.mouse_left").getString(),
                "trader.examplemod.control.buy", x + 20, y);
        drawTextRight(graphics, Component.translatable("trader.examplemod.control.hover"),
                SHELL_RIGHT - 14, y, COLOR_MUTED, 7);
    }

    private int drawControl(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            String key, String labelKey, int x, int y) {
        int keyRight = drawKeycap(graphics, modern, key, x, y);
        Component label = Component.literal(Component.translatable(labelKey).getString().toUpperCase(Locale.ROOT));
        drawText(graphics, label, keyRight + 8, y, COLOR_MUTED, 8);
        return keyRight + 8 + Math.round(font.width(label) * (8.0F / 9.0F));
    }

    private int drawKeycap(GuiGraphics graphics, ExtendedGuiGraphics modern, String key, int x, int y) {
        int keyWidth = Math.round(font.width(key) * (8.0F / 9.0F));
        GlassTheme.fillRoundRect(modern, x - 5, y - 4, x + keyWidth + 5, y + 12,
                COLOR_ACCENT_SOFT, 3);
        GlassTheme.fillRoundRect(modern, x - 4, y - 3, x + keyWidth + 4, y + 11, COLOR_ROW, 2);
        drawText(graphics, key, x, y, COLOR_ACCENT, 8);
        return x + keyWidth + 5;
    }

    private Component ammoLabel(ProjectYTradeCatalog.Offer offer) {
        return Component.literal(AmmoLabels.of(new ResourceLocation(offer.ammoId())));
    }

    private float cellIconScale(int cellSize) {
        return Math.max(1.0F, (cellSize - 12) / 16.0F);
    }

    private GlassHoverCard.Content hoverContent(ProjectYTradeCatalog.Offer offer) {
        ItemStack stack = offer.previewStack();
        if (stack.isEmpty()) {
            return GlassHoverCard.ofItem(ItemStack.EMPTY);
        }
        List<GlassHoverCard.Row> leading = new ArrayList<>();
        leading.add(GlassHoverCard.row("ui.examplemod.hover.price",
                GlassHoverCard.roubles(offer.price()), COLOR_ACCENT));
        if (offer.sub() != null && offer.sub() != Sub.AMMO
                && offer.category() != ProjectYTradeCatalog.Category.ARMOR) {
            leading.add(GlassHoverCard.row("ui.examplemod.hover.class",
                    Component.translatable(offer.sub().key()).getString(), COLOR_TEXT));
        }
        if (offer.minRank() != com.example.examplemod.pda.RatingProgression.Rank.NOVICE
                && offer.category() != ProjectYTradeCatalog.Category.ARMOR) {
            leading.add(GlassHoverCard.row("ui.examplemod.hover.required_rank",
                    Component.translatable(offer.minRank().titleKey()).getString(),
                    offer.isUnlocked(rating) ? COLOR_ACCENT : COLOR_LOCK));
        }
        String footer;
        int footerColor;
        if (!offer.isUnlocked(rating)) {
            footer = Component.translatable("trader.examplemod.requires_rank",
                    Component.translatable(offer.minRank().titleKey())).getString();
            footerColor = COLOR_LOCK;
        } else if (roubles < offer.price()) {
            footer = Component.translatable("trader.examplemod.cannot_afford").getString();
            footerColor = COLOR_LOCK;
        } else {
            footer = Component.translatable("trader.examplemod.buy").getString();
            footerColor = COLOR_ACCENT;
        }
        return GlassHoverCard.ofItem(stack).withLeadingRows(leading).withFooter(footer, footerColor);
    }

    private static String tabKey(ProjectYTradeCatalog.Category category) {
        return switch (category) {
            case WEAPONS -> "trader.examplemod.tab.weapons";
            case ARMOR -> "trader.examplemod.tab.armor";
            case CONSUMABLES -> "trader.examplemod.tab.consumables";
            case FURNITURE -> "trader.examplemod.tab.furniture";
            case DEVICES -> "trader.examplemod.tab.devices";
        };
    }

    private GridOffer offerAt(double x, double y) {
        int viewTop = gridTop();
        if (x < LIST_LEFT || x >= SCROLL_LEFT || y < viewTop || y >= LIST_VIEW_BOTTOM) {
            return null;
        }
        for (GridOffer entry : gridOffers) {
            int top = entry.top(scrollPixels, viewTop);
            int bottom = entry.bottom(scrollPixels, viewTop);
            if (inside(x, y, entry.left(), top, entry.right(), bottom)) {
                return entry;
            }
        }
        return null;
    }

    private ProjectYTradeCatalog.Category tabAt(double x, double y) {
        ProjectYTradeCatalog.Category[] tabs = ProjectYTradeCatalog.Category.values();
        for (int index = 0; index < tabs.length; index++) {
            int top = NAV_TOP + NAV_TAB_OFFSET + index * NAV_TAB_PITCH;
            if (inside(x, y, NAV_LEFT + 8, top, NAV_RIGHT - 8, top + NAV_TAB_HEIGHT)) {
                return tabs[index];
            }
        }
        return null;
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

    private void drawText(GuiGraphics graphics, Component text, int x, int y, int color, int size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text, Math.round(x / scale), Math.round(y / scale), color, false);
        graphics.pose().popPose();
    }

    private void drawText(GuiGraphics graphics, String text, int x, int y, int color, int size) {
        drawText(graphics, Component.literal(text), x, y, color, size);
    }

    private void drawTextRight(GuiGraphics graphics, Component text, int right, int y,
                               int color, int size) {
        int scaledWidth = Math.round(font.width(text) * (size / 9.0F));
        drawText(graphics, text, right - scaledWidth, y, color, size);
    }

    private void drawTextCentered(GuiGraphics graphics, Component text, int left, int right,
                                  int y, int color, int size) {
        int scaledWidth = Math.round(font.width(text) * (size / 9.0F));
        drawText(graphics, text, left + (right - left - scaledWidth) / 2, y, color, size);
    }

    private void drawTextFittedCentered(GuiGraphics graphics, Component text, int left, int right,
                                        int y, int color, int size) {
        int maxWidth = Math.max(1, right - left);
        float fitted = size;
        int scaledWidth = Math.round(font.width(text) * (fitted / 9.0F));
        if (scaledWidth > maxWidth) {
            fitted = fitted * maxWidth / (float) scaledWidth;
        }
        int textWidth = Math.round(font.width(text) * (fitted / 9.0F));
        drawScaledText(graphics, text, left + (maxWidth - textWidth) / 2, y, color, fitted);
    }

    private void drawScaledText(GuiGraphics graphics, Component text, int x, int y,
                                int color, float size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text, Math.round(x / scale), Math.round(y / scale), color, false);
        graphics.pose().popPose();
    }
}
