package com.example.examplemod.hideout;

import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.inventory.ProjectYCurrency;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;

/** A screen session is bound to its real object, distance and monotonically increasing revision. */
public final class HideoutSessions {
    private static final Map<UUID, Session> OPEN = new HashMap<>();
    private static final class Session {
        final UUID token = UUID.randomUUID(); final String kind; final BlockPos pos;
        int revision;
        List<HideoutWorkshop.Armor> armors = List.of();
        Session(String kind, BlockPos pos) { this.kind = kind; this.pos = pos; }
    }
    private HideoutSessions() { }
    public static void open(ServerPlayer player, String kind, BlockPos pos) {
        // A right click accepts the radio signal directly, without a separate screen.
        if (kind.equals("radio")) { HideoutRadio.receive(player, pos); return; }
        if (!HideoutService.access(player, kind, pos)) {
            if (kind.equals("board") && !HideoutService.owns(player)) ProjectYNotifications.notify(player, "Это убежище другого персонажа.");
            return;
        }
        if (!kind.equals("board") && !HideoutService.state(player).getBoolean(kind)) return;
        player.closeContainer();
        Session session = new Session(kind, pos); OPEN.put(player.getUUID(), session);
        sync(player, session, "", true);
    }
    public static void action(ServerPlayer player, HideoutActionPacket packet) {
        Session session = OPEN.get(player.getUUID());
        if (session == null || !session.token.equals(packet.session()) || !HideoutService.access(player, session.kind, session.pos)) return;
        if (!session.kind.equals("board") && !HideoutService.state(player).getBoolean(session.kind)) return;
        if (packet.action().equals("close")) { close(player.getUUID()); return; }
        if (session.revision != packet.revision()) { sync(player, session, "Состояние обновилось. Повторите действие.", false); return; }
        String error;
        session.revision++;
        switch (packet.action()) {
            case "buy" -> error = session.kind.equals("board") ? HideoutService.purchase(player, packet.argument()) : "Покупка доступна у стенда обустройства.";
            case "meal" -> error = session.kind.equals("kitchen") ? HideoutService.takeMeal(player, packet.argument()) : "Подойдите к кухне.";
            case "order" -> error = session.kind.equals("laptop") ? HideoutOrders.checkout(player, packet.cart()) : "Подойдите к ноутбуку.";
            case "craft" -> error = session.kind.equals("laboratory") ? HideoutLaboratory.craft(player, packet.argument()) : "Подойдите к учёному.";
            case "modify" -> error = session.kind.equals("workshop") ? HideoutWorkshop.install(player, packet.argument(), session.armors) : "Подойдите к мастерской.";
            default -> error = "Неизвестное действие.";
        }
        sync(player, session, error.isBlank() ? "Готово." : error, false);
    }
    private static void sync(ServerPlayer player, Session s, String message, boolean catalog) {
        var state = HideoutService.state(player);
        var details = new net.minecraft.nbt.CompoundTag();
        for (String kind : HideoutRules.UPGRADES) {
            details.putBoolean(kind, state.getBoolean(kind));
            if (s.kind.equals("board")) details.putString(kind + "Error", HideoutService.installationError(player, kind));
        }
        if (s.kind.equals("laboratory")) for (var recipe : HideoutLaboratory.RECIPES)
            for (var ingredient : recipe.ingredients()) details.putInt(ingredient.item(), HideoutLaboratory.count(player, ingredient));
        if (s.kind.equals("workshop")) {
            s.armors = HideoutWorkshop.armors(player);
            details.putInt("Kits", HideoutWorkshop.kits(player));
        }
        List<HideoutSnapshotPacket.Offer> offers = catalog && s.kind.equals("laptop") ? HideoutOrders.catalog().stream()
                .filter(o -> o.isAvailable()).map(o -> new HideoutSnapshotPacket.Offer(o.id(), o.category().name(),
                        HideoutRules.orderPrice(o.price(), 1), o.createStack())).toList() : List.of();
        ModNetworking.sendToPlayer(player, new HideoutSnapshotPacket(s.token, s.revision, s.kind, s.pos,
                ProjectYCurrency.getRoubles(player), state.getBoolean("kitchen"), state.getBoolean("laptop"),
                state.getLong("KitchenRemaining"), HideoutService.installationError(player, "kitchen"),
                HideoutService.installationError(player, "laptop"), HideoutOrders.remaining(HideoutOrders.order(player)),
                message, catalog, offers, details, s.armors));
    }
    public static void tick(ServerPlayer player) {
        Session session = OPEN.get(player.getUUID());
        if (session == null) return;
        if (!HideoutService.access(player, session.kind, session.pos)) { close(player.getUUID()); return; }
        if (player.tickCount % 20 == 0) {
            if (session.kind.equals("workshop") && !sameArmors(session.armors, HideoutWorkshop.armors(player))) session.revision++;
            sync(player, session, "", false);
        }
    }
    private static boolean sameArmors(List<HideoutWorkshop.Armor> a, List<HideoutWorkshop.Armor> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i).slot() != b.get(i).slot()
                || !net.minecraft.world.item.ItemStack.matches(a.get(i).stack(), b.get(i).stack())) return false;
        return true;
    }
    public static void close(UUID id) { OPEN.remove(id); }
    public static void clear() { OPEN.clear(); }
}
