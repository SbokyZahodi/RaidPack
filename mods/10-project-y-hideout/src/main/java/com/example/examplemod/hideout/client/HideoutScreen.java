package com.example.examplemod.hideout.client;

import com.example.examplemod.armor.ArmorModifications;
import com.example.examplemod.client.ArmorModuleGlyphs;
import com.example.examplemod.client.GlassHoverCard;
import com.example.examplemod.client.GlassItemIcons;
import com.example.examplemod.client.GlassTheme;
import com.example.examplemod.content.HideoutFoodContent;
import com.example.examplemod.content.ModificationKitContent;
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

/** Object-bound Modern UI for outfitting and all five station functions. */
public final class HideoutScreen extends Screen {
    private static final int GRID_X = 46, GRID_Y = 152, GRID_W = 554;
    private static final int CARD_W = 271, CARD_H = 98, CARD_PITCH = 106, VISIBLE_ROWS = 3;
    private static final int GRID_BOTTOM = GRID_Y + CARD_PITCH * (VISIBLE_ROWS - 1) + CARD_H;
    private static final int SUIT_X = 46, SUIT_Y = 102, SUIT_W = 58, SUIT_H = 64;
    private static final int SUIT_PITCH = 64, SUIT_COLUMNS = 5;
    private static final int SUIT_STRIP_W = SUIT_PITCH * (SUIT_COLUMNS - 1) + SUIT_W;
    private static final int WORKSHOP_RIGHT = 382, MODULE_W = 260, MODULE_H = 94;
    private static final int SURFACE = 0xDA212A2C, BORDER = 0x70414B4D;
    private static final int HOVER = 0xE82C3536, SELECTED = 0xDE352B19;
    private HideoutSnapshotPacket state;
    private List<HideoutSnapshotPacket.Offer> catalog = List.of();
    private final List<String> cart = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private record Hit(int x, int y, int w, int h, Runnable action) { }
    private EditBox search;
    private String filter = "", confirmation = "", feedback = "";
    private boolean waiting;
    private int scroll;
    private String upgradeSelection = "kitchen";
    private int suitSelection = HideoutWorkshop.WORN, suitScroll;
    private HideoutFoodContent.Meal mealSelection = HideoutFoodContent.Meal.TRAIL;
    private float scale, ox, oy;
    private double mx, my;
    private ItemStack hover = ItemStack.EMPTY;
    public HideoutScreen(HideoutSnapshotPacket packet) {
        super(Component.literal("Убежище")); accept(packet);
    }
    public UUID session() { return state.session(); }
    public void accept(HideoutSnapshotPacket packet) {
        if (state != null && state.revision() != packet.revision()) {
            confirmation = "";
            waiting = false;
            // A successful action no longer carries a "done" line: clear the
            // previous status so a stale error does not outlive the action.
            feedback = "";
        }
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
                case "laboratory" -> "ЛАБОРАТОРИЯ"; case "workshop" -> "МАСТЕРСКАЯ";
                default -> "ОБУСТРОЙСТВО УБЕЖИЩА"; }, 46, 47, GlassTheme.TEXT, 1.25F);
            right(g, "Баланс", 912, 42, GlassTheme.MUTED, .75F);
            right(g, money(state.roubles()), 912, 56, GlassTheme.ACCENT, 1.15F);
            switch (state.kind()) {
                case "kitchen" -> kitchen(g, ui);
                case "laptop" -> laptop(g, ui, partialTick);
                case "laboratory" -> laboratory(g, ui);
                case "workshop" -> workshop(g, ui);
                default -> board(g, ui);
            }
            String status = feedback.isBlank() && state.kind().equals("workshop")
                    ? "Эффект модификации действует только из слота снаряжения" : feedback;
            wrap(g, status, 46, 479, 748, GlassTheme.MUTED, .8F, 2);
            closeButton(g, ui);
            if (!hover.isEmpty()) {
                GlassHoverCard.draw(g, ui, font, GlassHoverCard.ofItem(hover), mx, my,
                        30, 30, 930, 506, GlassTheme.ACCENT, GlassTheme.ACCENT_SOFT);
            }
        } finally { g.pose().popPose(); }
    }
    private void board(GuiGraphics g, ExtendedGuiGraphics ui) {
        for (int i = 0; i < HideoutRules.UPGRADES.size(); i++) {
            String id = HideoutRules.UPGRADES.get(i); int y = 78 + i * 78;
            boolean selected = upgradeSelection.equals(id), owned = state.details().getBoolean(id);
            GlassTheme.drawGlassBody(ui, g, 46, y, 326, y + 68, 4, selected ? SELECTED : SURFACE,
                    selected ? GlassTheme.ACCENT : BORDER);
            text(g, HideoutRules.title(id), 60, y + 13, selected ? GlassTheme.ACCENT : GlassTheme.TEXT, 1.05F);
            text(g, id.equals("laboratory") ? "Второй этаж" : "Первый этаж", 60, y + 37, GlassTheme.MUTED, .8F);
            right(g, owned ? "Установлено" : money(HideoutRules.price(id)), 312, y + 49,
                    owned ? GlassTheme.ACCENT : GlassTheme.MUTED, .85F);
            if (!waiting) hits.add(new Hit(46, y, 280, 68, () -> { upgradeSelection = id; confirmation = ""; }));
        }
        upgrade(g, ui, upgradeSelection);
    }
    private void upgrade(GuiGraphics g, ExtendedGuiGraphics ui, String id) {
        int x = 346, w = 566, price = HideoutRules.price(id);
        boolean owned = state.details().getBoolean(id);
        String error = state.details().getString(id + "Error");
        String title = HideoutRules.title(id);
        String description = switch (id) {
            case "kitchen" -> "Блюда с усилением на 30 минут.\nОдна порция. Следующая — через час игры.";
            case "laptop" -> "Снаряжение Мастера и Легенды за двойную цену.\nДо двух вещей. Грузовой схрон на Агропроме.";
            case "workshop" -> "Установка найденных наборов на костюм.\nСлучайный модификатор из четырёх. Один на броню.";
            case "radio" -> "Сигнал раз в 30–60 минут игры.\nПолучение наводки — ПКМ по приёмнику.\nТайник 1-го уровня. Агропром.";
            default -> "Учёный производит мутагены из частей мутантов.\nЗащита или скорость до конца одного рейда.";
        };
        panel(g, ui, x, 78, w, 388);
        // The preview is the same ZCraft decoration the station is assembled from,
        // never an illustration: the icon has to match what stands in the world.
        String equipment = switch (id) {
            case "kitchen" -> "sfz_zaotai";
            case "laptop" -> "dian_nao_zhuo";
            case "workshop" -> "gong_zuo_tai_3";
            case "radio" -> "sfz_laoshishouyinji";
            default -> "yao_xiang_2";
        };
        var item = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(
                new ResourceLocation("zcraft_decorations", equipment));
        if (item != null)
            GlassItemIcons.renderModel(g, font, new ItemStack(item), x + w / 2, 172, 320, 150);
        text(g, title, x + 16, 270, GlassTheme.TEXT, 1.6F);
        text(g, id.equals("laboratory") ? "Второй этаж" : "Первый этаж", x + 16, 293, GlassTheme.MUTED, .85F);
        wrap(g, description, x + 16, 316, w - 32, GlassTheme.MUTED, .9F, 3);
        String reason = owned ? "Установлено" : !error.isBlank() ? error
                : state.roubles() < price ? "Недостаточно рублей" : "Место подготовлено";
        if (owned || error.isBlank() && state.roubles() >= price) {
            int chipWidth = Math.min(w - 32, (int)(font.width(reason) * .85F) + 20);
            GlassTheme.drawGlassBody(ui, g, x + 16, 360, x + 16 + chipWidth, 381, 4,
                    owned ? SELECTED : 0xC4182023, owned ? GlassTheme.ACCENT_SOFT : BORDER);
            text(g, reason, x + 26, 367, owned ? GlassTheme.ACCENT : GlassTheme.MUTED, .85F);
        } else {
            wrap(g, reason, x + 16, 358, w - 32, GlassTheme.DANGER, .8F, 3);
        }
        if (owned) text(g, "Стоимость установки", x + 16, 392, GlassTheme.MUTED, .75F);
        text(g, money(price), x + 16, 405, GlassTheme.ACCENT, 1.3F);
        button(g, ui, x + 16, 434, w - 32, 24,
                owned ? "Установлено" : waiting && confirmation.equals(id) ? "Установка…"
                        : confirmation.equals(id) ? "Подтвердить покупку" : "Заказать улучшение",
                !owned && error.isBlank() && state.roubles() >= price && !waiting, () -> {
                    if (!confirmation.equals(id)) confirmation = id; else request("buy", id);
                });
    }
    private void kitchen(GuiGraphics g, ExtendedGuiGraphics ui) {
        boolean ready = state.kitchenRemaining() <= 0;
        text(g, "Горячая еда перед выходом в Зону", 46, 69, GlassTheme.MUTED, .9F);
        text(g, "МЕНЮ НА СЕГОДНЯ", 46, 103, GlassTheme.MUTED, .8F);
        right(g, ready ? "Порция готова" : "Следующая порция через " + duration(state.kitchenRemaining()),
                912, 91, ready ? GlassTheme.ACCENT : GlassTheme.MUTED, .9F);
        var meals = HideoutFoodContent.Meal.values();
        for (int i = 0; i < meals.length; i++) {
            var meal = meals[i];
            int x = 46 + (i % 2) * 224, y = 124 + (i / 2) * 167;
            boolean selected = mealSelection == meal, hovered = inside(x, y, 212, 155);
            GlassTheme.drawGlassBody(ui, g, x, y, x + 212, y + 155, 5,
                    selected ? SELECTED : hovered ? HOVER : SURFACE,
                    selected || hovered ? GlassTheme.ACCENT : BORDER);
            GlassItemIcons.renderModel(g, font, meal.stack(), x + 106, y + 49, 112, 76);
            text(g, meal.title, x + 12, y + 94, selected ? GlassTheme.ACCENT : GlassTheme.TEXT, 1F);
            GlassItemIcons.blitSmooth(g, mealEffectIcon(meal), x + 12, y + 115, 16);
            text(g, meal.effectTitle, x + 35, y + 119, GlassTheme.MUTED, .85F);
            right(g, meal.minutes + " мин", x + 200, y + 139, GlassTheme.MUTED, .75F);
            hits.add(new Hit(x, y, 212, 155, () -> mealSelection = meal));
        }
        var meal = mealSelection;
        ItemStack stack = meal.stack();
        panel(g, ui, 506, 124, 406, 322);
        text(g, meal.title, 524, 141, GlassTheme.TEXT, 1.45F);
        wrap(g, meal.description, 524, 166, 370, GlassTheme.MUTED, .85F, 2);
        GlassItemIcons.renderModel(g, font, stack, 709, 250, 190, 106);
        GlassTheme.drawGlassBody(ui, g, 524, 309, 894, 369, 4, 0xC4182023, BORDER);
        GlassItemIcons.blitSmooth(g, mealEffectIcon(meal), 537, 321, 32);
        text(g, meal.effectTitle, 581, 320, GlassTheme.ACCENT, 1.05F);
        text(g, meal.bonus, 581, 337, GlassTheme.TEXT, .85F);
        text(g, meal.minutes + " минут после употребления", 581, 353, GlassTheme.MUTED, .75F);
        text(g, "Новое блюдо заменяет предыдущее", 524, 382, GlassTheme.MUTED, .8F);
        button(g, ui, 524, 405, 370, 27,
                waiting ? "Получение порции…" : ready ? "Забрать порцию" : "Порция готовится",
                ready && !waiting, () -> request("meal", meal.id));
        text(g, "Одна порция каждый час активной игры · можно взять с собой", 46, 457, GlassTheme.MUTED, .8F);
        if (inside(627, 197, 164, 106)) hover = stack;
    }
    private static ResourceLocation mealEffectIcon(HideoutFoodContent.Meal meal) {
        // 128 px GUI copy; the 32 px HUD icon under textures/mob_effect/ stays
        // the vanilla-style effect texture.
        return new ResourceLocation("examplemod", "textures/gui/hideout/effect_" + meal.effectId() + ".png");
    }
    private void laboratory(GuiGraphics g, ExtendedGuiGraphics ui) {
        text(g, "Части мутантов → одна доза. Применение в рейде заменяет предыдущий мутаген.", 46, 84, GlassTheme.MUTED, .9F);
        for (int i = 0; i < HideoutLaboratory.RECIPES.size(); i++) {
            var recipe = HideoutLaboratory.RECIPES.get(i); int x = 46 + i * 442;
            panel(g, ui, x, 110, 424, 352);
            ItemStack output = recipe.output();
            GlassItemIcons.renderModel(g, font, output, x + 72, 170, 100, 88);
            wrap(g, output.getHoverName().getString(), x + 138, 133, 266, GlassTheme.TEXT, 1.2F, 2);
            wrap(g, recipe.id().equals("mobility") ? "+15% скорости" : "−15% получаемого урона",
                    x + 138, 176, 266, GlassTheme.ACCENT, 1F, 2);
            text(g, "До конца текущего рейда", x + 138, 205, GlassTheme.MUTED, .8F);
            text(g, "Ингредиенты", x + 20, 242, GlassTheme.MUTED, .85F);
            boolean enough = true;
            for (int j = 0; j < recipe.ingredients().size(); j++) {
                var ingredient = recipe.ingredients().get(j); int have = state.details().getInt(ingredient.item()), y = 267 + j * 50;
                ItemStack stack = ingredient.stack(); enough &= have >= ingredient.count();
                GlassItemIcons.renderScaled(g, font, stack, x + 40, y + 12, 1.7F);
                wrap(g, stack.getHoverName().getString(), x + 64, y + 3, 268, GlassTheme.TEXT, .85F, 2);
                right(g, have + " / " + ingredient.count(), x + 404, y + 9,
                        have >= ingredient.count() ? GlassTheme.ACCENT : GlassTheme.DANGER, .95F);
                if (inside(x + 20, y - 4, 384, 42)) hover = stack;
            }
            button(g, ui, x + 20, 414, 384, 30, waiting ? "Изготовление…" : "Изготовить дозу", enough && !waiting,
                    () -> request("craft", recipe.id()));
            if (inside(x + 20, 122, 110, 102)) hover = output;
        }
    }
    private void workshop(GuiGraphics g, ExtendedGuiGraphics ui) {
        List<HideoutWorkshop.Armor> suits = state.armors();
        int kits = state.details().getInt("Kits");
        int maxScroll = Math.max(0, suits.size() - SUIT_COLUMNS);
        suitScroll = Math.max(0, Math.min(suitScroll, maxScroll));
        HideoutWorkshop.Armor selected = suits.stream().filter(a -> a.slot() == suitSelection).findFirst()
                .orElse(suits.isEmpty() ? null : suits.get(0));
        if (selected != null) suitSelection = selected.slot();
        String module = selected == null ? "" : ArmorModifications.module(selected.stack());

        // A single inventory strip keeps even one suit beside its preview without empty rows.
        text(g, "ВАШЕ СНАРЯЖЕНИЕ", SUIT_X, 82, GlassTheme.MUTED, .8F);
        right(g, suits.size() > SUIT_COLUMNS
                        ? (suitScroll + 1) + "–" + Math.min(suits.size(), suitScroll + SUIT_COLUMNS) + " / " + suits.size()
                        : String.valueOf(suits.size()),
                364, 82, GlassTheme.MUTED, .8F);
        designScissor(g, SUIT_X - 1, SUIT_Y - 1, SUIT_X + SUIT_STRIP_W + 1, SUIT_Y + SUIT_H + 1);
        try {
            for (int column = 0; column < SUIT_COLUMNS; column++) {
                int index = suitScroll + column;
                if (index >= suits.size()) break;
                HideoutWorkshop.Armor armor = suits.get(index);
                int x = SUIT_X + column * SUIT_PITCH;
                boolean chosen = armor.slot() == suitSelection;
                boolean hovered = inside(x, SUIT_Y, SUIT_W, SUIT_H);
                boolean equipped = armor.slot() == HideoutWorkshop.WORN;
                GlassTheme.drawGlassBody(ui, g, x, SUIT_Y, x + SUIT_W, SUIT_Y + SUIT_H, 4,
                        hovered && !waiting ? HOVER : SURFACE,
                        chosen || hovered && !waiting ? GlassTheme.ACCENT : BORDER);
                GlassItemIcons.renderScaled(g, font, armor.stack(), x + SUIT_W / 2, SUIT_Y + 27, 2.6F);
                if (equipped) centered(g, "Надет", x + SUIT_W / 2, SUIT_Y + 51, SUIT_W - 8,
                        chosen ? GlassTheme.ACCENT : GlassTheme.MUTED, .7F);
                final int slot = armor.slot();
                if (!waiting) hits.add(new Hit(x, SUIT_Y, SUIT_W, SUIT_H, () -> suitSelection = slot));
                if (hovered) hover = armor.stack();
            }
        } finally {
            g.disableScissor();
        }
        if (maxScroll > 0) {
            int thumb = Math.max(24, SUIT_STRIP_W * SUIT_COLUMNS / suits.size());
            int left = SUIT_X + (SUIT_STRIP_W - thumb) * suitScroll / maxScroll;
            ui.setColor(0x6610171A); ui.fillRoundRect(SUIT_X, 173, SUIT_X + SUIT_STRIP_W, 176, 1);
            ui.setColor(GlassTheme.ACCENT_SOFT); ui.fillRoundRect(left, 173, left + thumb, 176, 1);
        }
        int previewY = suits.isEmpty() ? SUIT_Y : 186;
        GlassTheme.drawGlassBody(ui, g, 46, previewY, 364, 370, 5, 0x6610171A, BORDER);
        if (selected != null) {
            GlassItemIcons.renderScaled(g, font, selected.stack(), 205, 264, 8F);
            centered(g, selected.stack().getHoverName().getString(), 205, 338, 286, GlassTheme.TEXT, 1.05F);
            if (inside(46, 186, 318, 184)) hover = selected.stack();
        } else {
            centered(g, "Нет подходящего костюма", 205, 249, 286, GlassTheme.TEXT, 1.05F);
            centered(g, "Наденьте костюм или положите его в рюкзак", 205, 275, 250, GlassTheme.MUTED, .85F);
        }
        workshopCurrentModule(g, ui, selected, module);

        text(g, "ВОЗМОЖНЫЕ МОДИФИКАЦИИ", WORKSHOP_RIGHT, 82, GlassTheme.MUTED, .8F);
        int outcomes = ArmorModifications.IDS.size() - (module.isEmpty() ? 0 : 1);
        right(g, "Вариантов: " + outcomes, 914, 82, GlassTheme.MUTED, .8F);
        text(g, "Набор установит один случайный модуль", WORKSHOP_RIGHT, 102, GlassTheme.TEXT, .9F);
        for (int i = 0; i < ArmorModifications.IDS.size(); i++) {
            String id = ArmorModifications.IDS.get(i);
            int x = WORKSHOP_RIGHT + i % 2 * (MODULE_W + 12), y = 124 + i / 2 * (MODULE_H + 12);
            workshopModule(g, ui, id, id.equals(module), x, y);
        }
        text(g, module.isEmpty() ? "Один модуль на костюм" : "Новый модуль заменит текущий. Повтор не выпадет.",
                WORKSHOP_RIGHT, 338, GlassTheme.MUTED, .8F);
        workshopInstall(g, ui, selected, kits);
    }
    private void workshopCurrentModule(GuiGraphics g, ExtendedGuiGraphics ui, HideoutWorkshop.Armor selected, String module) {
        GlassTheme.drawGlassBody(ui, g, 46, 382, 364, 462, 4, 0xC4182023, BORDER);
        text(g, "ТЕКУЩАЯ МОДИФИКАЦИЯ", 60, 394, GlassTheme.MUTED, .7F);
        if (module.isEmpty()) {
            wrap(g, selected == null ? "Костюм не выбран" : "Модификация не установлена", 60, 417, 290,
                    GlassTheme.MUTED, .9F, 2);
        } else {
            ArmorModuleGlyphs.draw(ui, module, 60, 414, 1.6F, GlassTheme.ACCENT, 0);
            wrap(g, ArmorModifications.title(module), 92, 411, 258, GlassTheme.ACCENT, .9F, 2);
            wrap(g, ArmorModifications.description(module), 92, 438, 258, GlassTheme.MUTED, .75F, 2);
        }
    }
    private void workshopModule(GuiGraphics g, ExtendedGuiGraphics ui, String id, boolean installed, int x, int y) {
        // These are possible outcomes, not controls: hover must not imply that a module can be picked.
        GlassTheme.drawGlassBody(ui, g, x, y, x + MODULE_W, y + MODULE_H, 4,
                installed ? 0xC4182023 : SURFACE, installed ? GlassTheme.ACCENT_SOFT : BORDER);
        ArmorModuleGlyphs.draw(ui, id, x + 14, y + 14, 1.8F,
                installed ? GlassTheme.ACCENT : GlassTheme.MUTED, 0);
        wrap(g, ArmorModifications.title(id), x + 48, y + 14, MODULE_W - 62,
                installed ? GlassTheme.ACCENT : GlassTheme.TEXT, .95F, 2);
        wrap(g, ArmorModifications.description(id), x + 14, y + 49, MODULE_W - 28,
                installed ? GlassTheme.MUTED : GlassTheme.TEXT, .82F, 2);
        if (installed) text(g, "Установлено · не выпадет", x + 14, y + 79, GlassTheme.ACCENT, .7F);
    }
    private void workshopInstall(GuiGraphics g, ExtendedGuiGraphics ui, HideoutWorkshop.Armor selected, int kits) {
        GlassTheme.drawGlassBody(ui, g, WORKSHOP_RIGHT, 360, 914, 462, 5,
                0xC4182023, kits > 0 ? GlassTheme.ACCENT_SOFT : BORDER);
        ItemStack kit = new ItemStack(ModificationKitContent.KIT.get());
        // The actual item stays recognisable even with no kits; availability is conveyed by the count and button.
        GlassItemIcons.renderScaled(g, font, kit, 422, 388, 2.6F);
        text(g, "Набор модификаций", 456, 374, GlassTheme.TEXT, 1F);
        right(g, "В наличии: " + kits, 900, 374, kits > 0 ? GlassTheme.ACCENT : GlassTheme.DIM, .85F);
        text(g, "Расход: 1 набор · работа бесплатна", 456, 394, GlassTheme.MUTED, .8F);
        if (inside(396, 370, 48, 42)) hover = kit;
        button(g, ui, 396, 420, 504, 28,
                waiting ? "Установка…" : selected == null ? "Нет костюма" : kits <= 0 ? "Нет набора" : "Вскрыть набор и установить",
                selected != null && kits > 0 && !waiting, () -> request("modify", String.valueOf(suitSelection)));
    }
    private void centered(GuiGraphics g, String label, int centerX, int y, int width, int color, float size) {
        var lines = font.split(Component.literal(label), Math.max(1, (int)(width / size) - font.width("…")));
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            var line = lines.get(i);
            boolean truncated = i == 1 && lines.size() > 2;
            int lineWidth = font.width(line) + (truncated ? font.width("…") : 0);
            g.pose().pushPose();
            g.pose().translate(centerX - lineWidth * size / 2F, y + i * 15, 0);
            g.pose().scale(size, size, 1);
            g.drawString(font, line, 0, 0, color, false);
            if (truncated) g.drawString(font, "…", font.width(line), 0, color, false);
            g.pose().popPose();
        }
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
        mx = (x - ox) / scale; my = (y - oy) / scale;
        if (state.kind().equals("workshop")) {
            if (waiting || !inside(SUIT_X, SUIT_Y, SUIT_STRIP_W, 76)) return false;
            int limit = Math.max(0, state.armors().size() - SUIT_COLUMNS);
            suitScroll = Math.max(0, Math.min(limit, suitScroll - (int)Math.signum(delta)));
            hits.clear();
            return true;
        }
        if (!state.kind().equals("laptop")) return false;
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
