package com.example.examplemod.client;

import com.example.examplemod.inventory.InventoryItemSize;
import com.example.examplemod.network.BuyTraderOfferPacket;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import com.example.examplemod.trade.ProjectYTradeCatalog.Sub;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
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
 * column holds the four category tabs with stock badges plus a reputation
 * summary. The right panel is an inventory-style grid: offers occupy the
 * same footprints as backpack items and are drawn as 3D models. A left-click
 * on an unlocked card sends an authoritative purchase request. The grid
 * scrolls with the mouse wheel when stock exceeds the viewport.</p>
 */
public final class ProjectYTraderScreen extends Screen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = 18;
    private static final int SHELL_TOP = 16;
    private static final int SHELL_RIGHT = 942;
    private static final int SHELL_BOTTOM = 524;

    private static final int NAV_LEFT = 40;
    private static final int NAV_RIGHT = 200;
    private static final int NAV_TOP = 120;
    private static final int NAV_BOTTOM = SHELL_BOTTOM - 37;
    private static final int NAV_TAB_OFFSET = 15;
    private static final int NAV_TAB_HEIGHT = 44;
    private static final int NAV_TAB_PITCH = 50;
    private static final int NAV_SUMMARY_TOP = 344;
    private static final int LIST_LEFT = 216;
    private static final int LIST_RIGHT = 920;
    private static final int LIST_TOP = 120;
    private static final int CHIP_TOP = LIST_TOP + 14;
    private static final int CHIP_HEIGHT = 22;
    private static final int CHIP_PITCH = CHIP_HEIGHT + 4;
    private static final int LIST_VIEW_BOTTOM = NAV_BOTTOM - 8;

    private static final int GRID_COLUMNS = 10;
    private static final int GRID_CELL = 54;
    private static final int GRID_GAP = 6;
    private static final int GRID_STRIDE = GRID_CELL + GRID_GAP;
    private static final int PRICE_BAR = 12;
    private static final int SCROLL_LEFT = LIST_RIGHT - 14;
    private static final int SCROLL_RIGHT = LIST_RIGHT - 8;

    private static final int CLOSE_LEFT = LIST_RIGHT - 88;
    private static final int CLOSE_RIGHT = LIST_RIGHT;
    private static final int CLOSE_TOP = 30;
    private static final int CLOSE_BOTTOM = 62;

    private static final int COLOR_BACKDROP = 0xA8080B10;
    private static final int COLOR_SHELL = 0xB311161E;
    private static final int COLOR_PANEL = GlassTheme.TEAL_PANEL;
    private static final int COLOR_ROW = GlassTheme.TEAL_ROW;
    private static final int COLOR_ROW_HOVER = GlassTheme.TEAL_ROW_HOVER;
    private static final int COLOR_ROW_LOCKED = 0x991B212B;
    private static final int COLOR_TEXT = 0xFFF1F5F9;
    private static final int COLOR_MUTED = 0xFFBBC7D6;
    private static final int COLOR_DIM = 0xFF99AABE;
    private static final int COLOR_FAINT = 0xFF536477;
    private static final int COLOR_ACCENT = 0xFF73E2C2;
    private static final int COLOR_ACCENT_BRIGHT = 0xFFA1F2DA;
    private static final int COLOR_ACCENT_SOFT = 0xFF385B56;
    private static final int COLOR_GOLD = 0xFFFFC766;
    private static final int COLOR_GOLD_DIM = 0xFF8A744D;
    private static final int COLOR_LOCK = 0xFFC96B5D;
    private static final int COLOR_LOCK_CHIP = 0x4D3A2A28;
    private static final int COLOR_COIN_BG = 0x5D443721;
    private static final int COLOR_COIN_INNER = 0x856B4E26;
    private static final int COLOR_COIN_SLOT = 0xFF654B2E;
    private static final int COLOR_SCROLL_TRACK = 0xFF242E38;
    private static final int COLOR_SCROLL_THUMB = 0xFF3D4A57;
    private static final int COLOR_CARD_LOCKED = 0xA61C2228;
    private static final int COLOR_METER_TRACK = 0xA92A3735;
    private static final int COLOR_METER_HIGHLIGHT = 0x663F6257;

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
    private final int traderIndex;
    private int reputation;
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

    public ProjectYTraderScreen(String traderId, int traderIndex, int reputation, int roubles) {
        super(Component.translatable("screen.examplemod.trader"));
        this.traderId = traderId == null ? "" : traderId;
        this.traderIndex = traderIndex;
        this.reputation = reputation;
        this.roubles = roubles;
    }

    public String traderId() {
        return traderId;
    }

    public void onSync(int nextReputation, int nextRoubles) {
        reputation = nextReputation;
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

        graphics.fill(0, 0, width, height, COLOR_BACKDROP);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawShell(graphics, modern);
            drawHeader(graphics, modern, designMouseX, designMouseY);
            drawNavigation(graphics, modern, designMouseX, designMouseY);
            drawOffers(graphics, modern, designMouseX, designMouseY);
            GridOffer hovered = offerAt(designMouseX, designMouseY);
            if (hovered != null) {
                GlassHoverCard.draw(graphics, modern, font, hoverContent(hovered.offer()),
                        designMouseX, designMouseY, SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM,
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
            if (offer.isUnlocked(reputation) && roubles >= offer.price()) {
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
        return ProjectYTradeCatalog.visible(activeTab, activeSub, reputation);
    }

    private int listViewTop() {
        return CHIP_TOP + chipRowCount * CHIP_PITCH;
    }

    private int gridTop() {
        return listViewTop() + 4;
    }

    private static int cellLeft(int column) {
        int gridWidth = GRID_COLUMNS * GRID_STRIDE - GRID_GAP;
        int available = SCROLL_LEFT - 10 - (LIST_LEFT + 12);
        int left = LIST_LEFT + 12 + Math.max(0, (available - gridWidth) / 2);
        return left + column * GRID_STRIDE;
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
            int[] position = findFreePosition(occupied, size.width(), size.height());
            occupy(occupied, position[0], position[1], size.width(), size.height());
            packed.add(new GridOffer(offer, position[0], position[1], size.width(), size.height()));
            maxRow = Math.max(maxRow, position[1] + size.height());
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

    private void drawShell(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        GlassTheme.drawGlassBody(modern, graphics, SHELL_LEFT - 1, SHELL_TOP - 1,
                SHELL_RIGHT + 1, SHELL_BOTTOM + 1, 14.0F, COLOR_SHELL, 0x662A3442);
        graphics.fill(40, 100, 920, 101, 0xFF2A3442);
    }

    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            double mouseX, double mouseY) {
        drawCoinMark(graphics, modern, 66, 54);
        drawText(graphics, Component.translatable("trader.examplemod.title", traderName()),
                100, 30, COLOR_TEXT, 16);
        drawText(graphics, Component.translatable("trader.examplemod.subtitle"),
                101, 56, COLOR_DIM, 8);

        drawTextRight(graphics, Component.translatable("trader.examplemod.balance"),
                820, 34, COLOR_DIM, 7);
        drawTextRight(graphics, Component.literal(formatRoubles(roubles) + " ₽"),
                820, 48, COLOR_GOLD, 14);

        boolean hovered = inside(mouseX, mouseY, CLOSE_LEFT, CLOSE_TOP, CLOSE_RIGHT, CLOSE_BOTTOM);
        modern.setColor(hovered ? COLOR_ROW_HOVER : COLOR_ROW);
        modern.fillRoundRect(CLOSE_LEFT, CLOSE_TOP, CLOSE_RIGHT, CLOSE_BOTTOM, 7.0F);
        drawTextCentered(graphics, Component.translatable("trader.examplemod.close"),
                CLOSE_LEFT, CLOSE_RIGHT, 42, COLOR_TEXT, 8);
    }

    private void drawNavigation(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                double mouseX, double mouseY) {
        GlassTheme.drawGlassBody(modern, graphics, NAV_LEFT, NAV_TOP, NAV_RIGHT, NAV_BOTTOM,
                9.0F, COLOR_PANEL, 0x59565E60);
        ProjectYTradeCatalog.Category[] tabs = ProjectYTradeCatalog.Category.values();
        for (int index = 0; index < tabs.length; index++) {
            int top = NAV_TOP + NAV_TAB_OFFSET + index * NAV_TAB_PITCH;
            boolean selected = activeTab == tabs[index];
            boolean hovered = inside(mouseX, mouseY, NAV_LEFT + 8, top,
                    NAV_RIGHT - 8, top + NAV_TAB_HEIGHT);
            modern.setColor(selected ? COLOR_ROW_HOVER : hovered ? COLOR_ROW : COLOR_PANEL);
            modern.fillRoundRect(NAV_LEFT + 8, top, NAV_RIGHT - 8, top + NAV_TAB_HEIGHT, 3.0F);
            graphics.fill(NAV_LEFT + 8, top + 6, NAV_LEFT + 11, top + NAV_TAB_HEIGHT - 8,
                    selected ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
            drawCategoryIcon(graphics, tabs[index], NAV_LEFT + 29, top + 26,
                    selected ? COLOR_ACCENT_BRIGHT : COLOR_DIM);
            drawText(graphics, Component.translatable(tabKey(tabs[index])),
                    NAV_LEFT + 48, top + 15, selected ? COLOR_TEXT : COLOR_MUTED, 9);
            drawTextRight(graphics, Component.literal(String.valueOf(
                            ProjectYTradeCatalog.visibleCount(tabs[index], reputation))),
                    NAV_RIGHT - 20, top + 21, selected ? COLOR_ACCENT : COLOR_FAINT, 8);
        }
        drawNavSummary(graphics, modern);
    }

    private void drawNavSummary(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        int left = NAV_LEFT + 8;
        int right = NAV_RIGHT - 8;
        modernBlock(modern, left, NAV_SUMMARY_TOP, right, NAV_SUMMARY_TOP + 65);

        drawText(graphics, Component.translatable("trader.examplemod.reputation_label"),
                left + 12, NAV_SUMMARY_TOP + 14, COLOR_DIM, 7);
        drawText(graphics, Component.translatable("trader.examplemod.rep_value",
                        reputation, ProjectYPdaCatalog.MAX_REPUTATION),
                left + 12, NAV_SUMMARY_TOP + 28, COLOR_ACCENT_BRIGHT, 9);
        drawMeter(graphics, left + 12, NAV_SUMMARY_TOP + 47, right - 12,
                NAV_SUMMARY_TOP + 51, reputationProgress(), COLOR_ACCENT);
    }

    private void drawOffers(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            double mouseX, double mouseY) {
        GlassTheme.drawGlassBody(modern, graphics, LIST_LEFT, LIST_TOP, LIST_RIGHT, NAV_BOTTOM,
                9.0F, COLOR_PANEL, 0x59565E60);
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
                GlassTheme.drawCell(modern, left, top, left + GRID_CELL, top + GRID_CELL,
                        false, false);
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
        boolean unlocked = offer.isUnlocked(reputation);
        boolean afford = roubles >= offer.price();
        boolean hovered = inside(mouseX, mouseY, left, top, right, bottom);

        if (!unlocked) {
            modern.setColor(GlassTheme.SHELL_SHADOW);
            modern.fillRoundRect(left + 2, top + 4, right - 2, bottom, 4.0F);
            modern.setColor(COLOR_CARD_LOCKED);
            modern.fillRoundRect(left + 2, top + 2, right - 2, bottom - 2, 4.0F);
            graphics.fill(left + 2, top + 2, right - 2, top + 4, COLOR_LOCK);
        } else {
            GlassTheme.drawItemCard(modern, graphics, left, top, right, bottom, hovered, false);
        }

        int iconX = left + (right - left) / 2;
        int iconY = top + (bottom - top - PRICE_BAR) / 2 + 1;
        int modelWidth = right - left - 14;
        int modelHeight = bottom - top - PRICE_BAR - 10;
        if (entry.width() > 1 || entry.height() > 1) {
            GlassItemIcons.renderModel(graphics, font, stack, iconX, iconY, modelWidth, modelHeight);
        } else {
            GlassItemIcons.renderScaled(graphics, font, stack, iconX, iconY,
                    cellIconScale(GRID_CELL - PRICE_BAR));
        }

        if (!unlocked) {
            modern.setColor(COLOR_ROW_LOCKED);
            modern.fillRoundRect(left + 2, top + 2, right - 2, bottom - 2, 4.0F);
        }

        modern.setColor(!unlocked ? COLOR_LOCK_CHIP : 0xCC141A1E);
        modern.fillRoundRect(left + 4, bottom - PRICE_BAR - 3, right - 4, bottom - 4, 3.0F);
        Component priceLabel = !unlocked
                ? Component.translatable("trader.examplemod.locked", offer.minReputation())
                : Component.literal(formatRoubles(offer.price()) + " ₽");
        int priceColor = !unlocked ? COLOR_LOCK : !afford ? COLOR_LOCK : hovered ? COLOR_GOLD : COLOR_GOLD_DIM;
        drawTextFittedCentered(graphics, priceLabel, left + 6, right - 6,
                bottom - PRICE_BAR - 1, priceColor, 6);
    }

    private void drawSubChips(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY) {
        for (ChipRect chip : chipRects) {
            boolean selected = activeSub == chip.sub();
            boolean hovered = inside(mouseX, mouseY,
                    chip.left(), chip.top(), chip.right(), chip.bottom());
            modern.setColor(selected ? COLOR_ACCENT_SOFT
                    : hovered ? COLOR_ROW_HOVER : COLOR_ROW);
            modern.fillRoundRect(chip.left(), chip.top(), chip.right(), chip.bottom(), 4.0F);
            Component label = chip.sub() == null
                    ? Component.translatable("trader.examplemod.sub.all")
                    : Component.translatable(chip.sub().key());
            drawTextCentered(graphics, label, chip.left(), chip.right(),
                    chip.top() + 7, selected ? COLOR_ACCENT_BRIGHT
                            : hovered ? COLOR_TEXT : COLOR_MUTED, 7);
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
            int width = Math.round(font.width(label) * (7.0F / 9.0F)) + 14;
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

    private void drawCoinMark(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              int centerX, int centerY) {
        modern.setColor(COLOR_COIN_BG);
        modern.fillRoundRect(centerX - 17, centerY - 17, centerX + 17, centerY + 17, 17.0F);
        modern.setColor(COLOR_COIN_INNER);
        modern.fillRoundRect(centerX - 12, centerY - 12, centerX + 12, centerY + 12, 12.0F);
        graphics.fill(centerX - 5, centerY - 9, centerX + 5, centerY - 7, COLOR_GOLD);
        graphics.fill(centerX - 7, centerY - 7, centerX + 7, centerY + 7, COLOR_GOLD);
        graphics.fill(centerX - 5, centerY + 7, centerX + 5, centerY + 9, COLOR_GOLD);
        graphics.fill(centerX - 1, centerY - 4, centerX + 2, centerY + 4, COLOR_COIN_SLOT);
    }

    private void drawCategoryIcon(GuiGraphics graphics, ProjectYTradeCatalog.Category category,
                                  int centerX, int centerY, int color) {
        switch (category) {
            case WEAPONS -> {
                graphics.fill(centerX - 10, centerY - 3, centerX + 10, centerY, color);
                graphics.fill(centerX - 12, centerY - 1, centerX - 9, centerY + 4, color);
                graphics.fill(centerX - 1, centerY, centerX + 2, centerY + 7, color);
                graphics.fill(centerX - 6, centerY, centerX - 3, centerY + 5, color);
                graphics.fill(centerX + 6, centerY - 6, centerX + 9, centerY - 3, color);
            }
            case ARMOR -> {
                graphics.fill(centerX - 7, centerY - 8, centerX + 7, centerY - 5, color);
                graphics.fill(centerX - 8, centerY - 5, centerX - 5, centerY + 3, color);
                graphics.fill(centerX + 5, centerY - 5, centerX + 8, centerY + 3, color);
                graphics.fill(centerX - 5, centerY + 3, centerX + 5, centerY + 6, color);
                graphics.fill(centerX - 2, centerY + 6, centerX + 2, centerY + 8, color);
            }
            case CONSUMABLES -> {
                graphics.fill(centerX - 2, centerY - 7, centerX + 2, centerY + 7, color);
                graphics.fill(centerX - 7, centerY - 2, centerX + 7, centerY + 2, color);
            }
            case FURNITURE -> {
                graphics.fill(centerX - 9, centerY - 7, centerX + 9, centerY - 4, color);
                graphics.fill(centerX - 7, centerY - 4, centerX + 7, centerY + 5, color);
                graphics.fill(centerX - 9, centerY + 5, centerX - 6, centerY + 9, color);
                graphics.fill(centerX + 6, centerY + 5, centerX + 9, centerY + 9, color);
                graphics.fill(centerX - 1, centerY - 1, centerX + 1, centerY + 1, COLOR_ROW);
            }
        }
    }

    private void modernBlock(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        modern.setColor(COLOR_ROW);
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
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
                GlassHoverCard.roubles(offer.price()), COLOR_GOLD));
        if (offer.sub() != null && offer.sub() != Sub.AMMO) {
            leading.add(GlassHoverCard.row("ui.examplemod.hover.class",
                    Component.translatable(offer.sub().key()).getString(), COLOR_TEXT));
        }
        String footer;
        int footerColor;
        if (!offer.isUnlocked(reputation)) {
            footer = Component.translatable("trader.examplemod.locked", offer.minReputation()).getString();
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

    private String traderName() {
        return switch (traderId) {
            case "centa" -> "Цента";
            case "grinch" -> "Гринч";
            case "umnik" -> "Умник";
            case "skif" -> "Скиф";
            case "voron" -> "Ворон";
            default -> traderId.isBlank() ? "—" : traderId;
        };
    }

    private static String tabKey(ProjectYTradeCatalog.Category category) {
        return switch (category) {
            case WEAPONS -> "trader.examplemod.tab.weapons";
            case ARMOR -> "trader.examplemod.tab.armor";
            case CONSUMABLES -> "trader.examplemod.tab.consumables";
            case FURNITURE -> "trader.examplemod.tab.furniture";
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

    private float reputationProgress() {
        return (reputation - ProjectYPdaCatalog.MIN_REPUTATION)
                / (float) (ProjectYPdaCatalog.MAX_REPUTATION - ProjectYPdaCatalog.MIN_REPUTATION);
    }

    private void drawMeter(GuiGraphics graphics, int left, int top, int right, int bottom,
                           float progress, int color) {
        graphics.fill(left, top, right, bottom, COLOR_METER_TRACK);
        int filledRight = left + Math.round((right - left)
                * Math.max(0.0F, Math.min(1.0F, progress)));
        if (filledRight > left) {
            graphics.fill(left, top, filledRight, bottom, color);
        }
        graphics.fill(left, top, right, top + 1, COLOR_METER_HIGHLIGHT);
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
        int width = Math.round(font.width(text) * (fitted / 9.0F));
        drawText(graphics, text, left + (maxWidth - width) / 2, y, color, Math.max(4, Math.round(fitted)));
    }
}
