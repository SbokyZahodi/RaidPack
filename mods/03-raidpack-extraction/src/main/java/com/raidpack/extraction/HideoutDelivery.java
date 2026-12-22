package com.raidpack.extraction;

import com.raidpack.ExampleMod;
import com.raidpack.decor.DecorCrateStorage;
import com.raidpack.hideout.DeliveryMapPacket;
import com.raidpack.hideout.HideoutData;
import com.raidpack.hideout.HideoutOrders;
import com.raidpack.hideout.HideoutRules;
import com.raidpack.hideout.HideoutService;
import com.raidpack.hideout.api.HideoutRaidEvent;
import com.raidpack.hideout.compat.ZcraftHideoutCompat;
import com.raidpack.inventory.*;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.ProjectYNotifications;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.world.RaidLocations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;

/** A real ZCraft shipment with a dedicated read-only loot source backed by the paid order. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class HideoutDelivery {
    private static final int[][] AGROPROM_SITES = {{-5260,2500},{-5470,2540},{-5300,2380},{-5150,2650},
            {-5490,2460},{-5240,2620},{-5400,2600},{-5080,2510}};
    private static final int[][] SVALKA_SITES = {{-4352,2038},{-4140,2155},{-4470,2250},{-4139,2343},
            {-4389,2491},{-4035,2485},{-3830,2220},{-3915,2535}};
    private HideoutDelivery() { }
    static int[][] sitesFor(RaidLocations.Location location) {
        if (location == null) return null;
        return switch (location.id()) {
            case "agroprom" -> AGROPROM_SITES;
            case "svalka" -> SVALKA_SITES;
            default -> null;
        };
    }
    public static boolean supportsDelivery(RaidLocations.Location location) {
        return sitesFor(location) != null;
    }
    private static BlockState crate() {
        var id = new ResourceLocation("zcraft_decorations", "sfz_daxingwuqixiang");
        if (!ForgeRegistries.BLOCKS.containsKey(id)) return null;
        return HideoutService.oriented(ForgeRegistries.BLOCKS.getValue(id), Direction.NORTH);
    }
    public static BlockPos findLocation(ServerLevel level) {
        return findLocation(level, RaidLocations.AGROPROM);
    }
    public static BlockPos findLocation(ServerLevel level, RaidLocations.Location location) {
        BlockState state = crate();
        int[][] candidates = sitesFor(location);
        if (state == null || candidates == null) return null;
        List<int[]> sites = new ArrayList<>(Arrays.asList(candidates));
        Collections.shuffle(sites, new Random(level.random.nextLong()));
        int loaded = 0;
        for (int[] site : sites) {
            int x = site[0], z = site[1];
            if (!level.hasChunk(x >> 4, z >> 4)) {
                if (loaded >= 8) break;
                level.getChunk(x >> 4, z >> 4); loaded++;
            }
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                int bx = x + dx, bz = z + dz;
                // Do not accidentally generate or load arbitrary neighboring terrain.
                if (!level.hasChunk(bx >> 4, bz >> 4)) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                BlockPos pos = new BlockPos(bx, y, bz);
                if (valid(level, pos, state, location)) return pos;
            }
        }
        return null;
    }
    private static boolean valid(ServerLevel level, BlockPos origin, BlockState state, RaidLocations.Location location) {
        var regions = ZoneRegionStore.get(level);
        var raid = regions.find(location.boundaryId()).orElse(null);
        if (raid == null) return false;
        String dimension = level.dimension().location().toString();
        try {
            for (BlockPos pos : ZcraftHideoutCompat.cells(state, origin)) {
                if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4) || !level.getWorldBorder().isWithinBounds(pos)
                        || !raid.containsHorizontal(dimension, pos) || !level.getBlockState(pos).isAir()
                        || !level.getFluidState(pos).isEmpty()) return false;
                if (ownerAt(level, pos) != null) return false;
                if (regions.all().stream().anyMatch(r -> !r.id().equals(raid.id())
                        && (r.type().equals("safe") || r.type().equals("extraction") || r.type().startsWith("anomaly"))
                        && r.containsHorizontal(dimension, pos))) return false;
                if (pos.getY() == origin.getY()
                        && !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) return false;
            }
            AABB bounds = ZcraftHideoutCompat.bounds(state, origin);
            return level.noCollision(bounds) && !level.containsAnyLiquid(bounds);
        } catch (IllegalStateException invalid) { return false; }
    }
    private static CompoundTag deliveries(ServerLevel level) {
        var root = HideoutData.get(level).world();
        if (!root.contains("Deliveries")) root.put("Deliveries", new CompoundTag());
        return root.getCompound("Deliveries");
    }
    private static String key(ServerPlayer player) { return player.getUUID().toString(); }
    private static CompoundTag active(ServerPlayer player) { return deliveries(player.serverLevel()).getCompound(key(player)); }
    private static CompoundTag contents(ServerPlayer player) { return HideoutOrders.order(player); }
    private static boolean pending(ServerPlayer player) { return HideoutOrders.pending(player); }
    private static boolean matches(CompoundTag delivery, BlockPos pos) {
        ListTag cells = delivery.getList("Cells", Tag.TAG_LONG);
        for (Tag tag : cells) if (((net.minecraft.nbt.LongTag)tag).getAsLong() == pos.asLong()) return true;
        return false;
    }
    /** Legacy keys of the retired radio cache are ignored on purpose. */
    private static UUID ownerAt(ServerLevel level, BlockPos pos) {
        var deliveries = deliveries(level);
        for (String id : deliveries.getAllKeys()) if (!id.endsWith(":radio")
                && !deliveries.getCompound(id).hasUUID("Backpack") && matches(deliveries.getCompound(id), pos)) {
            return UUID.fromString(id);
        }
        return null;
    }
    @SubscribeEvent
    public static void lifecycle(HideoutRaidEvent event) {
        cleanup(event.player);
        if (!event.starting) return;
        RaidLocations.Location location = AgropromRaid.location(event.player);
        if (!supportsDelivery(location)) return;
        deploy(event.player, location);
    }
    private static void deploy(ServerPlayer player, RaidLocations.Location location) {
        if (!pending(player)) return;
        ServerLevel level = player.serverLevel();
        BlockState state = crate();
        var order = contents(player);
        BlockPos pos = BlockPos.of(order.getLong("Location"));
        if (state == null) return;
        if (!valid(level, pos, state, location)) {
            pos = findLocation(level, location);
            if (pos == null) {
                ProjectYNotifications.event(player, com.raidpack.network.ShowNotificationPacket.Kind.DELIVERY, Component.translatable("g6.delivery.delayed"));
                return;
            }
            order.putLong("Location", pos.asLong());
        }
        List<BlockPos> cells = ZcraftHideoutCompat.cells(state, pos);
        CompoundTag delivery = new CompoundTag();
        delivery.putLong("Origin", pos.asLong()); delivery.putUUID("Order", order.getUUID("Id"));
        ListTag saved = new ListTag(); cells.forEach(cell -> saved.add(net.minecraft.nbt.LongTag.valueOf(cell.asLong())));
        delivery.put("Cells", saved);
        // Persist cleanup ownership before placement, including interruption recovery.
        deliveries(level).put(key(player), delivery);
        HideoutData.get(level).setDirty();
        try {
            if (!level.setBlock(pos, state, 3)) throw new IllegalStateException("Crate placement failed");
            state.getBlock().setPlacedBy(level, pos, state, player, new ItemStack(state.getBlock()));
            DecorCrateStorage.get(level).markPlayerPlaced(pos);
        } catch (RuntimeException failure) {
            cleanup(player);
            ProjectYNotifications.event(player, com.raidpack.network.ShowNotificationPacket.Kind.DELIVERY, Component.translatable("g6.delivery.delayed"));
            return;
        }
        ModNetworking.sendToPlayer(player, new DeliveryMapPacket(true, level.dimension().location().toString(), pos));
        String deliveredKey = location.id().equals("svalka") ? "g6.delivery.delivered_svalka" : "g6.delivery.delivered";
        ProjectYNotifications.event(player, com.raidpack.network.ShowNotificationPacket.Kind.DELIVERY, Component.translatable(deliveredKey));
    }
    public static void cleanup(ServerPlayer player) {
        ServerLevel level = player.server.getLevel(net.minecraft.world.level.Level.OVERWORLD);
        if (level == null) return;
        CompoundTag delivery = deliveries(level).getCompound(key(player));
        if (!delivery.isEmpty()) {
            BlockPos origin = BlockPos.of(delivery.getLong("Origin"));
            for (Tag tag : delivery.getList("Cells", Tag.TAG_LONG)) {
                BlockPos pos = BlockPos.of(((net.minecraft.nbt.LongTag)tag).getAsLong());
                BlockState state = level.getBlockState(pos);
                var id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
                // Only remove our crate/proxies; preserve any unrelated replacement after a crash.
                if (id != null && id.getNamespace().equals("zcraft_decorations")
                        && (id.getPath().equals("sfz_daxingwuqixiang")
                            || ZcraftHideoutCompat.proxyOf(level, pos, origin)))
                    level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
            DecorCrateStorage.get(level).remove(origin);
            deliveries(level).remove(key(player));
            HideoutData.get(level).setDirty();
        }
        ModNetworking.sendToPlayer(player, DeliveryMapPacket.empty());
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) cleanup(player);
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)
                || event.getHand() != InteractionHand.MAIN_HAND) return;
        UUID owner = ownerAt(level, event.getPos());
        if (owner == null) return;
        event.setCanceled(true); event.setCancellationResult(InteractionResult.SUCCESS);
        if (!owner.equals(player.getUUID()) || !AgropromRaid.isActive(player)) {
            ProjectYNotifications.notify(player, Component.translatable("g6.delivery.other_stalker")); return;
        }
        CompoundTag delivery = active(player);
        if (!pending(player)) return;
        BlockPos pos = BlockPos.of(delivery.getLong("Origin"));
        if (player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) > 64) return;
        openShipment(player, pos, delivery.getUUID("Order"));
    }
    private static void openShipment(ServerPlayer player, BlockPos pos, UUID orderId) {
        Container container = shipmentInventory(player, pos, orderId);
        int roubles = ProjectYCurrency.getRoubles(player);
        var layout = ProjectYInventoryLayout.loadFor(player);
        var armor = ProjectYArmorStorage.loadFor(player);
        var nvg = com.raidpack.inventory.ProjectYNvgStorage.loadFor(player);
        var weapons = ProjectYWeaponLoadout.loadFor(player);
        Component title = Component.translatable("g6.delivery.order_title");
        NetworkHooks.openScreen(player, new SimpleMenuProvider((id, inv, p) -> ProjectYInventoryMenu.serverLoot(
                id, inv, roubles, layout, armor, weapons, container, pos, title, false), title), buffer -> {
            buffer.writeVarInt(roubles); ProjectYInventoryLayout.write(layout, buffer);
            ProjectYArmorStorage.write(armor, buffer);
            com.raidpack.inventory.ProjectYNvgStorage.write(nvg, buffer);
            ProjectYWeaponLoadout.write(weapons, buffer);
            buffer.writeBoolean(true); buffer.writeVarInt(container.getContainerSize()); buffer.writeBlockPos(pos); buffer.writeComponent(title);
            ProjectYInventoryMenu.writeLootData(buffer, false, false, null, LootContainerKind.CRATE);
        });
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void broken(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && ownerAt(level, event.getPos()) != null) event.setCanceled(true);
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void explosion(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel level) event.getAffectedBlocks().removeIf(pos -> ownerAt(level, pos) != null);
    }
    private static Container shipmentInventory(ServerPlayer player, BlockPos pos, UUID orderId) {
        return new com.raidpack.hideout.ShipmentContents(
                HideoutOrders.remaining(contents(player)),
                HideoutRules.MAX_ORDER_ITEMS, stacks -> {
                    HideoutOrders.saveRemaining(player, stacks);
                    if (stacks.stream().allMatch(ItemStack::isEmpty))
                        ModNetworking.sendToPlayer(player, DeliveryMapPacket.empty());
                }, () -> {
                    var order = contents(player);
                    var delivery = active(player);
                    return AgropromRaid.isActive(player) && order.hasUUID("Id") && order.getUUID("Id").equals(orderId)
                            && delivery.hasUUID("Order") && delivery.getUUID("Order").equals(orderId)
                            && player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) <= 64;
                });
    }
}
