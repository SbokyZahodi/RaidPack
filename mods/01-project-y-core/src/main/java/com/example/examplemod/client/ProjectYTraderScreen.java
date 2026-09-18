package com.example.examplemod.client;

import com.example.examplemod.network.BuyTraderOfferPacket;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import com.example.examplemod.trade.ProjectYTradeCatalog.Sub;
import com.tacz.guns.api.TimelessAPI;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.ChatFormatting;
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
 * <p>Drawn in the shared 960x540 design space like the PDA, with Modern UI
 * rounded surfaces and vanilla item icons. The header carries the trader
 * brand mark and the rouble balance; the left column holds the four
 * category tabs (weapons, armor, consumables, furniture) with stock badges plus a
 * reputation summary block. The list panel adds a row of
 * sub-category filter chips above the offers (weapon classes per the TaCZ
 * type, armor weight classes, consumable kinds and furniture zones). A left-click on an
 * unlocked row sends an authoritative purchase request to the server,
 * which answers with the trade sound and a balance refresh. Long tabs
 * scroll with the mouse wheel; only rows inside the list viewport are
 * drawn and clickable.</p>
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
    private static final int ROW_HEIGHT = 52;
    private static final int ROW_GAP = 5;
    private static final int ROW_LEFT = LIST_LEFT + 12;
    private static final int ROW_RIGHT = LIST_RIGHT - 22;
    private static final int PRICE_RIGHT = LIST_RIGHT - 34;

    private static final int CLOSE_LEFT = LIST_RIGHT - 88;
    private static final int CLOSE_RIGHT = LIST_RIGHT;
    private static final int CLOSE_TOP = 30;
    private static final int CLOSE_BOTTOM = 62;

    // GLASS: dark stalker glass — translucent bodies, teal/gold identity kept.
    private static final int COLOR_BACKDROP = 0xA8080B10;
    private static final int COLOR_SHELL = 0xB311161E;
    private static final int COLOR_PANEL = GlassTheme.TEAL_PANEL;
    private static final int COLOR_ROW = GlassTheme.TEAL_ROW;
    private static final int COLOR_ROW_HOVER = GlassTheme.TEAL_ROW_HOVER;
    private static final int COLOR_ROW_LOCKED = 0x991B212B;
    private static final int COLOR_ICON_SLOT = 0xFF19212B;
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
    private static final int COLOR_DIVIDER = 0x573B514C;
    private static final int COLOR_METER_TRACK = 0xA92A3735;
    private static final int COLOR_METER_HIGHLIGHT = 0x663F6257;
    private static final int COLOR_COIN_BG = 0x5D443721;
    private static final int COLOR_COIN_INNER = 0x856B4E26;
    private static final int COLOR_COIN_SLOT = 0xFF654B2E;
    private static final int COLOR_SCROLL_TRACK = 0xFF242E38;
    private static final int COLOR_SCROLL_THUMB = 0xFF3D4A57;

    /** One drawn filter chip: a sub-group, or {@code null} for "all". */
    private record ChipRect(Sub sub, int left, int top, int right, int bottom) {
    }

    private final String traderId;
    private final int traderIndex;
    private int reputation;
    private int roubles;
    private ProjectYTradeCatalog.Category activeTab = ProjectYTradeCatalog.Category.WEAPONS;
    /** Active sub-group filter, {@code null} shows the whole tab. */
    private ProjectYTradeCatalog.Sub activeSub;
    private List<ChipRect> chipRects = List.of();
    private int chipRowCount = 1;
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
        scrollPixels = Math.min(scrollPixels, maxScroll());
    }

    @Override
    protected void init() {
        updateLayout();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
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
        } finally {
            graphics.pose().popPose();
        }

        ProjectYTradeCatalog.Offer hovered = offerAt(designMouseX, designMouseY);
        if (hovered != null) {
            ItemStack preview = hovered.previewStack();
            if (!preview.isEmpty()) {
                // Compact custom tooltip; the full TaCZ gun tooltip is a
                // dozen lines tall and covers half of the storefront.
                graphics.renderComponentTooltip(font, compactTooltip(hovered, preview),
                        mouseX, mouseY);
            }
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return true;
        }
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
            }
            activeTab = tab;
            scrollPixels = 0;
            return true;
        }

        ChipRect chip = chipAt(designMouseX, designMouseY);
        if (chip != null) {
            activeSub = chip.sub();
            scrollPixels = 0;
            return true;
        }

        // A left-click on an unlocked row is the purchase gesture. The server
        // re-validates everything and plays the trade sound; locked rows are
        // inert so reputation-gated stock cannot be requested from the UI.
        ProjectYTradeCatalog.Offer offer = offerAt(designMouseX, designMouseY);
        if (offer != null && offer.isUnlocked(reputation)) {
            ModNetworking.sendToServer(new BuyTraderOfferPacket(traderId, offer.id()));
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollDelta) {
        double designMouseY = toDesignY(mouseY);
        double designMouseX = toDesignX(mouseX);
        if (designMouseX >= LIST_LEFT && designMouseX < LIST_RIGHT
                && designMouseY >= listViewTop() && designMouseY < LIST_VIEW_BOTTOM
                && maxScroll() > 0) {
            scrollPixels = clampScroll(scrollPixels - (int) Math.signum(scrollDelta)
                    * (ROW_HEIGHT + ROW_GAP));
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
            activeTab = ProjectYTradeCatalog.Category.values()[keyCode - GLFW.GLFW_KEY_1];
            activeSub = null;
            scrollPixels = 0;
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

    /** First row slot below the chip filter rows. */
    private int listViewTop() {
        return CHIP_TOP + chipRowCount * CHIP_PITCH;
    }

    private int rowTop(int index) {
        return listViewTop() + index * (ROW_HEIGHT + ROW_GAP) - scrollPixels;
    }

    private int maxScroll() {
        int count = visibleOffers().size();
        if (count == 0) {
            return 0;
        }
        int totalHeight = count * (ROW_HEIGHT + ROW_GAP) - ROW_GAP;
        return Math.max(0, totalHeight - (LIST_VIEW_BOTTOM - listViewTop()));
    }

    private int clampScroll(int value) {
        return Math.max(0, Math.min(maxScroll(), value));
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

    /** Reputation scale for the active tab. */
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

        List<ProjectYTradeCatalog.Offer> offers = visibleOffers();
        drawSubChips(graphics, modern, mouseX, mouseY);

        scrollPixels = clampScroll(scrollPixels);
        // Clip rows to the list viewport so scrolled content never bleeds
        // over the panel edges. Scissor takes raw screen coordinates, hence
        // the design-space conversion below.
        int viewTop = listViewTop();
        int clipLeft = Math.round(originX + LIST_LEFT * layoutScale);
        int clipTop = Math.round(originY + viewTop * layoutScale);
        int clipRight = Math.round(originX + (LIST_RIGHT - 16) * layoutScale);
        int clipBottom = Math.round(originY + LIST_VIEW_BOTTOM * layoutScale);
        graphics.enableScissor(clipLeft, clipTop, clipRight, clipBottom);
        try {
            for (int index = 0; index < offers.size(); index++) {
                int top = rowTop(index);
                if (top + ROW_HEIGHT <= viewTop || top >= LIST_VIEW_BOTTOM) {
                    continue;
                }
                drawRow(graphics, modern, offers.get(index), index, top, mouseX, mouseY);
            }
        } finally {
            graphics.disableScissor();
        }
        if (offers.isEmpty()) {
            drawText(graphics, Component.translatable("trader.examplemod.empty"),
                    LIST_LEFT + 24, viewTop + 18, COLOR_DIM, 9);
        }
        drawScrollbar(modern);
    }

    /**
     * Sub-category filter chips between the list header and the rows. The
     * first chip clears the filter ("all"), the rest follow the tab's
     * sub-groups; layout wraps and the viewport top follows the row count.
     */
    private void drawSubChips(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY) {
        chipRects = layoutChips();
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

    /** Greedy left-to-right wrap of the active tab's chips. */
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

    /** The "all" chip followed by the active tab's sub-groups. */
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

    private void drawRow(GuiGraphics graphics, ExtendedGuiGraphics modern,
                         ProjectYTradeCatalog.Offer offer, int index, int top,
                         double mouseX, double mouseY) {
        boolean unlocked = offer.isUnlocked(reputation);
        boolean afford = roubles >= offer.price();
        boolean hovered = unlocked && inside(mouseX, mouseY, ROW_LEFT, top,
                ROW_RIGHT, top + ROW_HEIGHT);
        modern.setColor(!unlocked ? COLOR_ROW_LOCKED : hovered ? COLOR_ROW_HOVER : COLOR_ROW);
        modern.fillRoundRect(ROW_LEFT, top, ROW_RIGHT, top + ROW_HEIGHT, 4.0F);
        graphics.fill(ROW_LEFT, top + 8, ROW_LEFT + 2, top + ROW_HEIGHT - 8,
                !unlocked ? COLOR_LOCK : hovered ? COLOR_ACCENT : COLOR_ACCENT_SOFT);

        drawText(graphics, String.format(Locale.ROOT, "%02d", index + 1),
                ROW_LEFT + 12, top + 22, COLOR_FAINT, 7);

        modern.setColor(COLOR_ICON_SLOT);
        modern.fillRoundRect(ROW_LEFT + 32, top + 12, ROW_LEFT + 60, top + 40, 4.0F);
        ItemStack stack = offer.previewStack();
        if (!stack.isEmpty()) {
            graphics.renderItem(stack, ROW_LEFT + 38, top + 18);
            if (stack.getCount() > 1) {
                graphics.renderItemDecorations(font, stack,
                        ROW_LEFT + 38, top + 18);
            }
        }
        drawText(graphics, offerName(offer, stack), ROW_LEFT + 72, top + 9,
                unlocked ? COLOR_TEXT : COLOR_DIM, 10);
        if (!unlocked) {
            drawRequirementChip(graphics, modern, offer, top);
        } else if (!afford) {
            drawText(graphics, Component.translatable("trader.examplemod.cannot_afford"),
                    ROW_LEFT + 72, top + 31, COLOR_LOCK, 7);
        } else {
            drawText(graphics, Component.translatable("trader.examplemod.buy"),
                    ROW_LEFT + 72, top + 31, hovered ? COLOR_ACCENT : COLOR_FAINT, 7);
        }

        String price = formatRoubles(offer.price()) + " ₽";
        int priceColor = !unlocked ? COLOR_GOLD_DIM : !afford ? COLOR_LOCK : COLOR_GOLD;
        drawTextRight(graphics, Component.literal(price), PRICE_RIGHT,
                unlocked ? top + 17 : top + 9, priceColor, 11);
    }

    /**
     * Reputation requirement as a small chip under the price: same row
     * geometry as unlocked stock, no dark slab over the icon, and a lock
     * stripe on the left so the state reads at a glance.
     */
    private void drawRequirementChip(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                     ProjectYTradeCatalog.Offer offer, int top) {
        Component label = Component.translatable("trader.examplemod.locked", offer.minReputation());
        int textWidth = Math.round(font.width(label) * (7.0F / 9.0F));
        int chipWidth = textWidth + 14;
        int chipHeight = 15;
        int chipTop = top + 27;
        modern.setColor(COLOR_LOCK_CHIP);
        modern.fillRoundRect(PRICE_RIGHT - chipWidth, chipTop,
                PRICE_RIGHT, chipTop + chipHeight, 3.0F);
        drawText(graphics, label, PRICE_RIGHT - chipWidth + 7, chipTop + 4, COLOR_LOCK, 7);
    }

    private void drawScrollbar(ExtendedGuiGraphics modern) {
        int max = maxScroll();
        if (max <= 0) {
            return;
        }
        int trackLeft = LIST_RIGHT - 14;
        int trackRight = LIST_RIGHT - 8;
        modern.setColor(COLOR_SCROLL_TRACK);
        modern.fillRoundRect(trackLeft, listViewTop(), trackRight, LIST_VIEW_BOTTOM, 3.0F);
        int viewHeight = LIST_VIEW_BOTTOM - listViewTop();
        int thumbHeight = Math.max(24, viewHeight * viewHeight
                / (viewHeight + max));
        int thumbTop = listViewTop() + (viewHeight - thumbHeight) * scrollPixels / max;
        modern.setColor(COLOR_SCROLL_THUMB);
        modern.fillRoundRect(trackLeft, thumbTop, trackRight, thumbTop + thumbHeight, 3.0F);
    }

    /** Coin monogram of the storefront, echoing the PDA brand mark. */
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
                // Small cabinet/bench mark for the base-furnishing tab.
                graphics.fill(centerX - 9, centerY - 7, centerX + 9, centerY - 4, color);
                graphics.fill(centerX - 7, centerY - 4, centerX + 7, centerY + 5, color);
                graphics.fill(centerX - 9, centerY + 5, centerX - 6, centerY + 9, color);
                graphics.fill(centerX + 6, centerY + 5, centerX + 9, centerY + 9, color);
                graphics.fill(centerX - 1, centerY - 1, centerX + 1, centerY + 1, COLOR_ICON_SLOT);
            }
        }
    }

    /** Slightly raised inner plate of the left column. */
    private void modernBlock(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        modern.setColor(COLOR_ROW);
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
    }

    private Component offerName(ProjectYTradeCatalog.Offer offer, ItemStack stack) {
        if (!stack.isEmpty()) {
            String name = stack.getHoverName().getString();
            return Component.literal(stack.getCount() > 1
                    ? name + " × " + stack.getCount() : name);
        }
        return Component.literal(offer.id());
    }

    /**
     * Two-to-six line tooltip: name, class, guns keep caliber/damage, armor
     * suits show the balance split (bullets/claws/contamination) read from
     * the shared {@code ArmorStats} registry. Missing index entries simply
     * drop their line instead of failing the render.
     */
    private List<Component> compactTooltip(ProjectYTradeCatalog.Offer offer, ItemStack stack) {
        List<Component> lines = new ArrayList<>();
        lines.add(stack.getHoverName().copy().withStyle(ChatFormatting.WHITE));
        if (offer.sub() != null && offer.sub() != Sub.AMMO) {
            lines.add(Component.translatable("trader.examplemod.tooltip.class",
                    Component.translatable(offer.sub().key())).withStyle(ChatFormatting.GRAY));
        }
        addArmorTooltipLines(offer, lines);
        if (offer.gunId() != null) {
            TimelessAPI.getCommonGunIndex(new ResourceLocation(offer.gunId())).ifPresent(index -> {
                TimelessAPI.getClientAmmoIndex(index.getGunData().getAmmoId()).ifPresent(ammo ->
                        lines.add(Component.translatable("trader.examplemod.tooltip.caliber",
                                Component.translatable(ammo.getName())).withStyle(ChatFormatting.GRAY)));
                var bullet = index.getBulletData();
                float damage = bullet.getDamageAmount();
                int pellets = bullet.getBulletAmount();
                String value = pellets > 1
                        ? trimDamage(damage) + " × " + pellets
                        : trimDamage(damage);
                lines.add(Component.translatable("trader.examplemod.tooltip.damage", value)
                        .withStyle(ChatFormatting.GRAY));
            });
        }
        return lines;
    }

    /**
     * Armor balance readout for suit offers. The suit id is parsed from the
     * {@code examplemod:legacy_armor_<id>} item id so the client screen does
     * not depend on content classes; unknown suits simply add no lines.
     */
    private static void addArmorTooltipLines(ProjectYTradeCatalog.Offer offer, List<Component> lines) {
        if (offer.category() != ProjectYTradeCatalog.Category.ARMOR || offer.itemId() == null) {
            return;
        }
        final String prefix = "examplemod:legacy_armor_";
        if (!offer.itemId().startsWith(prefix)) {
            return;
        }
        String suitId = offer.itemId().substring(prefix.length());
        com.example.examplemod.armor.ArmorStats stats =
                com.example.examplemod.armor.ArmorStats.get(suitId);
        if (stats == null) {
            return;
        }
        lines.add(Component.translatable("trader.examplemod.tooltip.armor",
                Math.round(stats.bullet() * 100.0F), Math.round(stats.mutant() * 100.0F))
                .withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("trader.examplemod.tooltip.armor_infection",
                Math.round(stats.bio() * 100.0F), Math.round(stats.thermal() * 100.0F),
                Math.round(stats.radiation() * 100.0F), Math.round(stats.psi() * 100.0F))
                .withStyle(ChatFormatting.GRAY));
    }

    /** Whole numbers without the decimal tail (6.0 -> "6"). */
    private static String trimDamage(float damage) {
        return damage == Math.floor(damage)
                ? String.valueOf((int) damage)
                : String.format(Locale.ROOT, "%.1f", damage);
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

    private ProjectYTradeCatalog.Offer offerAt(double x, double y) {
        if (x < ROW_LEFT || x >= ROW_RIGHT || y < listViewTop() || y >= LIST_VIEW_BOTTOM) {
            return null;
        }
        List<ProjectYTradeCatalog.Offer> offers = visibleOffers();
        for (int index = 0; index < offers.size(); index++) {
            int top = rowTop(index);
            if (y >= top && y < top + ROW_HEIGHT) {
                return offers.get(index);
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
}
