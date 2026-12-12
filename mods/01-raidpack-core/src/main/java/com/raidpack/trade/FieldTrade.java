package com.raidpack.trade;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.util.function.BiConsumer;

/** Core contract for finite, server-owned offers sold by raid contacts. */
public final class FieldTrade {
    public static final int MAX_OFFERS = 24;
    public static final String ROAMER = "field_roamer_";
    public static final String LUCKY = "field_lucky_";
    public static final String RUNNER = "field_runner_";
    public static final String SCIENTIST = "field_scientist_";
    public record Entry(String id, ItemStack stack, int price, int stock,
                        ProjectYTradeCatalog.Category category, ProjectYTradeCatalog.Sub sub) {
        public Entry {
            if (id == null || id.isBlank() || id.length() > 64 || stack.isEmpty()
                    || price <= 0 || stock <= 0 || category == null || sub == null || sub.parent != category) {
                throw new IllegalArgumentException("Invalid field offer");
            }
            stack = stack.copy();
        }
    }
    private static BiConsumer<ServerPlayer, Request> handler;
    public record Request(String traderId, String offerId) {}
    private FieldTrade() {}
    public static boolean isFieldTrader(String id) {
        return id != null && (id.startsWith(ROAMER) || id.startsWith(LUCKY)
                || id.startsWith(RUNNER) || id.startsWith(SCIENTIST));
    }
    public static void install(BiConsumer<ServerPlayer, Request> service) { handler = service; }
    public static void clear() { handler = null; }
    public static void buy(ServerPlayer player, String trader, String offer) {
        if (handler != null) handler.accept(player, new Request(trader, offer));
    }
}
