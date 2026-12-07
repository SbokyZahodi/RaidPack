package com.example.examplemod.hideout.client;

import com.example.examplemod.client.FieldInventoryTheme;
import com.example.examplemod.client.GlassItemIcons;
import com.example.examplemod.client.PdaGlyphs;
import com.example.examplemod.hideout.HideoutActionPacket;
import com.example.examplemod.hideout.HideoutRules;
import com.example.examplemod.hideout.HideoutSnapshotPacket;
import com.example.examplemod.hideout.client.WorkshopLayout.Rect;
import com.example.examplemod.network.ModNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.UUID;

import static com.example.examplemod.hideout.client.WorkshopCanvas.*;

/** Matte Modern UI planning board for the remaining hideout stations: record player and workshop. */
public final class HideoutScreen extends Screen {
    private static final int CARD_Y = 96;
    private static final int CARD_W = 594;
    private static final int CARD_H = 520;
    private static final int CARD_GAP = 20;

    private final WorkshopCanvas c = new WorkshopCanvas();
    private HideoutSnapshotPacket state;
    private String confirmation = "", feedback = "";
    private boolean waiting, transition;

    public HideoutScreen(HideoutSnapshotPacket packet) {
        super(Component.literal("Обустройство убежища"));
        accept(packet);
    }

    public UUID session() { return state.session(); }

    public void transition() { transition = true; }

    public void accept(HideoutSnapshotPacket packet) {
        if (state != null && state.revision() != packet.revision()) {
            confirmation = "";
            waiting = false;
            feedback = "";
        }
        state = packet;
        if (!packet.message().isBlank()) {
            feedback = packet.message();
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
        c.begin(g, width, height, mouseX, mouseY);
        try {
            FieldInventoryTheme.panel(g, c.ui, 20, 20, 1260, 700);
            drawHeader();
            c.line(36, 80, 1244, 80, SEPARATOR);

            int ownedCount = 0;
            for (int i = 0; i < HideoutRules.UPGRADES.size(); i++) {
                String id = HideoutRules.UPGRADES.get(i);
                if (state.details().getBoolean(id)) ownedCount++;
                Rect card = new Rect(36 + i * (CARD_W + CARD_GAP), CARD_Y, CARD_W, CARD_H);
                drawCard(g, card, id);
            }

            c.line(36, WorkshopLayout.FOOTER.y(), 1244, WorkshopLayout.FOOTER.y(), SEPARATOR);
            c.closeControl(this::onClose);
            if (!feedback.isBlank()) {
                c.textFit(feedback, 190, 659, 1.04F, 820, ERROR);
            }
            c.right("Установлено: " + ownedCount + " из " + HideoutRules.UPGRADES.size(), 1240, 659, 1.02F, MUTED);
        } finally {
            c.end();
        }
    }

    private void drawHeader() {
        PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.FURNITURE, 38, 41, 18, ACCENT);
        c.text("ОБУСТРОЙСТВО УБЕЖИЩА", 66, 42, 1.48F, TEXT);
        String moneyText = WorkshopCanvas.money(state.roubles());
        c.right(moneyText, 1240, 42, 1.38F, TEXT);
        c.right("БАЛАНС", 1240 - c.measure(moneyText, 1.38F) - 12, 46, 0.94F, MUTED);
    }

    private void drawCard(GuiGraphics g, Rect card, String id) {
        boolean owned = state.details().getBoolean(id);
        String error = state.details().getString(id + "Error");
        int price = HideoutRules.price(id);
        boolean affordable = state.roubles() >= price;
        boolean canBuy = !owned && error.isBlank() && affordable && !waiting;
        boolean confirming = !owned && confirmation.equals(id);
        boolean hovered = canBuy && c.over(card);

        int border = confirming ? ACCENT : hovered ? ACCENT_SOFT : owned ? 0x558C774E : SUBPANEL_EDGE;
        c.box(card, SUBPANEL, border, 5);

        Rect showcase = new Rect(card.x() + 16, card.y() + 16, card.width() - 32, 204);
        c.box(showcase, 0x36080C0E, 0x3A596469, 4);

        Rect floorPill = new Rect(card.x() + 28, card.y() + 28, 114, 22);
        c.box(floorPill, 0x7012181B, 0x45596469, 3);
        c.center("ПЕРВЫЙ ЭТАЖ", floorPill.centerX(), floorPill.y() + 7, 0.82F, MUTED);

        if (owned) {
            Rect ownedPill = new Rect(showcase.right() - 134, card.y() + 28, 122, 22);
            c.box(ownedPill, ACCENT_FILL, 0x708C774E, 3);
            PdaGlyphs.draw(c.ui, PdaGlyphs.Icon.CHECK, ownedPill.x() + 9, ownedPill.y() + 5, 11, ACCENT);
            c.text("УСТАНОВЛЕНО", ownedPill.x() + 25, ownedPill.y() + 7, 0.82F, ACCENT);
        }

        var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("zcraft_decorations", equipmentId(id)));
        if (item != null) {
            GlassItemIcons.renderModel(g, c.font, new ItemStack(item), card.centerX(), showcase.y() + 108, 250, 152);
        }

        c.text(HideoutRules.title(id), card.x() + 20, card.y() + 234, 1.68F, TEXT);

        List<String> features = features(id);
        for (int row = 0; row < features.size(); row++) {
            int lineY = card.y() + 270 + row * 27;
            g.fill(card.x() + 22, lineY + 5, card.x() + 26, lineY + 9, owned ? ACCENT_SOFT : MUTED);
            c.textFit(features.get(row), card.x() + 36, lineY, 0.98F, card.width() - 56, MUTED);
        }

        drawStatusStrip(card, id, owned, error, price, affordable);

        if (owned) {
            c.button(new Rect(card.x() + 16, card.y() + 460, card.width() - 32, 42),
                    "Установлено", false, () -> { });
            return;
        }

        c.text("СТОИМОСТЬ", card.x() + 20, card.y() + 429, 0.88F, MUTED);
        c.right(WorkshopCanvas.money(price), card.right() - 20, card.y() + 424, 1.42F,
                affordable ? ACCENT : ERROR);

        if (confirming) {
            Rect cancel = new Rect(card.x() + 16, card.y() + 460, 148, 42);
            Rect confirm = new Rect(card.x() + 174, card.y() + 460, card.width() - 190, 42);
            c.button(cancel, "Отмена", !waiting, () -> confirmation = "");
            c.primaryButton(confirm, waiting ? "Установка…" : "Подтвердить покупку", canBuy, () -> request("buy", id));
        } else {
            Rect action = new Rect(card.x() + 16, card.y() + 460, card.width() - 32, 42);
            String label = waiting ? "Установка…"
                    : !error.isBlank() ? "Освободите место"
                    : !affordable ? "Недостаточно рублей"
                    : "Заказать улучшение";
            c.primaryButton(action, label, canBuy, () -> confirmation = id);
        }
    }

    private void drawStatusStrip(Rect card, String id, boolean owned, String error, int price, boolean affordable) {
        Rect box = new Rect(card.x() + 16, card.y() + 364, card.width() - 32, 46);
        PdaGlyphs.Icon icon;
        String text;
        int textColor;
        int borderColor;

        if (owned) {
            if (id.equals("radio")) {
                icon = PdaGlyphs.Icon.RADIO;
                text = state.details().getBoolean("RadioPlaying")
                        ? "Музыка играет · ПКМ — следующий трек, Shift+ПКМ — выключить"
                        : "Радио выключено · ПКМ — включить";
                textColor = ACCENT;
                borderColor = 0x558C774E;
            } else {
                icon = PdaGlyphs.Icon.TOOL;
                text = "Верстак готов — нажмите ПКМ по верстаку в убежище";
                textColor = TEXT;
                borderColor = SUBPANEL_EDGE;
            }
        } else if (!error.isBlank()) {
            icon = PdaGlyphs.Icon.INFO;
            text = error;
            textColor = ERROR;
            borderColor = 0x66D87868;
        } else if (!affordable) {
            icon = PdaGlyphs.Icon.COIN;
            text = "Недостаточно средств · не хватает " + WorkshopCanvas.money(price - state.roubles());
            textColor = ERROR;
            borderColor = 0x66D87868;
        } else {
            icon = PdaGlyphs.Icon.CHECK;
            text = "Место свободно и готово к установке";
            textColor = TEXT;
            borderColor = 0x558C774E;
        }

        c.box(box, 0x28101619, borderColor, 4);
        PdaGlyphs.draw(c.ui, icon, box.x() + 14, box.y() + 15, 15,
                textColor == TEXT ? ACCENT : textColor);
        List<String> lines = c.wrap(text, 0.94F, box.width() - 52);
        if (lines.size() <= 1) {
            c.textFit(text, box.x() + 38, box.y() + 16, 0.94F, box.width() - 52, textColor);
        } else {
            c.textFit(lines.get(0), box.x() + 38, box.y() + 8, 0.92F, box.width() - 52, textColor);
            c.textFit(lines.get(1), box.x() + 38, box.y() + 24, 0.92F, box.width() - 52, textColor);
        }
    }

    private static String equipmentId(String id) {
        return id.equals("radio") ? "sfz_laoshishouyinji" : "gong_zuo_tai_3";
    }

    private static List<String> features(String id) {
        if (id.equals("radio")) {
            return List.of(
                    "Музыка на базе — приятный фон для передышки",
                    "Плейлист из трёх треков играет по кругу",
                    "ПКМ по приёмнику — следующий трек, Shift+ПКМ — выключить");
        }
        return List.of(
                "Модернизация костюмов по веткам защиты и ремонт брони",
                "Покупка, снятие и установка оружейных обвесов TaCZ",
                "Работа с надетым и переносимым снаряжением на верстаке");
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
