package com.raidpack.client;

import com.raidpack.inventory.InventoryItemSize;
import com.raidpack.network.BuyTraderOfferPacket;
import com.raidpack.network.ModNetworking;
import com.raidpack.trade.ProjectYTradeCatalog;
import com.raidpack.trade.ProjectYTradeCatalog.Sub;
import com.tacz.guns.api.item.IGun;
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
 * Base merchants show category tabs with stock badges and filter chips.
 * Field merchants show all offers in a single centered panel. Rating stays
 * internal to purchase eligibility. The right panel is an inventory-style grid:
 * equipment keeps its backpack footprint, while ammo has a wider caliber/bundle card. A left-click
 * on an unlocked card sends an authoritative purchase request. The grid
 * scrolls with the mouse wheel when stock exceeds the viewport.</p>
 */
public final class ProjectYTraderScreen extends Screen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = 28;
    private static final int SHELL_TOP = 76;
    private static final int SHELL_RIGHT = 932;
    private static final int SHELL_BOTTOM = 464;

    private static final int NAV_LEFT = SHELL_LEFT;
    private static final int NAV_RIGHT = 216;
    private static final int NAV_TOP = SHELL_TOP;
    private static final int NAV_BOTTOM = SHELL_BOTTOM;
    private static final int NAV_TAB_OFFSET = 34;
    private static final int NAV_TAB_HEIGHT = 44;
    private static final int NAV_TAB_PITCH = 52;
    private static final int LIST_LEFT = 224;
    private static final int LIST_RIGHT = SHELL_RIGHT;
    private static final int LIST_TOP = NAV_TOP;
    private static final int CHIP_TOP = LIST_TOP + 16;
    private static final int CHIP_HEIGHT = 26;
    private static final int CHIP_PITCH = CHIP_HEIGHT + 4;
    private static final int LIST_VIEW_BOTTOM = NAV_BOTTOM - 12;

    private static final int GRID_COLUMNS = 10;
    private static final int GRID_CELL = 60;
    private static final int GRID_GAP = 6;
    private static final int GRID_STRIDE = GRID_CELL + GRID_GAP;
    private static final int FIELD_PANEL_OFFSET = (DESIGN_WIDTH - LIST_LEFT - LIST_RIGHT) / 2;
    private static final int PRICE_BAR = 14;
    private static final int TRAY_PAD = 10;
    private static final int SCROLL_LEFT = LIST_RIGHT - TRAY_PAD - 6;
    private static final int SCROLL_RIGHT = LIST_RIGHT - TRAY_PAD - 3;

    private static final int CLOSE_RIGHT = LIST_RIGHT - 14;
    private static final int CLOSE_LEFT = CLOSE_RIGHT - 26;
    private static final int CLOSE_TOP = CHIP_TOP;
    private static final int CLOSE_BOTTOM = CLOSE_TOP + 26;
    private static final int BALANCE_RIGHT = CLOSE_LEFT - 16;

    // Shared obsidian and Project Y amber theme.
    private static final int COLOR_ROW_LOCKED = 0xC80C0D0F;
    private static final int COLOR_TEXT = FieldInventoryTheme.TEXT;
    private static final int COLOR_MUTED = FieldInventoryTheme.MUTED;
    private static final int COLOR_DIM = FieldInventoryTheme.DIM;
    private static final int COLOR_ACCENT = FieldInventoryTheme.ACCENT;
    private static final int COLOR_ACCENT_BRIGHT = FieldInventoryTheme.ACCENT_BRIGHT;
    private static final int COLOR_ACCENT_SOFT = FieldInventoryTheme.ACCENT_SOFT;
    private static final int COLOR_LOCK = GlassTheme.DANGER;
    private static final int COLOR_LOCK_CHIP = 0xD1281B18;
    private static final int COLOR_SCROLL_TRACK = FieldInventoryTheme.CHIP;
    private static final int COLOR_SCROLL_THUMB = FieldInventoryTheme.ACCENT_SOFT;

    private record ChipRect(Sub sub, int left, int top, int right, int bottom) {
    }

    private record GridOffer(ProjectYTradeCatalog.Offer offer, int x, int y, int width, int height) {
        int left(int listLeft) {
            return cellLeft(listLeft, x);
        }

        int top(int scrollPixels, int gridTop) {
            return gridTop + y * GRID_STRIDE - scrollPixels;
        }

        int right(int listLeft) {
            return cellLeft(listLeft, x + width - 1) + GRID_CELL;
        }

        int bottom(int scrollPixels, int gridTop) {
            return top(scrollPixels, gridTop) + height * GRID_STRIDE - GRID_GAP;
        }
    }

    private final String traderId;
    private final int factionIndex;
    private List<com.raidpack.trade.FieldTrade.Entry> fieldOffers;
    private int rating;
    private int roubles;
    private ProjectYTradeCatalog.Category activeTab = ProjectYTradeCatalog.Category.WEAPONS;
    private ProjectYTradeCatalog.Sub activeSub;
    private List<ChipRect> chipRects = List.of();
    private int chipRowCount = 1;
    private List<GridOffer> gridOffers = List.of();
    private int gridRowCount;
    private int scrollPixels;
    private float visualScroll;
    private float displayedRoubles;
    private final UiAnim.FrameClock frameClock = new UiAnim.FrameClock();
    private final float[] tabHover = new float[ProjectYTradeCatalog.Category.values().length];
    private final UiAnim.HoverMap<Integer> chipHover = new UiAnim.HoverMap<>();
    private final UiAnim.HoverMap<String> offerHover = new UiAnim.HoverMap<>();
    private float closeHover;
    private String purchasedOfferId = "";
    private float purchasePulseElapsed = 1.0F;
    private String deniedOfferId = "";
    private float denyShakeElapsed = 1.0F;
    private static final float PURCHASE_PULSE_SEC = 0.22F;
    private static final float DENY_SHAKE_SEC = 0.24F;
    private float layoutScale = 1.0F;
    private float originX;
    private float originY;

    public ProjectYTraderScreen(String traderId, int factionIndex, int rating, int roubles) {
        super(Component.translatable("screen.raidpack.trader"));
        this.traderId = traderId == null ? "" : traderId;
        this.factionIndex = factionIndex;
        this.rating = rating;
        this.roubles = roubles;
        this.displayedRoubles = roubles;
    }

    public String traderId() {
        return traderId;
    }

    public ProjectYTraderScreen(String id, int balance,
            List<com.raidpack.trade.FieldTrade.Entry> offers) {
        this(id, -1, 0, balance);
        fieldOffers = List.copyOf(offers);
    }

    public void onFieldSync(int balance, List<com.raidpack.trade.FieldTrade.Entry> offers) {
        fieldOffers = List.copyOf(offers);
        onSync(0, balance);
    }

    private ItemStack previewStack(ProjectYTradeCatalog.Offer offer) {
        if (fieldOffers == null) return offer.previewStack();
        return fieldOffers.stream().filter(entry -> entry.id().equals(offer.id()))
                .map(com.raidpack.trade.FieldTrade.Entry::stack).findFirst().orElse(ItemStack.EMPTY);
    }

    private List<ProjectYTradeCatalog.Offer> fieldCatalog() {
        return fieldOffers.stream().map(entry -> new ProjectYTradeCatalog.Offer(entry.id(), entry.category(),
                entry.sub(), net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(entry.stack().getItem()).toString(),
                entry.stack().getCount(), entry.price(), com.raidpack.pda.RatingProgression.Rank.NOVICE)).toList();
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
        frameClock.reset();
        refreshGrid();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        refreshGrid();
        float dt = frameClock.step();
        visualScroll = UiAnim.approach(visualScroll, scrollPixels, dt, 22.0F, 0.25F);
        displayedRoubles = UiAnim.approach(displayedRoubles, roubles, dt, 16.0F, 0.5F);
        if (purchasePulseElapsed < PURCHASE_PULSE_SEC) {
            purchasePulseElapsed = Math.min(PURCHASE_PULSE_SEC, purchasePulseElapsed + dt);
        }
        if (denyShakeElapsed < DENY_SHAKE_SEC) {
            denyShakeElapsed = Math.min(DENY_SHAKE_SEC, denyShakeElapsed + dt);
        }
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        ProjectYTradeCatalog.Category hoveredTab = tabAt(designMouseX, designMouseY);
        UiAnim.stepHoverArray(tabHover, hoveredTab == null ? -1 : hoveredTab.ordinal(), dt, 18.0F);
        ChipRect hoveredChip = chipAt(designMouseX, designMouseY);
        chipHover.step(dt, 18.0F, hoveredChip == null ? null : chipRects.indexOf(hoveredChip));
        GridOffer hovered = offerAt(designMouseX, designMouseY);
        offerHover.step(dt, 20.0F, hovered == null ? null : hovered.offer().id());
        closeHover = UiAnim.approach(closeHover, closeAt(designMouseX, designMouseY) ? 1.0F : 0.0F, dt, 18.0F);

        FieldInventoryTheme.drawBackdrop(graphics, width, height);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            if (fieldOffers == null) {
                drawNavigation(graphics, modern, designMouseX, designMouseY);
            }
            drawOffers(graphics, modern, designMouseX, designMouseY);
            if (hovered != null) {
                GlassHoverCard.drawField(graphics, modern, font, hoverContent(hovered.offer()),
                        designMouseX, designMouseY, SHELL_LEFT, NAV_TOP, SHELL_RIGHT, NAV_BOTTOM,
                        COLOR_ACCENT, COLOR_ACCENT_SOFT);
            } else {
                GlassHoverCard.drawIdle(graphics, modern, font, designMouseX, designMouseY);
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

        if (closeAt(designMouseX, designMouseY)) {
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
            visualScroll = 0.0F;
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
            visualScroll = 0.0F;
            refreshGrid();
            return true;
        }

        GridOffer entry = offerAt(designMouseX, designMouseY);
        if (entry != null) {
            ProjectYTradeCatalog.Offer offer = entry.offer();
            if (offer.isUnlocked(rating) && roubles >= offer.price()) {
                purchasedOfferId = offer.id();
                purchasePulseElapsed = 0.0F;
                ProjectYUiSounds.coin();
                ModNetworking.sendToServer(new BuyTraderOfferPacket(traderId, offer.id()));
            } else {
                deniedOfferId = offer.id();
                denyShakeElapsed = 0.0F;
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
        if (designMouseX >= listLeft() && designMouseX < LIST_RIGHT + panelOffset()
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
        if (fieldOffers == null && keyCode >= GLFW.GLFW_KEY_1
                && keyCode < GLFW.GLFW_KEY_1 + ProjectYTradeCatalog.Category.values().length) {
            ProjectYTradeCatalog.Category next =
                    ProjectYTradeCatalog.Category.values()[keyCode - GLFW.GLFW_KEY_1];
            if (activeTab != next) {
                ProjectYUiSounds.click();
            }
            activeTab = next;
            activeSub = null;
            scrollPixels = 0;
            visualScroll = 0.0F;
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
        if (fieldOffers != null) return fieldCatalog();
        return ProjectYTradeCatalog.visible(activeTab, activeSub, rating);
    }

    private int listViewTop() {
        if (fieldOffers != null) return CLOSE_BOTTOM + 8;
        return CHIP_TOP + chipRowCount * CHIP_PITCH + 8;
    }

    private int gridTop() {
        return listViewTop() + 8;
    }

    private int panelOffset() {
        return fieldOffers == null ? 0 : FIELD_PANEL_OFFSET;
    }

    private int listLeft() {
        return LIST_LEFT + panelOffset();
    }

    private int trayLeft() {
        return listLeft() + TRAY_PAD;
    }

    private int trayRight() {
        return LIST_RIGHT + panelOffset() - TRAY_PAD;
    }

    private static int cellLeft(int listLeft, int column) {
        return listLeft + 20 + column * GRID_STRIDE;
    }

    private boolean closeAt(double x, double y) {
        int offset = panelOffset();
        return inside(x, y, CLOSE_LEFT + offset, CLOSE_TOP, CLOSE_RIGHT + offset, CLOSE_BOTTOM);
    }

    private int maxScroll() {
        if (gridRowCount <= 0) {
            return 0;
        }
        int totalHeight = gridRowCount * GRID_STRIDE - GRID_GAP;
        return Math.max(0, totalHeight - (LIST_VIEW_BOTTOM - 8 - gridTop()));
    }

    private int clampScroll(int value) {
        return Math.max(0, Math.min(maxScroll(), value));
    }

    private void refreshGrid() {
        chipRects = fieldOffers == null ? layoutChips() : List.of();
        List<ProjectYTradeCatalog.Offer> offers = visibleOffers();
        List<boolean[]> occupied = new ArrayList<>();
        List<GridOffer> packed = new ArrayList<>(offers.size());
        int maxRow = 0;
        // Base merchant stock reads row by row: each filter group starts on a
        // fresh row instead of filling gaps left by wider cards of the
        // previous class. Field traders keep their compact finite layout.
        boolean rowPerGroup = fieldOffers == null;
        ProjectYTradeCatalog.Sub previousSub = null;
        int groupTopRow = 0;
        for (ProjectYTradeCatalog.Offer offer : offers) {
            InventoryItemSize size = InventoryItemSize.resolve(previewStack(offer));
            // Caliber is the primary identifier: give ammo a full-size header
            // above the sprite instead of squeezing it into a small side column.
            int cardWidth = offer.ammoId() != null ? 2 : size.width();
            int cardHeight = offer.ammoId() != null ? 2 : size.height();
            if (rowPerGroup && offer.sub() != previousSub) {
                previousSub = offer.sub();
                groupTopRow = occupied.size();
            }
            int[] position = findFreePosition(occupied, cardWidth, cardHeight, groupTopRow);
            occupy(occupied, position[0], position[1], cardWidth, cardHeight);
            packed.add(new GridOffer(offer, position[0], position[1], cardWidth, cardHeight));
            maxRow = Math.max(maxRow, position[1] + cardHeight);
        }
        gridOffers = List.copyOf(packed);
        gridRowCount = maxRow;
        scrollPixels = clampScroll(scrollPixels);
    }

    private static int[] findFreePosition(List<boolean[]> occupied, int itemWidth, int itemHeight,
                                          int minRow) {
        int row = Math.max(0, minRow);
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

    private void drawNavigation(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                double mouseX, double mouseY) {
        drawSurface(graphics, modern, NAV_LEFT, NAV_TOP, NAV_RIGHT, NAV_BOTTOM);
        ProjectYTradeCatalog.Category[] tabs = ProjectYTradeCatalog.Category.values();
        for (int index = 0; index < tabs.length; index++) {
            int top = NAV_TOP + NAV_TAB_OFFSET + index * NAV_TAB_PITCH;
            boolean selected = activeTab == tabs[index];
            float hover = tabHover[index];
            FieldInventoryTheme.control(modern, NAV_LEFT + 10, top,
                    NAV_RIGHT - 10, top + NAV_TAB_HEIGHT, selected, hover, true);
            int iconColor = selected ? COLOR_ACCENT : UiAnim.lerpArgb(COLOR_MUTED, COLOR_TEXT, hover);
            int textColor = selected ? COLOR_TEXT : UiAnim.lerpArgb(COLOR_MUTED, COLOR_TEXT, hover);
            TraderCategoryIcons.draw(graphics, tabs[index], NAV_LEFT + 18,
                    top + (NAV_TAB_HEIGHT - 22) / 2, 22, iconColor);
            drawText(graphics, Component.translatable(tabKey(tabs[index])),
                    NAV_LEFT + 48, top + 17, textColor, 9);
            drawTextRight(graphics, Component.literal(String.valueOf(
                            ProjectYTradeCatalog.visibleCount(tabs[index], rating))),
                    NAV_RIGHT - 20, top + 17, COLOR_MUTED, 8);
        }
    }

    private void drawOffers(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            double mouseX, double mouseY) {
        int offset = panelOffset();
        drawSurface(graphics, modern, listLeft(), LIST_TOP, LIST_RIGHT + offset, NAV_BOTTOM);
        if (fieldOffers == null) {
            drawSubChips(graphics, modern, mouseX, mouseY);
        }
        drawTextRight(graphics, Component.literal(formatRoubles(Math.round(displayedRoubles)) + " \u20bd"),
                BALANCE_RIGHT + offset, CHIP_TOP + 7, COLOR_TEXT, 11);
        TraderCategoryIcons.drawClose(modern, CLOSE_LEFT + offset + 6, CLOSE_TOP + 6, 14,
                UiAnim.lerpArgb(COLOR_MUTED, COLOR_ACCENT, closeHover));

        int trayTop = listViewTop();
        int tLeft = trayLeft();
        int tRight = trayRight();
        FieldInventoryTheme.openTray(modern, tLeft, trayTop, tRight, LIST_VIEW_BOTTOM);

        int viewTop = gridTop();
        int currentScroll = Math.round(visualScroll);
        int clipLeft = Math.round(originX + (tLeft + 1) * layoutScale);
        int clipTop = Math.round(originY + (trayTop + 1) * layoutScale);
        int clipRight = Math.round(originX + (tRight - 1) * layoutScale);
        int clipBottom = Math.round(originY + (LIST_VIEW_BOTTOM - 1) * layoutScale);
        graphics.flush();
        graphics.enableScissor(clipLeft, clipTop, clipRight, clipBottom);
        try {
            for (GridOffer entry : gridOffers) {
                int top = entry.top(currentScroll, viewTop);
                int bottom = entry.bottom(currentScroll, viewTop);
                if (bottom <= trayTop || top >= LIST_VIEW_BOTTOM) {
                    continue;
                }
                drawOfferCard(graphics, modern, entry, top, mouseX, mouseY);
            }
        } finally {
            graphics.flush();
            graphics.disableScissor();
        }
        if (fieldOffers == null && gridOffers.isEmpty()) {
            drawText(graphics, Component.translatable("trader.raidpack.empty"),
                    tLeft + 14, viewTop + 12, COLOR_DIM, 9);
        }
        drawScrollbar(modern);
    }

    private void drawOfferCard(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               GridOffer entry, int top, double mouseX, double mouseY) {
        ProjectYTradeCatalog.Offer offer = entry.offer();
        ItemStack stack = previewStack(offer);
        int left = entry.left(listLeft());
        int right = entry.right(listLeft());
        int bottom = top + entry.height() * GRID_STRIDE - GRID_GAP;
        boolean unlocked = offer.isUnlocked(rating);
        boolean afford = roubles >= offer.price();
        float hover = offerHover.get(offer.id());
        float buyPulse = offer.id().equals(purchasedOfferId) ? UiAnim.pulse(purchasePulseElapsed, PURCHASE_PULSE_SEC) : 0.0F;
        float denyShake = offer.id().equals(deniedOfferId) ? UiAnim.dampedShake(denyShakeElapsed, DENY_SHAKE_SEC, 2.5F, 2.5F) : 0.0F;

        FieldInventoryTheme.itemCard(graphics, modern, left, top, right, bottom, Math.max(hover, buyPulse), buyPulse > 0.35F);

        int iconX = left + (right - left) / 2;
        int iconY = top + (bottom - top - PRICE_BAR) / 2 + 1;
        int modelWidth = right - left - 14;
        int modelHeight = bottom - top - PRICE_BAR - 10;
        boolean ammo = offer.ammoId() != null;
        if (ammo) {
            GlassTheme.fillRoundRect(modern, left + 3, top + 3, right - 3, top + 28,
                    0xCC0D0E10, 3);
            // Count has a separate row, so the sprite has no tiny overlay.
            // The cartridge pack is the only identifier here: occupy the free
            // middle of the card instead of leaving it at inventory-slot scale.
            ItemStack iconStack = stack.copyWithCount(1);
            GlassItemIcons.renderScaled(graphics, font, iconStack, iconX, top + 57, 3.6F);
        } else if (entry.width() > 1 || entry.height() > 1) {
            GlassItemIcons.renderModel(graphics, font, stack, iconX, iconY, modelWidth, modelHeight);
        } else {
            GlassItemIcons.renderScaled(graphics, font, stack, iconX, iconY,
                    cellIconScale(GRID_CELL - PRICE_BAR));
        }
        ContractItemMarker.drawBadge(graphics, stack, left, top, right, bottom);
        ArmorUpgradeIcon.drawCellBadge(graphics, stack, left, top, right, bottom);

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
                        unlocked ? COLOR_TEXT : COLOR_MUTED, 13);
                drawTextCentered(graphics,
                        Component.translatable("trader.raidpack.ammo_bundle", offer.ammoCount()),
                        left + 8, right - 8, top + 90, COLOR_MUTED, 9);
            }

            int shakePx = Math.round(denyShake);
            modern.setColor(!unlocked ? COLOR_LOCK_CHIP : 0x900A0B0D);
            modern.fillRoundRect(left + 4 + shakePx, bottom - PRICE_BAR - 3, right - 4 + shakePx, bottom - 4, 2.0F);
            Component priceLabel = !unlocked
                    ? Component.translatable(offer.minRank().titleKey())
                    : Component.literal(formatRoubles(offer.price()) + " ₽");
            int priceColor = !unlocked ? COLOR_LOCK : !afford ? COLOR_MUTED
                    : UiAnim.lerpArgb(COLOR_TEXT, COLOR_ACCENT_BRIGHT, Math.max(hover, buyPulse));
            drawTextFittedCentered(graphics, priceLabel, left + 6 + shakePx, right - 6 + shakePx,
                    bottom - PRICE_BAR - 1, priceColor, 7);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void drawSubChips(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY) {
        for (int index = 0; index < chipRects.size(); index++) {
            ChipRect chip = chipRects.get(index);
            boolean selected = activeSub == chip.sub();
            float hover = chipHover.get(index);
            FieldInventoryTheme.control(modern, chip.left(), chip.top(), chip.right(), chip.bottom(),
                    selected, hover, true);
            Component label = chip.sub() == null
                    ? Component.translatable("trader.raidpack.sub.all")
                    : Component.translatable(chip.sub().key());
            int textColor = selected ? COLOR_TEXT : UiAnim.lerpArgb(COLOR_MUTED, COLOR_TEXT, hover);
            drawTextCentered(graphics, label, chip.left(), chip.right(),
                    chip.top() + 9, textColor, 8);
        }
    }

    private List<ChipRect> layoutChips() {
        List<ChipRect> rects = new ArrayList<>();
        int left = LIST_LEFT + TRAY_PAD;
        int balanceWidth = Math.round(font.width(formatRoubles(roubles) + " \u20bd") * (11.0F / 9.0F));
        int rightEdge = BALANCE_RIGHT - balanceWidth - 16;
        int x = left;
        int row = 0;
        for (ProjectYTradeCatalog.Sub sub : allChipSubs()) {
            Component label = sub == null
                    ? Component.translatable("trader.raidpack.sub.all")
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
        int offset = panelOffset();
        int trackTop = listViewTop() + 6;
        int trackBottom = LIST_VIEW_BOTTOM - 6;
        modern.setColor(COLOR_SCROLL_TRACK);
        modern.fillRoundRect(SCROLL_LEFT + offset, trackTop, SCROLL_RIGHT + offset, trackBottom, 2.0F);
        int viewHeight = Math.max(1, trackBottom - trackTop);
        int thumbHeight = Math.max(24, viewHeight * viewHeight / (viewHeight + max));
        int thumbTop = trackTop + Math.round((viewHeight - thumbHeight) * (UiAnim.clamp(visualScroll, 0.0F, max) / max));
        modern.setColor(COLOR_SCROLL_THUMB);
        modern.fillRoundRect(SCROLL_LEFT + offset, thumbTop, SCROLL_RIGHT + offset, thumbTop + thumbHeight, 2.0F);
    }

    private void drawSurface(GuiGraphics graphics, ExtendedGuiGraphics modern,
                             int left, int top, int right, int bottom) {
        FieldInventoryTheme.panel(graphics, modern, left, top, right, bottom);
    }

    private Component ammoLabel(ProjectYTradeCatalog.Offer offer) {
        return Component.literal(AmmoLabels.of(new ResourceLocation(offer.ammoId())));
    }

    private float cellIconScale(int cellSize) {
        return Math.max(1.0F, (cellSize - 12) / 16.0F);
    }

    private GlassHoverCard.Content hoverContent(ProjectYTradeCatalog.Offer offer) {
        ItemStack stack = previewStack(offer);
        if (stack.isEmpty()) {
            return GlassHoverCard.ofItem(ItemStack.EMPTY);
        }
        List<GlassHoverCard.Row> leading = new ArrayList<>();
        if (fieldOffers != null) fieldOffers.stream().filter(entry -> entry.id().equals(offer.id())).findFirst()
                .ifPresent(entry -> leading.add(GlassHoverCard.row("trader.raidpack.field_stock",
                        String.valueOf(entry.stock()), COLOR_TEXT)));
        leading.add(GlassHoverCard.row("ui.raidpack.hover.price",
                GlassHoverCard.roubles(offer.price()), COLOR_ACCENT));
        // Weapons already print their magazine size in the stat rows; a second
        // capacity row would repeat it.
        if (fieldOffers == null && offer.capacity() > 0 && IGun.getIGunOrNull(stack) == null) {
            leading.add(GlassHoverCard.row("ui.raidpack.hover.capacity",
                    String.valueOf(offer.capacity()), COLOR_TEXT));
        }
        if (offer.minRank() != com.raidpack.pda.RatingProgression.Rank.NOVICE
                && offer.category() != ProjectYTradeCatalog.Category.ARMOR) {
            leading.add(GlassHoverCard.row("ui.raidpack.hover.required_rank",
                    Component.translatable(offer.minRank().titleKey()).getString(),
                    offer.isUnlocked(rating) ? COLOR_ACCENT : COLOR_LOCK));
        }
        String footer;
        int footerColor;
        if (!offer.isUnlocked(rating)) {
            footer = Component.translatable("trader.raidpack.requires_rank",
                    Component.translatable(offer.minRank().titleKey())).getString();
            footerColor = COLOR_LOCK;
        } else if (roubles < offer.price()) {
            footer = Component.translatable("trader.raidpack.cannot_afford").getString();
            footerColor = COLOR_LOCK;
        } else {
            footer = Component.translatable("trader.raidpack.buy").getString();
            footerColor = COLOR_ACCENT;
        }
        return GlassHoverCard.ofTraderItem(stack).withLeadingRows(leading).withFooter(footer, footerColor);
    }

    private static String tabKey(ProjectYTradeCatalog.Category category) {
        return switch (category) {
            case WEAPONS -> "trader.raidpack.tab.weapons";
            case ARMOR -> "trader.raidpack.tab.armor";
            case CONSUMABLES -> "trader.raidpack.tab.consumables";
            case FURNITURE -> "trader.raidpack.tab.furniture";
            case DEVICES -> "trader.raidpack.tab.devices";
        };
    }

    private GridOffer offerAt(double x, double y) {
        int viewTop = gridTop();
        int trayTop = listViewTop();
        int listLeft = listLeft();
        if (x < trayLeft() || x >= trayRight() || y < trayTop || y >= LIST_VIEW_BOTTOM) {
            return null;
        }
        int currentScroll = Math.round(visualScroll);
        for (GridOffer entry : gridOffers) {
            int top = entry.top(currentScroll, viewTop);
            int bottom = entry.bottom(currentScroll, viewTop);
            if (inside(x, y, entry.left(listLeft), top, entry.right(listLeft), bottom)) {
                return entry;
            }
        }
        return null;
    }

    private ProjectYTradeCatalog.Category tabAt(double x, double y) {
        if (fieldOffers != null) return null;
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
