package com.example.examplemod.client;

import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.SellFenceItemsPacket;
import com.example.examplemod.trade.ProjectYFenceCatalog;
import com.example.examplemod.trade.ProjectYFenceMenu;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;

/**
 * Fence (Скупщик) sell window.
 *
 * <p>Drawn in the shared 960x540 design space like the inventory screen,
 * with Modern UI rounded surfaces and vanilla item icons. The left panel is
 * the sell staging grid: only items listed in {@link ProjectYFenceCatalog}
 * are accepted ({@code SellSlot.mayPlace}), the payout label sums the
 * staged stacks live, and the sell button sends an authoritative request
 * that deletes the items and credits the wallet. The right panel is the
 * plain 36-slot backpack grid plus the fence's price list. Clicks go
 * through the vanilla container click machinery, so client and server stay
 * in sync without extra packets.</p>
 */
public final class ProjectYFenceScreen extends AbstractContainerScreen<ProjectYFenceMenu> {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = 18;
    private static final int SHELL_TOP = 16;
    private static final int SHELL_RIGHT = 942;
    private static final int SHELL_BOTTOM = 524;

    private static final int SELL_PANEL_LEFT = 40;
    private static final int SELL_PANEL_RIGHT = 470;
    private static final int BACK_PANEL_LEFT = 486;
    private static final int BACK_PANEL_RIGHT = 920;
    private static final int PANEL_TOP = 120;
    private static final int PANEL_BOTTOM = 476;

    private static final int SELL_CELL = 40;
    private static final int SELL_GAP = 8;
    private static final int BACK_CELL = 36;
    private static final int BACK_GAP = 3;
    private static final int SELL_GRID_LEFT = SELL_PANEL_LEFT + (SELL_PANEL_RIGHT
            - SELL_PANEL_LEFT - sellGridWidth()) / 2;
    private static final int SELL_GRID_TOP = 166;
    private static final int SELL_GRID_BOTTOM = SELL_GRID_TOP + sellGridWidth();

    private static final int BACK_GRID_LEFT = BACK_PANEL_LEFT + (BACK_PANEL_RIGHT
            - BACK_PANEL_LEFT - (9 * BACK_CELL + 8 * BACK_GAP)) / 2;
    private static final int BACK_GRID_TOP = 150;
    private static final int HOTBAR_TOP = BACK_GRID_TOP + 3 * (BACK_CELL + BACK_GAP) + 14;
    private static final int PRICE_TOP = HOTBAR_TOP + BACK_CELL + 40;

    private static final int SELL_BUTTON_LEFT = SELL_PANEL_LEFT + 24;
    private static final int SELL_BUTTON_RIGHT = SELL_PANEL_RIGHT - 24;
    private static final int SELL_BUTTON_TOP = 420;
    private static final int SELL_BUTTON_BOTTOM = 452;

    private static final int CLOSE_LEFT = 832;
    private static final int CLOSE_RIGHT = 920;
    private static final int CLOSE_TOP = 30;
    private static final int CLOSE_BOTTOM = 62;

    private static final int COLOR_BACKDROP = 0xED080B10;
    private static final int COLOR_SHELL = 0xFF11161E;
    private static final int COLOR_PANEL = 0xFF1A212C;
    private static final int COLOR_ROW = 0xFF202936;
    private static final int COLOR_ROW_HOVER = 0xFF2C3B4B;
    private static final int COLOR_TEXT = 0xFFF1F5F9;
    private static final int COLOR_MUTED = 0xFFBBC7D6;
    private static final int COLOR_DIM = 0xFF99AABE;
    private static final int COLOR_FAINT = 0xFF536477;
    private static final int COLOR_ACCENT = 0xFF73E2C2;
    private static final int COLOR_ACCENT_BRIGHT = 0xFFA1F2DA;
    private static final int COLOR_ACCENT_SOFT = 0xFF385B56;
    private static final int COLOR_GOLD = 0xFFFFC766;
    private static final int COLOR_GOLD_DIM = 0xFF8A744D;
    private static final int COLOR_SELL_ACTIVE = 0xFF2E6657;
    private static final int COLOR_OUTLINE = 0xFF39485C;

    // Staging cells read as recessed dark pits with a green edge: the visual
    // opposite of the backpack's neutral steel cells.
    private static final int COLOR_SELL_CELL = 0xFF0A1210;
    private static final int COLOR_SELL_CELL_HOVER = 0xFF14241F;
    private static final int COLOR_SELL_EDGE = 0xFF4E7A6C;
    private static final int COLOR_BACK_CELL = 0xFF0B0F16;
    private static final int COLOR_BACK_CELL_HOVER = 0xFF1B2532;
    private static final int COLOR_BACK_EDGE = 0xFF43536A;

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;

    public ProjectYFenceScreen(ProjectYFenceMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
    }

    private static int sellGridWidth() {
        return 3 * SELL_CELL + 2 * SELL_GAP;
    }

    @Override
    protected void init() {
        imageWidth = DESIGN_WIDTH;
        imageHeight = DESIGN_HEIGHT;
        updateLayout();
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        // All painting happens in render(); the vanilla background stays empty.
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
            drawSellPanel(graphics, modern, designMouseX, designMouseY);
            drawBackpackPanel(graphics, modern, designMouseX, designMouseY);
            renderFloatingStack(graphics, designMouseX, designMouseY);
        } finally {
            graphics.pose().popPose();
        }

        ItemStack hovered = stackAt(designMouseX, designMouseY);
        if (!hovered.isEmpty()) {
            graphics.renderTooltip(font, hovered, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 && button != 1) {
            return true;
        }
        double designX = toDesignX(mouseX);
        double designY = toDesignY(mouseY);

        if (inside(designX, designY, CLOSE_LEFT, CLOSE_TOP, CLOSE_RIGHT, CLOSE_BOTTOM)) {
            onClose();
            return true;
        }

        if (inside(designX, designY, SELL_BUTTON_LEFT, SELL_BUTTON_TOP,
                SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM) && payout() > 0) {
            ModNetworking.sendToServer(new SellFenceItemsPacket());
            return true;
        }

        int slot = slotAt(designX, designY);
        if (slot >= 0 && minecraft.gameMode != null && minecraft.player != null) {
            ClickType clickType = hasShiftDown() ? ClickType.QUICK_MOVE : ClickType.PICKUP;
            minecraft.gameMode.handleInventoryMouseClick(
                    menu.containerId, slot, button, clickType, minecraft.player);
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        // Slot positions are neutral, so vanilla's drag-paint bookkeeping has
        // nothing to hold on to; pick up and place with clicks instead.
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_E) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Total payout the fence would pay for the staged stacks right now. */
    private int payout() {
        int total = 0;
        for (int slot = 0; slot < ProjectYFenceMenu.SELL_SLOT_COUNT; slot++) {
            total += ProjectYFenceCatalog.priceFor(
                    menu.getSellContainer().getItem(slot));
        }
        return total;
    }

    private int slotAt(double x, double y) {
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                int left = SELL_GRID_LEFT + col * (SELL_CELL + SELL_GAP);
                int top = SELL_GRID_TOP + row * (SELL_CELL + SELL_GAP);
                if (inside(x, y, left, top, left + SELL_CELL, top + SELL_CELL)) {
                    return ProjectYFenceMenu.SELL_SLOT_START + row * 3 + col;
                }
            }
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int left = BACK_GRID_LEFT + col * (BACK_CELL + BACK_GAP);
                int top = BACK_GRID_TOP + row * (BACK_CELL + BACK_GAP);
                if (inside(x, y, left, top, left + BACK_CELL, top + BACK_CELL)) {
                    return 9 + row * 9 + col;
                }
            }
        }
        for (int col = 0; col < 9; col++) {
            int left = BACK_GRID_LEFT + col * (BACK_CELL + BACK_GAP);
            if (inside(x, y, left, HOTBAR_TOP, left + BACK_CELL, HOTBAR_TOP + BACK_CELL)) {
                return col;
            }
        }
        return -1;
    }

    private ItemStack stackAt(double x, double y) {
        int slot = slotAt(x, y);
        return slot >= 0 ? menu.slots.get(slot).getItem() : ItemStack.EMPTY;
    }

    private void drawShell(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        modern.setColor(0xFF2A3442);
        modern.fillRoundRect(SHELL_LEFT - 1, SHELL_TOP - 1, SHELL_RIGHT + 1, SHELL_BOTTOM + 1, 14.0F);
        modern.setColor(COLOR_SHELL);
        modern.fillRoundRect(SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM, 14.0F);
        graphics.fill(40, 100, 920, 101, 0xFF2A3442);
        drawText(graphics, Component.translatable("fence.examplemod.hint"), 48, 501, COLOR_DIM, 8);
    }

    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            double mouseX, double mouseY) {
        drawFenceMark(graphics, modern, 66, 54);
        drawText(graphics, Component.translatable("fence.examplemod.title"), 100, 30, COLOR_TEXT, 16);
        drawText(graphics, Component.translatable("fence.examplemod.subtitle"), 101, 56, COLOR_DIM, 8);

        drawTextRight(graphics, Component.translatable("fence.examplemod.balance"), 820, 34, COLOR_DIM, 7);
        drawTextRight(graphics, Component.literal(formatRoubles(menu.getRoubles()) + " ₽"),
                820, 48, COLOR_GOLD, 14);

        boolean hovered = inside(mouseX, mouseY, CLOSE_LEFT, CLOSE_TOP, CLOSE_RIGHT, CLOSE_BOTTOM);
        modern.setColor(hovered ? COLOR_ROW_HOVER : COLOR_ROW);
        modern.fillRoundRect(CLOSE_LEFT, CLOSE_TOP, CLOSE_RIGHT, CLOSE_BOTTOM, 7.0F);
        outline(graphics, CLOSE_LEFT, CLOSE_TOP, CLOSE_RIGHT, CLOSE_BOTTOM, COLOR_OUTLINE);
        drawTextCentered(graphics, Component.translatable("fence.examplemod.close"),
                CLOSE_LEFT, CLOSE_RIGHT, 42, COLOR_TEXT, 8);
    }

    private void drawSellPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               double mouseX, double mouseY) {
        modern.setColor(COLOR_PANEL);
        modern.fillRoundRect(SELL_PANEL_LEFT, PANEL_TOP, SELL_PANEL_RIGHT, PANEL_BOTTOM, 9.0F);
        drawText(graphics, Component.translatable("fence.examplemod.goods"),
                SELL_PANEL_LEFT + 16, PANEL_TOP + 13, COLOR_DIM, 9);
        graphics.fill(SELL_PANEL_LEFT + 14, PANEL_TOP + 32, SELL_PANEL_RIGHT - 14, PANEL_TOP + 33,
                0x573B514C);

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                int left = SELL_GRID_LEFT + col * (SELL_CELL + SELL_GAP);
                int top = SELL_GRID_TOP + row * (SELL_CELL + SELL_GAP);
                boolean hovered = inside(mouseX, mouseY, left, top,
                        left + SELL_CELL, top + SELL_CELL);
                modern.setColor(hovered ? COLOR_SELL_CELL_HOVER : COLOR_SELL_CELL);
                modern.fillRoundRect(left, top, left + SELL_CELL, top + SELL_CELL, 3.0F);
                outline(graphics, left, top, left + SELL_CELL, top + SELL_CELL,
                        hovered ? COLOR_ACCENT : COLOR_SELL_EDGE);
                drawSlotStack(graphics, menu.getSellContainer().getItem(
                        row * 3 + col), left, top, SELL_CELL);
            }
        }

        int payout = payout();
        drawText(graphics, Component.translatable("fence.examplemod.payout"),
                SELL_PANEL_LEFT + 24, 330, COLOR_DIM, 7);
        drawText(graphics, Component.literal(formatRoubles(payout) + " ₽"),
                SELL_PANEL_LEFT + 24, 344, payout > 0 ? COLOR_GOLD : COLOR_GOLD_DIM, 16);
        drawText(graphics, Component.translatable(payout > 0
                        ? "fence.examplemod.quote.ready" : "fence.examplemod.quote.empty"),
                SELL_PANEL_LEFT + 24, 374, payout > 0 ? COLOR_ACCENT : COLOR_FAINT, 8);

        boolean sellHover = inside(mouseX, mouseY, SELL_BUTTON_LEFT, SELL_BUTTON_TOP,
                SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM);
        boolean active = payout > 0;
        modern.setColor(active ? (sellHover ? COLOR_ACCENT_BRIGHT : COLOR_SELL_ACTIVE)
                : COLOR_ROW);
        modern.fillRoundRect(SELL_BUTTON_LEFT, SELL_BUTTON_TOP,
                SELL_BUTTON_RIGHT, SELL_BUTTON_BOTTOM, 7.0F);
        outline(graphics, SELL_BUTTON_LEFT, SELL_BUTTON_TOP, SELL_BUTTON_RIGHT,
                SELL_BUTTON_BOTTOM, active ? (sellHover ? COLOR_ACCENT : COLOR_SELL_EDGE)
                        : COLOR_OUTLINE);
        drawTextCentered(graphics, Component.translatable("fence.examplemod.sell"),
                SELL_BUTTON_LEFT, SELL_BUTTON_RIGHT,
                (SELL_BUTTON_TOP + SELL_BUTTON_BOTTOM) / 2 - 5,
                active ? COLOR_TEXT : COLOR_MUTED, 9);
    }

    private void drawBackpackPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   double mouseX, double mouseY) {
        modern.setColor(COLOR_PANEL);
        modern.fillRoundRect(BACK_PANEL_LEFT, PANEL_TOP, BACK_PANEL_RIGHT, PANEL_BOTTOM, 9.0F);
        drawText(graphics, Component.translatable("fence.examplemod.backpack"),
                BACK_PANEL_LEFT + 16, PANEL_TOP + 13, COLOR_DIM, 9);
        graphics.fill(BACK_PANEL_LEFT + 14, PANEL_TOP + 32, BACK_PANEL_RIGHT - 14, PANEL_TOP + 33,
                0x573B514C);

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                drawBackCell(graphics, modern, mouseX, mouseY, col,
                        BACK_GRID_TOP + row * (BACK_CELL + BACK_GAP),
                        menu.slots.get(9 + row * 9 + col).getItem());
            }
        }
        for (int col = 0; col < 9; col++) {
            drawBackCell(graphics, modern, mouseX, mouseY, col, HOTBAR_TOP,
                    menu.slots.get(col).getItem());
        }

        graphics.fill(BACK_PANEL_LEFT + 16, HOTBAR_TOP + BACK_CELL + 12, BACK_PANEL_RIGHT - 16,
                HOTBAR_TOP + BACK_CELL + 13, 0x573B514C);
        drawText(graphics, Component.translatable("fence.examplemod.controls"),
                BACK_PANEL_LEFT + 16, HOTBAR_TOP + BACK_CELL + 20, COLOR_FAINT, 7);

        drawPriceList(graphics, modern, PRICE_TOP);
    }

    private void drawBackCell(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY, int col, int top, ItemStack stack) {
        int left = BACK_GRID_LEFT + col * (BACK_CELL + BACK_GAP);
        boolean hovered = inside(mouseX, mouseY, left, top, left + BACK_CELL, top + BACK_CELL);
        modern.setColor(hovered ? COLOR_BACK_CELL_HOVER : COLOR_BACK_CELL);
        modern.fillRoundRect(left, top, left + BACK_CELL, top + BACK_CELL, 3.0F);
        outline(graphics, left, top, left + BACK_CELL, top + BACK_CELL,
                hovered ? COLOR_MUTED : COLOR_BACK_EDGE);
        drawSlotStack(graphics, stack, left, top, BACK_CELL);
    }

    /** The fence's buy-back list, so the player sees what has value. */
    private void drawPriceList(GuiGraphics graphics, ExtendedGuiGraphics modern, int top) {
        drawText(graphics, Component.translatable("fence.examplemod.price_list"),
                BACK_PANEL_LEFT + 16, top, COLOR_DIM, 7);
        graphics.fill(BACK_PANEL_LEFT + 16, top + 14, BACK_PANEL_RIGHT - 16, top + 15, 0x573B514C);

        List<Item> items = ProjectYFenceCatalog.sellableItems();
        int row = top + 24;
        for (Item item : items) {
            ItemStack stack = new ItemStack(item);
            graphics.renderItem(stack, BACK_PANEL_LEFT + 18, row);
            drawText(graphics, stack.getHoverName(), BACK_PANEL_LEFT + 44, row + 4,
                    COLOR_MUTED, 9);
            drawTextRight(graphics, Component.literal(
                            formatRoubles(ProjectYFenceCatalog.unitPrice(item)) + " ₽"),
                    BACK_PANEL_RIGHT - 20, row + 4, COLOR_GOLD, 9);
            row += 22;
        }
    }

    private void drawSlotStack(GuiGraphics graphics, ItemStack stack, int left, int top, int cell) {
        if (stack.isEmpty()) {
            return;
        }
        int x = left + (cell - 16) / 2;
        int y = top + (cell - 16) / 2;
        graphics.renderItem(stack, x, y);
        if (stack.getCount() > 1) {
            graphics.renderItemDecorations(font, stack, x, y);
        }
    }

    private void renderFloatingStack(GuiGraphics graphics, double designMouseX, double designMouseY) {
        ItemStack carried = menu.getCarried();
        if (carried.isEmpty()) {
            return;
        }
        int x = (int) designMouseX - 8;
        int y = (int) designMouseY - 8;
        graphics.renderItem(carried, x, y);
        if (carried.getCount() > 1) {
            graphics.renderItemDecorations(font, carried, x, y);
        }
    }

    /** One-pixel rectangle outline drawn as four fills. */
    private static void outline(GuiGraphics graphics, int left, int top, int right, int bottom,
                                int color) {
        graphics.fill(left, top, right, top + 1, color);
        graphics.fill(left, bottom - 1, right, bottom, color);
        graphics.fill(left, top, left + 1, bottom, color);
        graphics.fill(right - 1, top, right, bottom, color);
    }

    /** Simple crate monogram of the buy-back window. */
    private void drawFenceMark(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               int centerX, int centerY) {
        modern.setColor(COLOR_ACCENT_SOFT);
        modern.fillRoundRect(centerX - 17, centerY - 17, centerX + 17, centerY + 17, 17.0F);
        graphics.fill(centerX - 10, centerY - 8, centerX + 10, centerY + 8, COLOR_ACCENT);
        graphics.fill(centerX - 2, centerY - 8, centerX + 2, centerY + 8, COLOR_ACCENT_SOFT);
        graphics.fill(centerX - 10, centerY - 1, centerX + 10, centerY + 1, COLOR_ACCENT_SOFT);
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
