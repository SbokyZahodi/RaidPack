package com.example.examplemod.hideout.client;

import com.example.examplemod.client.GlassHoverCard;
import com.example.examplemod.client.GlassItemIcons;
import com.example.examplemod.client.GlassTheme;
import com.example.examplemod.content.HideoutFoodContent;
import com.example.examplemod.hideout.*;
import com.example.examplemod.network.ModNetworking;
import com.mojang.math.Axis;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Three object-bound Modern UI views: outfitting, prepared meals and shipment checkout. */
public final class HideoutScreen extends Screen {
    private static final int GRID_X = 46, GRID_Y = 152, GRID_W = 554;
    private static final int CARD_W = 271, CARD_H = 98, CARD_PITCH = 106, VISIBLE_ROWS = 3;
    private static final int GRID_BOTTOM = GRID_Y + CARD_PITCH * (VISIBLE_ROWS - 1) + CARD_H;
    private static final int SURFACE = 0xDA212A2C, BORDER = 0x70414B4D;
    private static final int HOVER = 0xE82C3536, SELECTED = 0xDE352B19;
    private static final ResourceLocation KITCHEN_ART = new ResourceLocation("examplemod", "textures/gui/hideout/kitchen.png");
    private static final ResourceLocation LAPTOP_ART = new ResourceLocation("examplemod", "textures/gui/hideout/laptop.png");
    private HideoutSnapshotPacket state;
    private List<HideoutSnapshotPacket.Offer> catalog = List.of();
    private final List<String> cart = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private record Hit(int x, int y, int w, int h, Runnable action) { }
    private EditBox search;
    private String filter = "", confirmation = "", feedback = "";
    private boolean waiting;
    private int scroll;
    private float scale, ox, oy;
    private double mx, my;
    private ItemStack hover = ItemStack.EMPTY;
    public HideoutScreen(HideoutSnapshotPacket packet) {
        super(Component.literal("Убежище")); accept(packet);
    }
    public UUID session() { return state.session(); }
    public void accept(HideoutSnapshotPacket packet) {
        state = packet;
        hits.clear();
        if (packet.includeCatalog()) catalog = packet.catalog();
        if (!packet.message().isBlank()) { feedback = packet.message(); waiting = false; confirmation = ""; }
        if (!packet.order().isEmpty()) cart.clear();
    }
    @Override protected void init() {
        scale = Math.min(width / 960F, height / 540F);
        ox = (width - 960 * scale) / 2; oy = (height - 540 * scale) / 2;
        if (state.kind().equals("laptop")) {
            String value = search == null ? "" : search.getValue();
            search = new EditBox(font, 72, 124, 516, 14, Component.literal("Поиск снаряжения"));
            search.setBordered(false); search.setTextColor(GlassTheme.TEXT); search.setMaxLength(64);
            search.setHint(Component.literal("Поиск снаряжения…")); search.setValue(value);
            search.setResponder(ignored -> { scroll = 0; hits.clear(); });
            addWidget(search);
        }
    }
    @Override public void tick() {
        if (search != null) search.tick();
        if (minecraft.player == null || !minecraft.player.isAlive() || minecraft.player.distanceToSqr(state.pos().getX() + .5,
                state.pos().getY() + .5, state.pos().getZ() + .5) > 36) onClose();
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        mx = (mouseX - ox) / scale; my = (mouseY - oy) / scale;
        hits.clear(); hover = ItemStack.EMPTY;
        GlassTheme.drawBackdrop(g, width, height);
        g.pose().pushPose(); g.pose().translate(ox, oy, 0); g.pose().scale(scale, scale, 1);
        try {
            ExtendedGuiGraphics ui = new ExtendedGuiGraphics(g);
            panel(g, ui, 28, 28, 904, 484);
            text(g, switch(state.kind()) { case "kitchen" -> "КУХНЯ"; case "laptop" -> "ЗАКАЗ СНАРЯЖЕНИЯ";
                default -> "ОБУСТРОЙСТВО УБЕЖИЩА"; }, 46, 47, GlassTheme.TEXT, 1.25F);
            right(g, "Баланс", 912, 42, GlassTheme.MUTED, .75F);
            right(g, money(state.roubles()), 912, 56, GlassTheme.ACCENT, 1.15F);
            switch (state.kind()) {
                case "kitchen" -> kitchen(g, ui);
                case "laptop" -> laptop(g, ui, partialTick);
                default -> board(g, ui);
            }
            wrap(g, feedback, 46, 479, 758, GlassTheme.MUTED, .8F, 2);
            closeButton(g, ui);
            if (!hover.isEmpty()) GlassHoverCard.draw(g, ui, font, GlassHoverCard.ofItem(hover), mx, my,
                    30, 30, 930, 506, GlassTheme.ACCENT, GlassTheme.ACCENT_SOFT);
        } finally { g.pose().popPose(); }
    }
    private void board(GuiGraphics g, ExtendedGuiGraphics ui) {
        upgrade(g, ui, 46, "kitchen", "Кухня", KITCHEN_ART,
                "Еда с усилением на 1–2 часа.\nОдна готовая порция. Следующая — через час игры.",
                HideoutRules.KITCHEN_PRICE, state.kitchen(), state.kitchenError());
        upgrade(g, ui, 488, "laptop", "Ноутбук", LAPTOP_ART,
                "Оружие и броня: мастер и легенда.\nДо 2 экземпляров за заказ · Цена ×2.\nПолучение: грузовой схрон на Агропроме.",
                HideoutRules.LAPTOP_PRICE, state.laptop(), state.laptopError());
    }
    private void upgrade(GuiGraphics g, ExtendedGuiGraphics ui, int x, String id, String title,
                         ResourceLocation art, String description,
                         int price, boolean owned, String error) {
        panel(g, ui, x, 78, 424, 388);
        // Art contains no baked-in UI; every label and state below remains live.
        g.blit(art, x + 3, 81, 418, 178, 0, 0, 235, 100, 235, 100);
        text(g, title, x + 16, 270, GlassTheme.TEXT, 1.6F);
        text(g, "Первый этаж", x + 16, 293, GlassTheme.MUTED, .85F);
        wrap(g, description, x + 16, 316, 392, GlassTheme.MUTED, .9F, 3);
        String reason = owned ? "Установлено" : !error.isBlank() ? error
                : state.roubles() < price ? "Недостаточно рублей" : "Место подготовлено";
        if (owned || error.isBlank() && state.roubles() >= price) {
            int chipWidth = Math.min(392, (int)(font.width(reason) * .85F) + 20);
            GlassTheme.drawGlassBody(ui, g, x + 16, 360, x + 16 + chipWidth, 381, 4,
                    owned ? SELECTED : 0xC4182023, owned ? GlassTheme.ACCENT_SOFT : BORDER);
            text(g, reason, x + 26, 367, owned ? GlassTheme.ACCENT : GlassTheme.MUTED, .85F);
        } else {
            wrap(g, reason, x + 16, 358, 392, GlassTheme.DANGER, .8F, 3);
        }
        if (owned) text(g, "Стоимость установки", x + 16, 392, GlassTheme.MUTED, .75F);
        text(g, money(price), x + 16, 405, GlassTheme.ACCENT, 1.3F);
        button(g, ui, x + 16, 434, 392, 24,
                owned ? "Установлено" : waiting && confirmation.equals(id) ? "Установка…"
                        : confirmation.equals(id) ? "Подтвердить покупку" : "Заказать улучшение",
                !owned && error.isBlank() && state.roubles() >= price && !waiting, () -> {
                    if (!confirmation.equals(id)) confirmation = id; else request("buy", id);
                });
    }
    private void kitchen(GuiGraphics g, ExtendedGuiGraphics ui) {
        String ready = state.kitchenRemaining() <= 0 ? "Порция готова — выберите блюдо"
                : "Следующая порция через " + duration(state.kitchenRemaining());
        text(g, ready, 46, 83, GlassTheme.MUTED, .95F);
        meal(g, ui, 46, "trail", new ItemStack(HideoutFoodContent.TRAIL.get()), "Походный завтрак",
                "+10% к скорости передвижения", "60 минут");
        meal(g, ui, 488, "hearty", new ItemStack(HideoutFoodContent.HEARTY.get()), "Сытное рагу",
                "−10% получаемого урона", "120 минут");
    }
    private void meal(GuiGraphics g, ExtendedGuiGraphics ui, int x, String id, ItemStack icon,
                      String title, String effect, String time) {
        panel(g, ui, x, 112, 424, 336);
        GlassItemIcons.renderModel(g, font, icon, x + 212, 188, 104, 100);
        text(g, title, x + 20, 258, GlassTheme.TEXT, 1.25F);
        text(g, effect, x + 20, 294, GlassTheme.ACCENT, 1F);
        text(g, time + " · заменяет другое блюдо", x + 20, 322, GlassTheme.MUTED, .85F);
        button(g, ui, x + 20, 398, 384, 30, "Забрать порцию", state.kitchenRemaining() <= 0 && !waiting,
                () -> request("meal", id));
        if (inside(x + 160, 135, 104, 100)) hover = icon;
    }
    private List<HideoutSnapshotPacket.Offer> visible() {
        String query = search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
        return catalog.stream().filter(o -> filter.isBlank() || o.category().equals(filter))
                .filter(o -> query.isBlank() || o.stack().getHoverName().getString().toLowerCase(Locale.ROOT).contains(query)).toList();
    }
    private void laptop(GuiGraphics g, ExtendedGuiGraphics ui, float partialTick) {
        String[] ids = {"", "WEAPONS", "ARMOR"};
        String[] labels = {"Всё", "Оружие", "Броня"};
        for (int i = 0; i < ids.length; i++) {
            final String id = ids[i];
            control(g, ui, GRID_X + i * 188, 80, 178, 26, labels[i], true, false, filter.equals(id),
                    () -> { filter = id; scroll = 0; });
        }
        panel(g, ui, 46, 116, GRID_W, 26);
        ui.setColor(GlassTheme.MUTED);
        ui.setStrokeWidth(1.2F);
        ui.strokeCircle(58, 127, 4);
        ui.pose().pushPose();
        ui.pose().translate(61, 130, 0);
        ui.pose().mulPose(Axis.ZP.rotationDegrees(45));
        ui.fillRoundRect(0, -.6F, 6, .6F, .6F);
        ui.pose().popPose();
        ui.setStrokeWidth(1F);
        if (search != null) search.render(g, (int)mx, (int)my, partialTick);
        List<HideoutSnapshotPacket.Offer> list = visible();
        scroll = Math.max(0, Math.min(scroll, maxScroll(list.size())));
        designScissor(g, GRID_X - 1, GRID_Y - 1, GRID_X + GRID_W + 1, GRID_BOTTOM + 1);
        try {
            for (int slot = 0; slot < VISIBLE_ROWS * 2; slot++) {
                int index = scroll * 2 + slot;
                if (index >= list.size()) break;
                offerCard(g, ui, list.get(index), GRID_X + slot % 2 * (CARD_W + 12),
                        GRID_Y + slot / 2 * CARD_PITCH);
            }
        } finally {
            g.disableScissor();
        }
        if (list.isEmpty()) text(g, "Ничего не найдено", 62, 174, GlassTheme.MUTED, 1);
        if (maxScroll(list.size()) > 0) {
            int height = GRID_BOTTOM - GRID_Y;
            int thumb = Math.max(24, height * VISIBLE_ROWS / ((list.size() + 1) / 2));
            int top = GRID_Y + (height - thumb) * scroll / maxScroll(list.size());
            ui.setColor(0x6610171A); ui.fillRoundRect(609, GRID_Y, 612, GRID_BOTTOM, 1);
            ui.setColor(GlassTheme.ACCENT_SOFT); ui.fillRoundRect(609, top, 612, top + thumb, 1);
        }
        checkout(g, ui);
    }
    private void offerCard(GuiGraphics g, ExtendedGuiGraphics ui, HideoutSnapshotPacket.Offer offer, int x, int y) {
        int count = (int)cart.stream().filter(offer.id()::equals).count();
        boolean enabled = canAdd();
        boolean hovered = inside(x, y, CARD_W, CARD_H);
        GlassTheme.drawGlassBody(ui, g, x, y, x + CARD_W, y + CARD_H, 4,
                hovered && enabled ? HOVER : SURFACE, count > 0 || hovered && enabled ? GlassTheme.ACCENT : BORDER);
        boolean armor = offer.category().equals("ARMOR");
        int detailsX = armor ? x + 108 : x + 12;
        wrap(g, offer.stack().getHoverName().getString(), detailsX, y + 9,
                x + CARD_W - 12 - detailsX, GlassTheme.TEXT, .95F, 2);
        if (armor) {
            // A full-height icon gets its own column beside the name and price.
            GlassItemIcons.renderScaled(g, font, offer.stack(), x + 54, y + CARD_H / 2, 4.5F);
        } else {
            GlassItemIcons.renderModel(g, font, offer.stack(), x + CARD_W / 2, y + 55, CARD_W - 64, 42);
        }
        text(g, money(offer.price()), detailsX, y + (armor ? 57 : 81), GlassTheme.ACCENT, 1.05F);
        String quantity = count > 0 ? count + " в заказе"
                : offer.stack().getCount() > 1 ? "Пачка: " + offer.stack().getCount() + " шт." : "";
        if (!quantity.isEmpty()) right(g, quantity, x + CARD_W - 42, y + 82,
                count > 0 ? GlassTheme.ACCENT : GlassTheme.MUTED, .7F);
        control(g, ui, x + CARD_W - 34, y + 72, 23, 20, enabled ? "+" : count > 0 ? "✓" : "+",
                enabled, false, count > 0, () -> addOffer(offer.id()));
        // The whole card is actionable, including adding a second copy of the same item.
        if (enabled) hits.add(new Hit(x, y, CARD_W, CARD_H, () -> addOffer(offer.id())));
        if (hovered) hover = offer.stack();
    }
    private void checkout(GuiGraphics g, ExtendedGuiGraphics ui) {
        panel(g, ui, 632, 80, 280, 382);
        boolean pending = !state.order().isEmpty();
        text(g, pending ? "ОЖИДАЕТ ПОЛУЧЕНИЯ" : "ВАШ ЗАКАЗ", 648, 95,
                pending ? GlassTheme.ACCENT : GlassTheme.TEXT, 1.05F);
        if (!pending) right(g, cart.size() + " / 2", 896, 95, GlassTheme.ACCENT, 1.05F);
        long total = 0;
        if (pending) {
            for (int i = 0; i < state.order().size(); i++) cartRow(g, ui, state.order().get(i), i, null, null);
            wrap(g, "Изъятые вещи считаются полученными.\nНовый заказ доступен после получения груза.",
                    648, 266, 248, GlassTheme.MUTED, .85F, 4);
        } else {
            for (int i = 0; i < cart.size(); i++) {
                String id = cart.get(i); var offer = catalog.stream().filter(o -> o.id().equals(id)).findFirst().orElse(null);
                if (offer == null) continue;
                total += offer.price(); final int index = i;
                cartRow(g, ui, offer.stack(), i, offer.price(), () -> {
                    if (!waiting && index < cart.size()) { cart.remove(index); confirmation = ""; }
                });
            }
            if (cart.isEmpty()) {
                text(g, "Выберите снаряжение в каталоге", 648, 140, GlassTheme.MUTED, .85F);
            }
            text(g, "Лимит: 2 экземпляра", 648, 266, GlassTheme.MUTED, .85F);
        }
        text(g, "Получение", 648, 316, GlassTheme.MUTED, .75F);
        text(g, "Грузовой схрон · Агропром", 648, 331, GlassTheme.TEXT, .95F);
        if (!pending) {
            text(g, "Цены включают наценку ×2", 648, 355, GlassTheme.MUTED, .8F);
            text(g, "Итого", 648, 383, GlassTheme.TEXT, 1F);
            right(g, money(total), 896, 380, GlassTheme.ACCENT, 1.35F);
            text(g, total > state.roubles() ? "Не хватает" : "После покупки", 648, 405,
                    total > state.roubles() ? GlassTheme.DANGER : GlassTheme.MUTED, .8F);
            right(g, money(Math.abs((long)state.roubles() - total)), 896, 405,
                    total > state.roubles() ? GlassTheme.DANGER : GlassTheme.MUTED, .85F);
            button(g, ui, 648, 428, 248, 26, waiting ? "Оформление…"
                            : confirmation.equals("order") ? "Подтвердить оплату" : "Оформить заказ",
                    !cart.isEmpty() && total <= state.roubles() && !waiting, () -> {
                        if (!confirmation.equals("order")) confirmation = "order"; else request("order", "");
                    });
        } else {
            button(g, ui, 648, 428, 248, 26, "Заказ оплачен", false, () -> { });
        }
    }
    private void cartRow(GuiGraphics g, ExtendedGuiGraphics ui, ItemStack stack, int index, Integer price, Runnable remove) {
        int y = 122 + index * 67;
        GlassTheme.drawGlassBody(ui, g, 640, y, 904, y + 59, 4, SURFACE, BORDER);
        if (stack.getItem() instanceof net.minecraft.world.item.ArmorItem) {
            GlassItemIcons.renderScaled(g, font, stack, 666, y + 29, 3F);
        } else {
            GlassItemIcons.renderModel(g, font, stack, 666, y + 29, 42, 39);
        }
        wrap(g, stack.getHoverName().getString(), 696, y + 9, 174, GlassTheme.TEXT, .9F, 2);
        text(g, stack.getCount() + " шт.", 696, y + 43, GlassTheme.MUTED, .75F);
        if (price != null) right(g, money(price), 870, y + 42, GlassTheme.ACCENT, .85F);
        if (remove != null) control(g, ui, 878, y + 18, 18, 20, "×", !waiting, false, false, remove);
        if (inside(640,y,264,59)) hover = stack;
    }
    private boolean canAdd() {
        return state.order().isEmpty() && cart.size() < 2 && !waiting;
    }
    private void addOffer(String id) {
        if (canAdd()) { cart.add(id); confirmation = ""; }
    }
    private static int maxScroll(int count) {
        return Math.max(0, (count + 1) / 2 - VISIBLE_ROWS);
    }
    private void designScissor(GuiGraphics g, int left, int top, int right, int bottom) {
        g.enableScissor(Math.round(ox + left * scale), Math.round(oy + top * scale),
                Math.round(ox + right * scale), Math.round(oy + bottom * scale));
    }
    private void request(String action, String argument) {
        if (waiting) return;
        waiting = true; feedback = "";
        ModNetworking.sendToServer(new HideoutActionPacket(state.session(), state.revision(), action, argument, List.copyOf(cart)));
    }
    private void button(GuiGraphics g, ExtendedGuiGraphics ui, int x, int y, int w, int h,
                        String label, boolean enabled, Runnable action) {
        control(g, ui, x, y, w, h, label, enabled, true, false, action);
    }
    private void control(GuiGraphics g, ExtendedGuiGraphics ui, int x, int y, int w, int h,
                         String label, boolean enabled, boolean primary, boolean selected, Runnable action) {
        boolean hovered = enabled && inside(x, y, w, h);
        int body = !enabled ? 0x6610171A : hovered ? HOVER : primary || selected ? SELECTED : 0xC4182023;
        int border = !enabled ? BORDER : selected || primary || hovered ? GlassTheme.ACCENT_SOFT : BORDER;
        if (hovered || selected) border = GlassTheme.ACCENT;
        GlassTheme.drawGlassBody(ui, g, x, y, x + w, y + h, 4, body, border);
        float size = Math.min(label.length() == 1 ? 1.25F : .95F, (w - 10F) / Math.max(1, font.width(label)));
        text(g,label,x+(w-font.width(label)*size)/2F,y+(h-9*size)/2F,
                selected ? GlassTheme.ACCENT : enabled ? GlassTheme.TEXT : GlassTheme.DIM,size);
        if (enabled) hits.add(new Hit(x,y,w,h,action));
    }
    private void closeButton(GuiGraphics g, ExtendedGuiGraphics ui) {
        boolean hovered = inside(810, 478, 102, 22);
        GlassTheme.drawGlassBody(ui, g, 810, 478, 912, 500, 4,
                hovered ? HOVER : 0xC4182023, hovered ? GlassTheme.ACCENT_SOFT : BORDER);
        GlassTheme.drawGlassBody(ui, g, 817, 482, 839, 496, 2, 0xC4182023, GlassTheme.ACCENT_SOFT);
        text(g, "Esc", 821, 485, GlassTheme.ACCENT, .75F);
        text(g, "Закрыть", 846, 485, GlassTheme.MUTED, .85F);
        hits.add(new Hit(810, 478, 102, 22, this::onClose));
    }
    private void panel(GuiGraphics g, ExtendedGuiGraphics ui, int x,int y,int w,int h) {
        GlassTheme.drawGlassBody(ui,g,x,y,x+w,y+h,6,0xD9101518,0x99626A6C);
    }
    private void text(GuiGraphics g, String text, float x, float y, int color, float size) {
        g.pose().pushPose(); g.pose().translate(x,y,0); g.pose().scale(size,size,1);
        g.drawString(font,text,0,0,color,false); g.pose().popPose();
    }
    private void right(GuiGraphics g,String value,float x,float y,int color,float size) { text(g,value,x-font.width(value)*size,y,color,size); }
    private void wrap(GuiGraphics g, String value,int x,int y,int width,int color) {
        wrap(g, value, x, y, width, color, .9F, Integer.MAX_VALUE);
    }
    private void wrap(GuiGraphics g, String value, int x, int y, int width, int color, float size, int maxLines) {
        var lines = font.split(Component.literal(value), Math.max(1, (int)(width / size) - font.width("…")));
        for (int row = 0; row < Math.min(lines.size(), maxLines); row++) {
            var line = lines.get(row);
            g.pose().pushPose();
            g.pose().translate(x, y + row * (Math.ceil(9 * size) + 3), 0);
            g.pose().scale(size, size, 1);
            g.drawString(font, line, 0, 0, color, false);
            if (row == maxLines - 1 && lines.size() > maxLines)
                g.drawString(font, "…", font.width(line), 0, color, false);
            g.pose().popPose();
        }
    }
    private boolean inside(int x,int y,int w,int h) { return mx>=x && mx<x+w && my>=y && my<y+h; }
    private static String money(long value) { return String.format(Locale.ROOT,"%,d",value).replace(',',' ') + " ₽"; }
    private static String duration(long ticks) { long s = (ticks+19)/20; return String.format(Locale.ROOT,"%02d:%02d",s/60,s%60); }
    @Override public boolean mouseClicked(double x,double y,int button) {
        mx=(x-ox)/scale;my=(y-oy)/scale;
        if (button != 0) return false;
        if (search != null) { boolean focused = search.mouseClicked(mx,my,button); search.setFocused(focused); if(focused){setFocused(search);return true;} }
        for (Hit hit : List.copyOf(hits)) if (inside(hit.x,hit.y,hit.w,hit.h)) {
            hit.action.run(); hits.clear(); return true;
        }
        return false;
    }
    @Override public boolean mouseScrolled(double x,double y,double delta) {
        if (!state.kind().equals("laptop")) return false;
        mx = (x - ox) / scale; my = (y - oy) / scale;
        if (!inside(GRID_X, GRID_Y, GRID_W + 14, GRID_BOTTOM - GRID_Y)) return false;
        scroll = Math.max(0,Math.min(maxScroll(visible().size()),scroll-(int)Math.signum(delta)));
        hits.clear();
        return true;
    }
    @Override public void onClose() {
        super.onClose();
    }
    @Override public void removed() {
        if (minecraft != null && minecraft.getConnection() != null)
            ModNetworking.sendToServer(new HideoutActionPacket(state.session(),state.revision(),"close","",List.of()));
        super.removed();
    }
}
