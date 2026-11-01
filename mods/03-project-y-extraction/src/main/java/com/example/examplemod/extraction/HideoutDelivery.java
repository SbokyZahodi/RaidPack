package com.example.examplemod.extraction;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.LootBackpackEntity;
import com.example.examplemod.decor.DecorCrateStorage;
import com.example.examplemod.hideout.DeliveryMapPacket;
import com.example.examplemod.hideout.HideoutData;
import com.example.examplemod.hideout.HideoutOrders;
import com.example.examplemod.hideout.HideoutRadio;
import com.example.examplemod.hideout.HideoutService;
import com.example.examplemod.hideout.api.HideoutRaidEvent;
import com.example.examplemod.hideout.compat.ZcraftHideoutCompat;
import com.example.examplemod.inventory.*;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.region.ZoneRegionStore;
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
import net.minecraft.world.entity.player.Player;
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
    private static final int[][] SITES = {{-5260,2500},{-5470,2540},{-5300,2380},{-5150,2650},
            {-5490,2460},{-5240,2620},{-5400,2600},{-5080,2510}};
    private HideoutDelivery() { }
    private static BlockState crate(boolean radio) {
        var id = new ResourceLocation("zcraft_decorations", radio ? "sfz_yiliaoxiangzi" : "sfz_daxingwuqixiang");
        if (!ForgeRegistries.BLOCKS.containsKey(id)) return null;
        return HideoutService.oriented(ForgeRegistries.BLOCKS.getValue(id), Direction.NORTH);
    }
    public static BlockPos findLocation(ServerLevel level) {
        return findLocation(level, false);
    }
    public static BlockPos findRadioLocation(ServerLevel level) { return findLocation(level, true); }
    private static BlockPos findLocation(ServerLevel level, boolean radio) {
        BlockState state = crate(radio);
        if (state == null) return null;
        List<int[]> sites = new ArrayList<>(Arrays.asList(SITES));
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
                if (valid(level, pos, state)) return pos;
            }
        }
        return null;
    }
    private static boolean valid(ServerLevel level, BlockPos origin, BlockState state) {
        var regions = ZoneRegionStore.get(level);
        var raid = regions.find(AgropromRaid.RAID_BOUNDARY_ID).orElse(null);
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
    private static String key(ServerPlayer player, boolean radio) { return player.getUUID() + (radio ? ":radio" : ""); }
    private static CompoundTag active(ServerPlayer player, boolean radio) { return deliveries(player.serverLevel()).getCompound(key(player, radio)); }
    private static CompoundTag contents(ServerPlayer player, boolean radio) { return radio ? HideoutRadio.intel(player) : HideoutOrders.order(player); }
    private static boolean pending(ServerPlayer player, boolean radio) { return radio ? HideoutRadio.pending(player) : HideoutOrders.pending(player); }
    private record CargoOwner(UUID id, boolean radio) { }
    private static boolean matches(CompoundTag delivery, BlockPos pos) {
        ListTag cells = delivery.getList("Cells", Tag.TAG_LONG);
        for (Tag tag : cells) if (((net.minecraft.nbt.LongTag)tag).getAsLong() == pos.asLong()) return true;
        return false;
    }
    private static CargoOwner ownerAt(ServerLevel level, BlockPos pos) {
        var deliveries = deliveries(level);
        for (String id : deliveries.getAllKeys()) if (!deliveries.getCompound(id).hasUUID("Backpack")
                && matches(deliveries.getCompound(id), pos)) {
            boolean radio = id.endsWith(":radio");
            return new CargoOwner(UUID.fromString(radio ? id.substring(0, id.length() - 6) : id), radio);
        }
        return null;
    }
    @SubscribeEvent
    public static void lifecycle(HideoutRaidEvent event) {
        cleanup(event.player);
        if (!event.starting) {
            HideoutRadio.syncMap(event.player);
            return;
        }
        if (!AgropromRaid.location(event.player).id().equals("agroprom")) return;
        deploy(event.player, false);
        deploy(event.player, true);
    }
    private static void deploy(ServerPlayer player, boolean radio) {
        if (!pending(player, radio)) return;
        ServerLevel level = player.serverLevel();
        BlockState state = crate(radio);
        var order = contents(player, radio);
        BlockPos pos = BlockPos.of(order.getLong("Location"));
        if (state == null) return;
        if (!valid(level, pos, state)) {
            pos = findLocation(level, radio);
            if (pos == null) {
                if (!radio) ProjectYNotifications.event(player, com.example.examplemod.network.ShowNotificationPacket.Kind.DELIVERY, "Груз задерживается. Заказ сохранён.");
                return;
            }
            order.putLong("Location", pos.asLong());
        }
        List<BlockPos> cells = ZcraftHideoutCompat.cells(state, pos);
        CompoundTag delivery = new CompoundTag();
        delivery.putLong("Origin", pos.asLong()); delivery.putUUID("Order", order.getUUID("Id"));
        LootBackpackEntity backpack = radio ? ExampleMod.LOOT_BACKPACK.get().create(level) : null;
        if (radio && backpack == null) return;
        if (radio) {
            backpack.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
            backpack.setLootOwner(player.getUUID());
            backpack.setRadioStash();
            backpack.setCustomName(Component.literal("Радиосхрон"));
            delivery.putUUID("Backpack", backpack.getUUID());
        }
        ListTag saved = new ListTag(); cells.forEach(cell -> saved.add(net.minecraft.nbt.LongTag.valueOf(cell.asLong())));
        delivery.put("Cells", saved);
        // Persist cleanup ownership before placement, including interruption recovery.
        deliveries(level).put(key(player, radio), delivery);
        HideoutData.get(level).setDirty();
        try {
            if (radio) {
                if (!level.addFreshEntity(backpack)) throw new IllegalStateException("Backpack placement failed");
            } else {
                if (!level.setBlock(pos, state, 3)) throw new IllegalStateException("Crate placement failed");
                state.getBlock().setPlacedBy(level, pos, state, player, new ItemStack(state.getBlock()));
                DecorCrateStorage.get(level).markPlayerPlaced(pos);
            }
        } catch (RuntimeException failure) {
            cleanup(player, radio);
            if (!radio) ProjectYNotifications.event(player, com.example.examplemod.network.ShowNotificationPacket.Kind.DELIVERY, "Груз задерживается. Заказ сохранён.");
            return;
        }
        ModNetworking.sendToPlayer(player, new DeliveryMapPacket(true, level.dimension().location().toString(), pos, radio));
        if (!radio) ProjectYNotifications.event(player, com.example.examplemod.network.ShowNotificationPacket.Kind.DELIVERY, "Груз доставлен на Агропром.");
    }
    public static void cleanup(ServerPlayer player) {
        cleanup(player, false); cleanup(player, true);
    }
    private static void cleanup(ServerPlayer player, boolean radio) {
        ServerLevel level = player.server.getLevel(net.minecraft.world.level.Level.OVERWORLD);
        if (level == null) return;
        CompoundTag delivery = deliveries(level).getCompound(key(player, radio));
        if (!delivery.isEmpty()) {
            BlockPos origin = BlockPos.of(delivery.getLong("Origin"));
            if (radio && delivery.hasUUID("Backpack")) {
                level.getChunk(origin.getX() >> 4, origin.getZ() >> 4);
                var entity = level.getEntity(delivery.getUUID("Backpack"));
                if (entity instanceof LootBackpackEntity backpack && backpack.isRadioStash()) backpack.discard();
            }
            // Older saved deliveries used a medical crate; new radio deliveries own only an entity.
            for (Tag tag : radio && delivery.hasUUID("Backpack") ? new ListTag() : delivery.getList("Cells", Tag.TAG_LONG)) {
                BlockPos pos = BlockPos.of(((net.minecraft.nbt.LongTag)tag).getAsLong());
                BlockState state = level.getBlockState(pos);
                var id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
                // Only remove our crate/proxies; preserve any unrelated replacement after a crash.
                if (id != null && id.getNamespace().equals("zcraft_decorations")
                        && (id.getPath().equals(radio ? "sfz_yiliaoxiangzi" : "sfz_daxingwuqixiang")
                            || ZcraftHideoutCompat.proxyOf(level, pos, origin)))
                    level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
            if (!radio || !delivery.hasUUID("Backpack")) DecorCrateStorage.get(level).remove(origin);
            deliveries(level).remove(key(player, radio));
            HideoutData.get(level).setDirty();
        }
        ModNetworking.sendToPlayer(player, DeliveryMapPacket.empty(radio));
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            cleanup(player);
            HideoutRadio.syncMap(player);
        }
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer player)
                || event.getHand() != InteractionHand.MAIN_HAND) return;
        CargoOwner owner = ownerAt(level, event.getPos());
        if (owner == null) return;
        event.setCanceled(true); event.setCancellationResult(InteractionResult.SUCCESS);
        if (!owner.id.equals(player.getUUID()) || !AgropromRaid.isActive(player)) {
            ProjectYNotifications.notify(player, "Этот груз предназначен другому сталкеру."); return;
        }
        CompoundTag delivery = active(player, owner.radio);
        if (!pending(player, owner.radio)) return;
        BlockPos pos = BlockPos.of(delivery.getLong("Origin"));
        if (player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) > 64) return;
        openShipment(player, pos, delivery.getUUID("Order"), owner.radio);
    }
    public static void openRadioBackpack(ServerPlayer player, LootBackpackEntity backpack) {
        if (!player.getUUID().equals(backpack.getLootOwner()) || !AgropromRaid.isActive(player)) return;
        CompoundTag delivery = active(player, true);
        if (!pending(player, true) || !delivery.hasUUID("Backpack")
                || !delivery.getUUID("Backpack").equals(backpack.getUUID()) || !delivery.hasUUID("Order")) return;
        BlockPos pos = BlockPos.of(delivery.getLong("Origin"));
        if (player.distanceToSqr(backpack.position()) > 64) return;
        openShipment(player, pos, delivery.getUUID("Order"), true);
    }
    private static void openShipment(ServerPlayer player, BlockPos pos, UUID orderId, boolean radio) {
        Container container = shipmentInventory(player, pos, orderId, radio);
        int roubles = ProjectYCurrency.getRoubles(player);
        var layout = ProjectYInventoryLayout.loadFor(player);
        var armor = ProjectYArmorStorage.loadFor(player);
        var weapons = ProjectYWeaponLoadout.loadFor(player);
        Component title = Component.literal(radio ? "Радиосхрон" : "Заказ снаряжения");
        NetworkHooks.openScreen(player, new SimpleMenuProvider((id, inv, p) -> ProjectYInventoryMenu.serverLoot(
                id, inv, roubles, layout, armor, weapons, container, pos, title, false), title), buffer -> {
            buffer.writeVarInt(roubles); ProjectYInventoryLayout.write(layout, buffer);
            ProjectYArmorStorage.write(armor, buffer); ProjectYWeaponLoadout.write(weapons, buffer);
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
    private static Container shipmentInventory(ServerPlayer player, BlockPos pos, UUID orderId, boolean radio) {
        return new com.example.examplemod.hideout.ShipmentContents(
                HideoutOrders.remaining(contents(player, radio)),
                radio ? DecorCrateStorage.CRATE_SLOTS : com.example.examplemod.hideout.HideoutRules.MAX_ORDER_ITEMS, stacks -> {
                    if (radio) HideoutRadio.saveRemaining(player, stacks); else HideoutOrders.saveRemaining(player, stacks);
                    if (stacks.stream().allMatch(ItemStack::isEmpty))
                        ModNetworking.sendToPlayer(player, DeliveryMapPacket.empty(radio));
                }, () -> {
                    var order = contents(player, radio);
                    var delivery = active(player, radio);
                    return AgropromRaid.isActive(player) && order.hasUUID("Id") && order.getUUID("Id").equals(orderId)
                            && delivery.hasUUID("Order") && delivery.getUUID("Order").equals(orderId)
                            && player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) <= 64;
                });
    }
}
