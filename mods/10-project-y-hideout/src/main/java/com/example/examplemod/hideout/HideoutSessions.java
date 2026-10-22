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
        Session(String kind, BlockPos pos) { this.kind = kind; this.pos = pos; }
    }
    private HideoutSessions() { }
    public static void open(ServerPlayer player, String kind, BlockPos pos) {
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
        if (packet.action().equals("close")) { close(player.getUUID()); return; }
        if (session.revision != packet.revision()) { sync(player, session, "Состояние обновилось. Повторите действие.", false); return; }
        String error;
        session.revision++;
        switch (packet.action()) {
            case "buy" -> error = session.kind.equals("board") ? HideoutService.purchase(player, packet.argument()) : "Покупка доступна у стенда обустройства.";
            case "meal" -> error = session.kind.equals("kitchen") ? HideoutService.takeMeal(player, packet.argument()) : "Подойдите к кухне.";
            case "order" -> error = session.kind.equals("laptop") ? HideoutOrders.checkout(player, packet.cart()) : "Подойдите к ноутбуку.";
            default -> error = "Неизвестное действие.";
        }
        sync(player, session, error.isBlank() ? "Готово." : error, false);
    }
    private static void sync(ServerPlayer player, Session s, String message, boolean catalog) {
        var state = HideoutService.state(player);
        List<HideoutSnapshotPacket.Offer> offers = catalog && s.kind.equals("laptop") ? HideoutOrders.catalog().stream()
                .filter(o -> o.isAvailable()).map(o -> new HideoutSnapshotPacket.Offer(o.id(), o.category().name(),
                        HideoutRules.orderPrice(o.price(), 1), o.createStack())).toList() : List.of();
        ModNetworking.sendToPlayer(player, new HideoutSnapshotPacket(s.token, s.revision, s.kind, s.pos,
                ProjectYCurrency.getRoubles(player), state.getBoolean("kitchen"), state.getBoolean("laptop"),
                state.getLong("KitchenRemaining"), HideoutService.installationError(player, "kitchen"),
                HideoutService.installationError(player, "laptop"), HideoutOrders.remaining(HideoutOrders.order(player)),
                message, catalog, offers));
    }
    public static void tick(ServerPlayer player) {
        Session session = OPEN.get(player.getUUID());
        if (session == null) return;
        if (!HideoutService.access(player, session.kind, session.pos)) { close(player.getUUID()); return; }
        if (player.tickCount % 20 == 0) sync(player, session, "", false);
    }
    public static void close(UUID id) { OPEN.remove(id); }
    public static void clear() { OPEN.clear(); }
}
