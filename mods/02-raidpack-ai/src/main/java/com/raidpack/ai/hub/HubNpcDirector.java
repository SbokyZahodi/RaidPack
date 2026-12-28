package com.raidpack.ai.hub;

import com.raidpack.ExampleMod;
import com.raidpack.ai.trade.TraderEntity;
import com.raidpack.hub.FactionHubs;
import com.raidpack.hub.HubTravel;
import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.network.HubNpcStatePacket;
import com.raidpack.network.ModNetworking;
import com.raidpack.pda.ProjectYRating;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Authored, persistent service workers. Entity-ticking chunks prevent reload
 * duplicates. Ambient workers only show their name and post; the compact
 * service window opens for the medic and the technician, who actually change
 * the player's state.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class HubNpcDirector {
    private static final int SPAWN_INTERVAL = 100;
    private static final double ACTIVE_RADIUS = 96;

    private HubNpcDirector() { }

    public static boolean isWorker(TraderEntity npc) {
        return npc.getTraderId().startsWith("hub:");
    }

    public static FactionHubs.Station station(TraderEntity npc) {
        return isWorker(npc) ? FactionHubs.station(npc.getTraderId().substring(4)) : null;
    }

    public static FactionHubs.Hub hubOf(FactionHubs.Station station) {
        for (var hub : FactionHubs.ALL) {
            if (hub.stations().contains(station)) return hub;
        }
        return null;
    }

    public static boolean isService(String role) {
        return "medic".equals(role) || "technician".equals(role);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % SPAWN_INTERVAL != 0) return;
        ServerLevel level = server.getLevel(Level.OVERWORLD);
        if (level == null) return;

        for (var hub : FactionHubs.ALL) for (var station : hub.stations()) {
            var p = station.position();
            BlockPos pos = BlockPos.containing(p.x(), p.y(), p.z());
            if (!level.isPositionEntityTicking(pos) || level.players().stream()
                    .noneMatch(player -> player.distanceToSqr(p.x(), p.y(), p.z()) < ACTIVE_RADIUS * ACTIVE_RADIUS)) {
                continue;
            }
            String id = "hub:" + station.id();
            var existing = level.getEntitiesOfClass(TraderEntity.class,
                    new AABB(pos).inflate(16), npc -> id.equals(npc.getTraderId()));
            if (!existing.isEmpty()) {
                TraderEntity npc = existing.get(0);
                for (int i = 1; i < existing.size(); i++) existing.get(i).discard();
                normalize(npc, station);
                if (npc.distanceToSqr(p.x(), p.y(), p.z()) > .25) {
                    npc.moveTo(p.x(), p.y(), p.z(), p.yaw(), 0);
                }
                continue;
            }
            if (!HubTravel.safe(level, p.x(), p.y(), p.z())) continue;
            TraderEntity npc = ExampleMod.TRADER.get().create(level);
            if (npc == null) continue;
            npc.setTraderId(id);
            npc.moveTo(p.x(), p.y(), p.z(), p.yaw(), 0);
            npc.setPersistenceRequired();
            npc.setInvulnerable(true);
            npc.setCanPickUpLoot(false);
            normalize(npc, station);
            level.addFreshEntity(npc);
        }
        discardStale(level);
    }

    private static void normalize(TraderEntity npc, FactionHubs.Station station) {
        Component current = npc.getCustomName();
        String prefix = station.name() + " · ";
        if (current == null || !current.getString().startsWith(prefix)) {
            npc.applyTraderName(displayName(station));
        } else if (!npc.isCustomNameVisible()) {
            npc.setCustomNameVisible(true);
        }
        npc.setPersistenceRequired();
        npc.setInvulnerable(true);
        npc.setCanPickUpLoot(false);
    }

    private static Component displayName(FactionHubs.Station station) {
        return Component.literal(station.name()).withStyle(ChatFormatting.WHITE)
                .append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.translatable("hub.raidpack.role." + station.role())
                        .withStyle(ChatFormatting.GRAY));
    }

    /**
     * Removes workers left at an old post, duplicates from earlier save data,
     * and workers whose station disappeared from the authored catalog. A
     * loaded worker farther than one chunk from its post is discarded so the
     * spawn pass can place a fresh one at the authored position.
     */
    private static void discardStale(ServerLevel level) {
        Map<String, List<TraderEntity>> byStation = new HashMap<>();
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof TraderEntity npc) || !isWorker(npc)) continue;
            var station = station(npc);
            var hub = station == null ? null : hubOf(station);
            if (station == null || hub == null
                    || !hub.bounds().contains(npc.getX(), npc.getY(), npc.getZ())) {
                npc.discard();
                continue;
            }
            byStation.computeIfAbsent(station.id(), ignored -> new ArrayList<>()).add(npc);
        }
        for (var entry : byStation.entrySet()) {
            var station = FactionHubs.station(entry.getKey());
            if (station == null) {
                entry.getValue().forEach(TraderEntity::discard);
                continue;
            }
            var p = station.position();
            entry.getValue().sort(Comparator.comparingDouble(
                    npc -> npc.distanceToSqr(p.x(), p.y(), p.z())));
            for (int i = 1; i < entry.getValue().size(); i++) entry.getValue().get(i).discard();
            TraderEntity keeper = entry.getValue().get(0);
            if (keeper.distanceToSqr(p.x(), p.y(), p.z()) > 16 * 16) keeper.discard();
        }
    }

    public static void open(ServerPlayer player, TraderEntity npc) {
        if (!valid(player, npc)) return;
        var s = station(npc);
        if (s == null || !isService(s.role())) return;
        send(player, npc, "", true);
    }

    private static boolean valid(ServerPlayer player, TraderEntity npc) {
        var s = station(npc);
        return s != null && npc.isAlive() && player.isAlive() && npc.level() == player.level()
                && player.distanceToSqr(npc) <= 25 && HubTravel.atHub(player)
                && HubTravel.unavailable(player).isEmpty();
    }

    public static void action(ServerPlayer player, int entityId, int action) {
        if (!(player.serverLevel().getEntity(entityId) instanceof TraderEntity npc) || !valid(player, npc)) return;
        var s = station(npc);
        if (s == null) return;
        if (action == 0) { send(player, npc, ""); return; }
        if (action == 1 && s.role().equals("medic")) {
            if (player.getHealth() >= player.getMaxHealth()) { send(player, npc, "hub.raidpack.healthy"); return; }
            if (ProjectYCurrency.getRoubles(player) < 2000) { send(player, npc, "hub.raidpack.no_money"); return; }
            ProjectYCurrency.addRoubles(player, -2000);
            player.setHealth(player.getMaxHealth());
            ProjectYRating.sync(player);
            send(player, npc, "");
        } else if (action == 2 && s.role().equals("technician")) {
            var item = player.getMainHandItem();
            if (!item.isDamageableItem() || !item.isDamaged()
                    || !(item.getItem() instanceof net.minecraft.world.item.ArmorItem)) {
                send(player, npc, "hub.raidpack.hold_armor"); return;
            }
            int baseCost = com.raidpack.armor.ArmorDurability.repairCost(item);
            int cost = Math.max(100, Math.round(baseCost * 1.2F / 100.0F) * 100);
            if (ProjectYCurrency.getRoubles(player) < cost) { send(player, npc, "hub.raidpack.no_money"); return; }
            ProjectYCurrency.addRoubles(player, -cost);
            item.setDamageValue(0);
            if (item.hasTag()) item.getTag().remove(com.raidpack.armor.ArmorDurability.WEAR_ACC_KEY);
            player.containerMenu.broadcastChanges();
            ProjectYRating.sync(player);
            send(player, npc, "");
        }
    }

    private static void send(ServerPlayer player, TraderEntity npc, String message) {
        send(player, npc, message, false);
    }

    private static int repairCostFor(ServerPlayer player) {
        var item = player.getMainHandItem();
        if (!item.isDamageableItem() || !item.isDamaged()
                || !(item.getItem() instanceof net.minecraft.world.item.ArmorItem)) {
            return 0;
        }
        int baseCost = com.raidpack.armor.ArmorDurability.repairCost(item);
        return Math.max(100, Math.round(baseCost * 1.2F / 100.0F) * 100);
    }

    private static void send(ServerPlayer player, TraderEntity npc, String message, boolean opening) {
        var s = station(npc);
        var hub = s == null ? null : hubOf(s);
        if (hub == null) return;
        int roubles = ProjectYCurrency.getRoubles(player);
        int serviceCost;
        boolean canAct;
        if ("medic".equals(s.role())) {
            serviceCost = 2000;
            canAct = player.getHealth() < player.getMaxHealth() && roubles >= serviceCost;
        } else if ("technician".equals(s.role())) {
            serviceCost = repairCostFor(player);
            canAct = serviceCost > 0 && roubles >= serviceCost;
        } else {
            serviceCost = 0;
            canAct = false;
        }
        ModNetworking.sendToPlayer(player, new HubNpcStatePacket(npc.getId(), hub.faction(), s.id(),
                roubles, message, opening, serviceCost, canAct));
    }
}
