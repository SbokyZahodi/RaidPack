package com.raidpack.hideout.client;

import com.raidpack.client.FieldInventoryTheme;
import com.raidpack.client.GlassHoverCard;
import com.raidpack.client.GlassItemIcons;
import com.raidpack.client.PdaGlyphs;
import com.raidpack.client.UiAnim;
import com.raidpack.hideout.HideoutActionPacket;
import com.raidpack.hideout.HideoutProgression;
import com.raidpack.hideout.HideoutSnapshotPacket;
import com.raidpack.hideout.client.WorkshopLayout.Rect;
import com.raidpack.network.ModNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.UUID;

import static com.raidpack.hideout.client.HideoutUiParts.*;
import static com.raidpack.hideout.client.WorkshopCanvas.*;

/**
 * Workshop "Storage" tab: crafts specialized placeable hideout containers
 * (Salvage Crate, Ammo Crate, Medical Cabinet, Reinforced Safe) unlocked at
 * Workshop levels II and III.
 */
public final class WorkshopStorageScreen extends Screen {
    private static final int CONTENT_X = 46;
    private static final int CONTENT_RIGHT = 1234;
    private static final int CONTENT_W = CONTENT_RIGHT - CONTENT_X;

    private final WorkshopCanvas c = new WorkshopCanvas();
    private HideoutSnapshotPacket state;
    private String confirmation = "", feedback = "";
    private boolean feedbackPositive;
    private boolean waiting, transition;
    private ItemStack hover = ItemStack.EMPTY;

    public WorkshopStorageScreen(HideoutSnapshotPacket packet) {
        super(Component.translatable("g2.workshop.title"));
        accept(packet);
    }

    public UUID session() { return state.session(); }

    public void transition() { transition = true; }

    public void accept(HideoutSnapshotPacket packet) {
        if (state != null && state.revision() != packet.revision()) {
            boolean craftOk = waiting && packet.message().isBlank() && confirmation.startsWith("storage:");
            confirmation = "";
            waiting = false;
            feedback = craftOk ? WorkshopCanvas.tr("g2.hideout.storage_crafted") : "";
            feedbackPositive = craftOk;
        }
        state = packet;
        if (!packet.message().isBlank()) {
            feedback = WorkshopCanvas.trMessage(packet.message());
            feedbackPositive = false;
            waiting = false;
            confirmation = "";
        }
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void tick() {
        if (minecraft.player == null || !minecraft.player.isAlive()
                || minecraft.player.distanceToSqr(state.pos().getCenter()) > 36) onClose();
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        hover = ItemStack.EMPTY;
        c.begin(g, width, height, mouseX, mouseY);
        try {
            c.storageFrame(state.roubles(), () -> request("armor", ""), () -> request("weapon", ""));
            c.closeControl(this::onClose);

            int workshopLevel = stationLevel(state, "workshop");
            drawStatusBar(workshopLevel);

            int gridTop = 144;
            int gridH = 480;
            int gapX = 18;
            int gapY = 16;
            int cardW = (CONTENT_W - gapX) / 2;
            int cardH = (gridH - gapY) / 2;

            List<HideoutProgression.StorageRecipe> recipes = HideoutProgression.STORAGES;
            for (int i = 0; i < recipes.size(); i++) {
                var recipe = recipes.get(i);
                int col = i % 2;
                int row = i / 2;
                Rect card = new Rect(CONTENT_X + col * (cardW + gapX), gridTop + row * (cardH + gapY), cardW, cardH);
                drawStorageCard(g, card, recipe, workshopLevel);
            }

            if (!feedback.isBlank()) {
                int msgX = WorkshopLayout.CLOSE.right() + 24;
                c.textFit(feedback, msgX, 661, 1.02F, CONTENT_RIGHT - msgX - 24,
                        feedbackPositive ? DONE_GREEN : ERROR);
            }

            if (!hover.isEmpty()) {
                GlassHoverCard.drawField(g, c.ui, font, GlassHoverCard.ofItem(hover),
                        (int) c.mx, (int) c.my, 24, 40, 1256, 680, ACCENT, ACCENT_SOFT);
            } else {
                GlassHoverCard.drawIdle(g, c.ui, font, c.mx, c.my);
            }
        } finally {
            c.end();
        }
    }

    private void drawStatusBar(int workshopLevel) {
        boolean unlocked = workshopLevel >= 2;
        int y = 104;
        PdaGlyphs.draw(c.ui, unlocked ? PdaGlyphs.Icon.CRATE : PdaGlyphs.Icon.LOCK,
                CONTENT_X, y + 1, 13, unlocked ? ACCENT : ERROR);
        String text = unlocked
                ? WorkshopCanvas.tr("g2.workshop.storage_status_lvl", HideoutProgression.roman(workshopLevel))
                : WorkshopCanvas.tr("g2.workshop.storage_locked_banner");
        boldTextFit(c, text, CONTENT_X + 20, y, 0.98F, CONTENT_W - 140, unlocked ? TEXT : ERROR);

        String badge = WorkshopCanvas.tr("g2.hideout.level_badge",
                HideoutProgression.roman(workshopLevel), HideoutProgression.roman(HideoutProgression.MAX_LEVEL));
        boolean maxed = workshopLevel >= HideoutProgression.MAX_LEVEL;
        c.right(badge, CONTENT_RIGHT, y + 1, 0.88F, maxed ? DONE_GREEN : ACCENT);
    }

    private void drawStorageCard(GuiGraphics g, Rect card, HideoutProgression.StorageRecipe recipe, int workshopLevel) {
        boolean unlocked = workshopLevel >= recipe.requiredWorkshopLevel();
        boolean affordable = state.roubles() >= recipe.roubles();
        boolean allMats = true;
        for (var req : recipe.items()) {
            if (backpackCount(state, req.itemId()) < req.count()) {
                allMats = false;
                break;
            }
        }
        boolean canCraft = unlocked && affordable && allMats && !waiting;
        boolean confirming = confirmation.equals("storage:" + recipe.id());
        float hov = c.hover(card, canCraft);

        int fill = confirming ? CARD_FILL_CONFIRM : UiAnim.lerpArgb(CARD_FILL, CARD_FILL_HOVER, hov);
        int border = confirming ? ACCENT : UiAnim.lerpArgb(QUIET_BORDER, 0x90FFAF32, hov);
        c.box(card, fill, 0, 5);
        c.outline(card, border, confirming ? 1.1F : UiAnim.lerp(0.7F, 0.85F, hov), 5);

        // Unobstructed floating 3D storage preview left + capacity readout underneath.
        Rect previewBox = new Rect(card.x() + 14, card.y() + 14, 124, 142);
        ItemStack outputStack = resolveStack(recipe.blockId());
        if (!outputStack.isEmpty()) {
            GlassItemIcons.renderModel(g, c.font, outputStack, previewBox.centerX(), previewBox.centerY() - 10, 94, 94, 0.92F);
            if (c.over(previewBox)) hover = outputStack;
        }
        String capText = WorkshopCanvas.tr("g2.hover.storage_cells", recipe.capacity());
        c.center(capText, previewBox.centerX(), previewBox.bottom() - 18, 0.86F, ACCENT);

        // Right title, price and filter description.
        int rx = previewBox.right() + 16;
        int rr = card.right() - 14;
        String name = outputStack.isEmpty() ? recipe.id() : outputStack.getHoverName().getString();
        String priceText = money(recipe.roubles());
        float priceW = boldRight(c, priceText, rr, card.y() + 15, 1.04F, affordable ? ACCENT : ERROR);
        boldTextFit(c, name, rx, card.y() + 14, 1.12F, (int) Math.floor(rr - rx - priceW - 10), TEXT);

        String filterDesc = WorkshopCanvas.tr("g2.hideout.storage_desc_" + recipe.id());
        c.textFit(filterDesc, rx, card.y() + 38, 0.84F, rr - rx, MUTED);

        // Spacious 2x2 material chips.
        int matY = card.y() + 62;
        int matGapX = 8;
        int matGapY = 8;
        int matW = (rr - rx - matGapX) / 2;
        int matH = 44;
        for (int i = 0; i < recipe.items().size(); i++) {
            var req = recipe.items().get(i);
            int mc = i % 2;
            int mr = i / 2;
            Rect cell = new Rect(rx + mc * (matW + matGapX), matY + mr * (matH + matGapY), matW, matH);
            int have = backpackCount(state, req.itemId());
            ItemStack h = drawIngredientCell(c, g, cell, req.itemId(), have, req.count());
            if (!h.isEmpty()) hover = h;
        }

        // Bottom craft button.
        int btnX = card.x() + 14;
        int btnW = card.width() - 28;
        int btnY = card.bottom() - 50;
        int btnH = 36;
        if (confirming) {
            int cancelW = 128;
            int gap = 10;
            c.button(new Rect(btnX, btnY, cancelW, btnH), WorkshopCanvas.tr("g2.common.cancel"), !waiting, () -> confirmation = "");
            grainPrimaryButton(c, g, new Rect(btnX + cancelW + gap, btnY, btnW - cancelW - gap, btnH),
                    WorkshopCanvas.tr("g2.hideout.confirm_craft", money(recipe.roubles())),
                    canCraft, () -> request("craft_storage", recipe.id()));
        } else {
            String label;
            if (!unlocked) {
                label = WorkshopCanvas.tr("g2.hideout.requires_workshop_level",
                        HideoutProgression.roman(recipe.requiredWorkshopLevel()));
            } else if (!allMats) {
                label = WorkshopCanvas.tr("g2.hideout.missing_resources");
            } else if (!affordable) {
                label = WorkshopCanvas.tr("g2.hideout.not_enough", money(recipe.roubles() - state.roubles()));
            } else {
                label = WorkshopCanvas.tr("g2.hideout.craft_storage");
            }
            grainPrimaryButton(c, g, new Rect(btnX, btnY, btnW, btnH), label, canCraft,
                    () -> confirmation = "storage:" + recipe.id());
        }
    }

    private void request(String action, String argument) {
        if (waiting) return;
        waiting = true;
        feedback = "";
        ModNetworking.sendToServer(new HideoutActionPacket(state.session(), state.revision(), action, argument, List.of()));
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        return c.click(x, y, button) || super.mouseClicked(x, y, button);
    }

    @Override public void removed() {
        if (!transition) HideoutClient.closed(state.session());
        if (!transition && minecraft != null && minecraft.getConnection() != null) {
            ModNetworking.sendToServer(new HideoutActionPacket(state.session(), state.revision(), "close", "", List.of()));
        }
        super.removed();
    }
}
