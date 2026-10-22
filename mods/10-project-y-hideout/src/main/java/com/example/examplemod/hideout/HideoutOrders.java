package com.example.examplemod.hideout;

import com.example.examplemod.extraction.HideoutDelivery;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.pda.RatingProgression.Rank;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Paid stacks are frozen at checkout; catalog reloads cannot change an existing shipment. */
public final class HideoutOrders {
    private HideoutOrders() { }
    public static List<ProjectYTradeCatalog.Offer> catalog() {
        List<ProjectYTradeCatalog.Offer> offers = new ArrayList<>(ProjectYTradeCatalog.all());
        // Explicit baseline prices for gear deliberately absent from the ordinary merchant.
        // These ranks describe the gear tier; laptop checkout does not gate the character's rank.
        var sub = ProjectYTradeCatalog.Sub.MG;
        offers.add(ProjectYTradeCatalog.Offer.gun("order_m249", "tacz:m249", 240_000, Rank.MASTER, sub));
        offers.add(ProjectYTradeCatalog.Offer.gun("order_evolys", "tacz:fn_evolys", 280_000, Rank.MASTER, sub));
        offers.add(ProjectYTradeCatalog.Offer.gun("order_minigun", "tacz:minigun", 500_000, Rank.LEGEND, sub));
        offers.add(ProjectYTradeCatalog.Offer.gun("order_m107", "tacz:m107", 360_000, Rank.LEGEND, ProjectYTradeCatalog.Sub.SNIPER));
        offers.add(ProjectYTradeCatalog.Offer.gun("order_m320", "tacz:m320", 200_000, Rank.MASTER, ProjectYTradeCatalog.Sub.RIFLE));
        offers.add(ProjectYTradeCatalog.Offer.gun("order_rpg7", "tacz:rpg7", 280_000, Rank.LEGEND, ProjectYTradeCatalog.Sub.RIFLE));
        offers.add(ProjectYTradeCatalog.Offer.gun("order_hk416d", "tacz:hk416d", 190_000, Rank.MASTER, ProjectYTradeCatalog.Sub.RIFLE));
        offers.add(ProjectYTradeCatalog.Offer.gun("order_lonetrail", "tacz:lonetrail", 90_000, Rank.MASTER, ProjectYTradeCatalog.Sub.PISTOL));
        return offers.stream().filter(HideoutOrders::isOrderGear).toList();
    }
    private static boolean isOrderGear(ProjectYTradeCatalog.Offer offer) {
        return (offer.category() == ProjectYTradeCatalog.Category.WEAPONS && offer.gunId() != null
                && offer.sub() != ProjectYTradeCatalog.Sub.AMMO && offer.ammoId() == null
                || offer.category() == ProjectYTradeCatalog.Category.ARMOR)
                && offer.minRank().ordinal() > Rank.VETERAN.ordinal();
    }
    public static CompoundTag order(ServerPlayer player) { return HideoutService.state(player).getCompound("Order"); }
    public static boolean pending(ServerPlayer player) { return !order(player).isEmpty() && !remaining(order(player)).isEmpty(); }
    public static List<ItemStack> remaining(CompoundTag order) {
        List<ItemStack> result = new ArrayList<>();
        ListTag items = order.getList("Items", Tag.TAG_COMPOUND);
        for (int i = 0; i < items.size(); i++) {
            ItemStack stack = ItemStack.of(items.getCompound(i));
            if (!stack.isEmpty()) result.add(stack);
        }
        return result;
    }
    public static void saveRemaining(ServerPlayer player, List<ItemStack> stacks) {
        CompoundTag order = order(player);
        ListTag items = new ListTag();
        for (ItemStack stack : stacks) if (!stack.isEmpty()) items.add(stack.save(new CompoundTag()));
        order.put("Items", items);
        HideoutData.get(player.serverLevel()).setDirty();
    }
    public static String checkout(ServerPlayer player, List<String> cart) {
        if (!HideoutService.state(player).getBoolean("laptop")) return "Ноутбук ещё не установлен.";
        if (pending(player)) return "Предыдущий заказ ещё не получен.";
        if (cart.isEmpty() || cart.size() > HideoutRules.MAX_ORDER_ITEMS) return "В заказе может быть один или два экземпляра.";
        List<ItemStack> items = new ArrayList<>();
        long total = 0;
        for (String id : cart) {
            var offer = catalog().stream().filter(o -> o.id().equals(id)).findFirst().orElse(null);
            if (offer == null || !offer.isAvailable()) return "Выбранное снаряжение недоступно.";
            ItemStack stack = offer.createStack();
            if (stack.isEmpty()) return "Выбранное снаряжение недоступно.";
            total += HideoutRules.orderPrice(offer.price(), 1);
            items.add(stack.copy());
        }
        if (total > Integer.MAX_VALUE || ProjectYCurrency.getRoubles(player) < total) return "Недостаточно рублей.";
        BlockPosResult location = reserveLocation(player);
        if (location.error != null) return location.error;
        CompoundTag order = new CompoundTag();
        order.putUUID("Id", UUID.randomUUID());
        order.putLong("Location", location.pos.asLong());
        order.putInt("Paid", (int) total);
        ListTag serialized = new ListTag();
        items.forEach(stack -> serialized.add(stack.save(new CompoundTag())));
        order.put("Items", serialized);
        HideoutService.state(player).put("Order", order);
        HideoutData.get(player.serverLevel()).setDirty();
        ProjectYCurrency.addRoubles(player, -(int) total);
        return "";
    }
    private record BlockPosResult(net.minecraft.core.BlockPos pos, String error) { }
    private static BlockPosResult reserveLocation(ServerPlayer player) {
        var pos = HideoutDelivery.findLocation(player.serverLevel());
        return pos == null ? new BlockPosResult(null, "Сейчас нет безопасной точки доставки. Деньги не списаны.")
                : new BlockPosResult(pos, null);
    }
}
