package com.raidpack.hideout;

import com.raidpack.ExampleMod;
import com.raidpack.hideout.compat.ZcraftHideoutCompat;
import com.raidpack.inventory.BackpackInsertion;
import com.raidpack.inventory.ProjectYBackpackInventory;
import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.network.ModNetworking;
import com.raidpack.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Authoritative purchase and assembly. Conflicts leave existing furniture and money intact. */
public final class HideoutService {
    private static final int EQUIPMENT_VERSION = 2;
    private static final int BOARD_VERSION = 3;
    private static final int WORKSHOP_VERSION = 5;
    private static final int LAPTOP_VERSION = 3;
    private static final int MEDBAY_VERSION = 3;
    private static final Set<String> REMOVED_UPGRADES = Set.of("kitchen", "laboratory");
    private static final BlockPos LEGACY_KITCHEN = new BlockPos(-5363, 71, 2720);
    private static final BlockPos LEGACY_LAPTOP = new BlockPos(-5363, 71, 2727);

    public record Placement(BlockPos pos, BlockState state) { }
    private record SavedCell(BlockState state, CompoundTag entity) { }

    private HideoutService() { }

    public static boolean applicable(ServerLevel level) {
        if (level != level.getServer().overworld()) return false;
        var safe = ZoneRegionStore.get(level).find("safe_zone").orElse(null);
        return safe != null && safe.contains(level.dimension().location().toString(), HideoutLayout.BOARD);
    }

    public static CompoundTag state(ServerPlayer player) { return HideoutData.get(player.serverLevel()).player(player.getUUID()); }

    public static int level(ServerPlayer player, String station) {
        return HideoutProgression.level(state(player), station);
    }

    public static boolean isTier2Unlocked(ServerPlayer player) {
        return HideoutProgression.isTier2Unlocked(state(player));
    }

    public static void setTier2Unlocked(ServerPlayer player, boolean unlocked) {
        HideoutProgression.setTier2Unlocked(state(player), unlocked);
        HideoutData.get(player.serverLevel()).setDirty();
        syncNeeded(player);
    }

    public static void syncNeeded(ServerPlayer player) {
        if (!applicable(player.serverLevel()) || !owns(player)) {
            ModNetworking.sendToPlayer(player, new HideoutNeededSyncPacket(List.of(), isTier2Unlocked(player)));
            return;
        }
        CompoundTag st = state(player);
        ModNetworking.sendToPlayer(player, new HideoutNeededSyncPacket(
                HideoutProgression.neededForNextUpgrades(st),
                HideoutProgression.isTier2Unlocked(st)));
    }

    public static boolean owns(ServerPlayer player) {
        return HideoutData.get(player.serverLevel()).world().getString("Owner").equals(player.getUUID().toString());
    }

    public static void ensureBase(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (!applicable(level)) return;
        HideoutData data = HideoutData.get(level);
        CompoundTag world = data.world();
        if (!world.contains("Owner")) {
            resetCopiedEquipment(level);
            world.putString("Owner", player.getUUID().toString());
            data.setDirty();
        }
        if (!owns(player)) return;
        if (!world.getBoolean("MarkersRemoved")) {
            for (var reservation : HideoutLayout.SITES) {
                BlockPos pos = reservation.anchor();
                if (pos != null && level.getBlockState(pos).is(HideoutContent.MARKER.get()))
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
            if (level.getBlockState(HideoutLayout.LEGACY_WORKSHOP_MARKER).is(HideoutContent.MARKER.get()))
                level.setBlock(HideoutLayout.LEGACY_WORKSHOP_MARKER, Blocks.AIR.defaultBlockState(), 3);
            // Remove only obsolete marker records, never records belonging to installed equipment.
            ListTag cells = world.getList("Cells", Tag.TAG_COMPOUND);
            cells.removeIf(tag -> level.getBlockState(BlockPos.of(((CompoundTag) tag).getLong("Pos"))).isAir());
            world.putBoolean("MarkersRemoved", true);
            data.setDirty();
        }
        removeObsoleteStations(player, data);
        // Move the board first: its old anchor was inside the previous work area.
        CompoundTag versions = world.getCompound("EquipmentVersions");
        world.put("EquipmentVersions", versions);
        for (String kind : List.of("board", "workshop", "radio", "laptop", "medbay")) {
            if (!kind.equals("board") && HideoutProgression.level(state(player), kind) <= 0) continue;
            int version = equipmentVersion(kind);
            if (versions.getInt(kind) >= version) continue;
            try {
                List<Placement> plan = installation(kind);
                List<Placement> previous = legacyInstallation(level, kind);
                // The permanent board can be part of a newly copied baseline without its personal ledger.
                if (plan.stream().allMatch(p -> level.getBlockState(p.pos).equals(p.state))) {
                    removeEquipment(level, previous);
                    record(level, kind, ownedCells(level, plan));
                    versions.putInt(kind, version);
                    data.setDirty();
                    continue;
                }
                if (kind.equals("workshop") || kind.equals("laptop")) {
                    // The existing floor anchor (workbench or laptop desk) already fits. Keep it in
                    // the atomic replacement transaction when updating the companion unit or shelf.
                    var primary = plan.get(0);
                    if (level.getBlockState(primary.pos).equals(primary.state) && kind.equals(managedKind(level, primary.pos))) {
                        var replacement = new ArrayList<>(previous);
                        replacement.add(primary);
                        previous = replacement;
                    }
                } else if (kind.equals("medbay")) {
                    // The existing open medkit stays at its position and shares the atomic replacement
                    // transaction when swapping the legacy console for the aligned table and IV stand.
                    var kit = plan.get(1);
                    if (level.getBlockState(kit.pos).equals(kit.state) && kind.equals(managedKind(level, kit.pos))) {
                        var replacement = new ArrayList<>(previous);
                        replacement.add(kit);
                        previous = replacement;
                    }
                }
                Set<BlockPos> removable = ownedCells(level, previous);
                String error = installationError(level, kind, plan, removable);
                if (!error.isBlank()) {
                    if (kind.equals("board") && !previous.isEmpty() && player.tickCount < 100)
                        ExampleMod.LOGGER.warn("Cannot update shelter board for {}: {}",
                                player.getName().getString(), error);
                    continue; // A personal furnishing is never displaced for migration.
                }
                if (!assemble(kind, plan, previous, player)) continue;
                versions.putInt(kind, version);
                data.setDirty();
            } catch (IllegalStateException error) {
                // Keep both the purchased flag and the legacy object if a required mod is unavailable.
                if (player.tickCount == 100) ExampleMod.LOGGER.warn("Cannot update shelter equipment {}: {}", kind, error.getMessage());
            }
        }
    }

    private static int equipmentVersion(String kind) {
        return switch (kind) {
            case "board" -> BOARD_VERSION;
            case "workshop" -> WORKSHOP_VERSION;
            case "laptop" -> LAPTOP_VERSION;
            case "medbay" -> MEDBAY_VERSION;
            default -> EQUIPMENT_VERSION;
        };
    }

    /** Removes equipment, cells, scientist NPCs and saved flags from retired station types. */
    private static void removeObsoleteStations(ServerPlayer player, HideoutData data) {
        ServerLevel level = player.serverLevel();
        CompoundTag world = data.world();
        CompoundTag playerState = state(player);
        CompoundTag versions = world.getCompound("EquipmentVersions");
        boolean changed = com.raidpack.ai.trade.HideoutScientist.resetCopy(level) > 0;

        ListTag cells = world.getList("Cells", Tag.TAG_COMPOUND);
        List<BlockPos> removeAir = new ArrayList<>();
        for (int i = cells.size() - 1; i >= 0; i--) {
            CompoundTag cell = cells.getCompound(i);
            String kind = cell.getString("Kind");
            if (!REMOVED_UPGRADES.contains(kind)) continue;
            BlockPos pos = BlockPos.of(cell.getLong("Pos"));
            var blockKey = ForgeRegistries.BLOCKS.getKey(level.getBlockState(pos).getBlock());
            if ((cell.contains("Block") && cell.getString("Block").equals(String.valueOf(blockKey)))
                    || ZcraftHideoutCompat.isProxy(level, pos)) {
                removeAir.add(pos);
            }
            cells.remove(i);
            changed = true;
        }
        for (BlockPos pos : removeAir) {
            if (!level.getBlockState(pos).isAir()) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
        for (String legacy : List.of("kitchen", "laptop")) {
            List<Placement> old = retiredBlockInstallation(level, legacy);
            if (!old.isEmpty()) {
                removeEquipment(level, old);
                changed = true;
            }
        }
        for (String removed : REMOVED_UPGRADES) {
            if (playerState.contains(removed)) { playerState.remove(removed); changed = true; }
            if (versions.contains(removed)) { versions.remove(removed); changed = true; }
        }
        if (playerState.contains("KitchenRemaining")) { playerState.remove("KitchenRemaining"); changed = true; }
        if (changed) data.setDirty();
    }

    /** Personal ledger is excluded from templates. Reset recognizable fixed upgrades in a new copy. */
    private static void resetCopiedEquipment(ServerLevel level) {
        com.raidpack.ai.trade.HideoutScientist.resetCopy(level);
        for (String kind : HideoutRules.UPGRADES) {
            try {
                List<Placement> old = legacyInstallation(level, kind);
                if (!old.isEmpty()) removeEquipment(level, old);
                List<Placement> plan = installation(kind);
                if (plan.stream().allMatch(p -> level.getBlockState(p.pos).equals(p.state))) removeEquipment(level, plan);
            } catch (IllegalStateException error) {
                ExampleMod.LOGGER.warn("Cannot reset copied shelter equipment {}", kind, error);
            }
        }
        List<Placement> oldKitchen = retiredBlockInstallation(level, "kitchen");
        if (!oldKitchen.isEmpty()) removeEquipment(level, oldKitchen);
    }

    private static List<Placement> retiredBlockInstallation(ServerLevel level, String kind) {
        if (!kind.equals("kitchen") && !kind.equals("laptop")) return List.of();
        BlockPos anchor = kind.equals("kitchen") ? LEGACY_KITCHEN : LEGACY_LAPTOP;
        Block block = kind.equals("kitchen") ? HideoutContent.KITCHEN.get() : HideoutContent.LAPTOP.get();
        if (!level.getBlockState(anchor).is(block)) return List.of();
        return List.of(new Placement(anchor, level.getBlockState(anchor)));
    }

    /** Legacy registrations remain loadable until replacement or cleanup has succeeded. */
    private static List<Placement> legacyInstallation(ServerLevel level, String kind) {
        if (kind.equals("workshop")) {
            if (!ZcraftHideoutCompat.available()) return List.of();
            boolean ownerPresent = HideoutData.get(level).world().contains("Owner");
            List<Placement> previous = new ArrayList<>();
            previous.add(new Placement(HideoutLayout.LEGACY_WORKSHOP, decor(HideoutLayout.LEGACY_WORKSHOP_BLOCK, Direction.WEST)));
            previous.add(new Placement(HideoutLayout.PREVIOUS_WORKSHOP, decor(HideoutLayout.LEGACY_WORKSHOP_BLOCK, Direction.SOUTH)));
            for (var prop : HideoutLayout.RETIRED_WORKSHOP_DECOR) {
                if (!ownerPresent || kind.equals(managedKind(level, prop.pos())))
                    previous.add(new Placement(prop.pos(), decor(prop.block(), prop.facing())));
            }
            return previous.stream().filter(p -> level.getBlockState(p.pos).equals(p.state)
                    && (!ownerPresent || kind.equals(managedKind(level, p.pos)))).toList();
        }
        if (kind.equals("laptop")) {
            List<Placement> result = new ArrayList<>(retiredBlockInstallation(level, kind));
            if (ZcraftHideoutCompat.available()) {
                boolean ownerPresent = HideoutData.get(level).world().contains("Owner");
                BlockState previousPc = decor(HideoutLayout.PREVIOUS_LAPTOP_BLOCK, Direction.NORTH);
                if (level.getBlockState(HideoutLayout.LAPTOP_UNIT).equals(previousPc)
                        && (!ownerPresent || kind.equals(managedKind(level, HideoutLayout.LAPTOP_UNIT)))) {
                    result.add(new Placement(HideoutLayout.LAPTOP_UNIT, previousPc));
                    BlockState desk = decor(HideoutLayout.LAPTOP_DESK_BLOCK, Direction.NORTH);
                    if (!ownerPresent && level.getBlockState(HideoutLayout.LAPTOP_DESK).equals(desk)) {
                        result.add(new Placement(HideoutLayout.LAPTOP_DESK, desk));
                    }
                }
            }
            return result;
        }
        if (kind.equals("medbay")) {
            if (!ZcraftHideoutCompat.available()) return List.of();
            boolean ownerPresent = HideoutData.get(level).world().contains("Owner");
            List<Placement> result = new ArrayList<>();
            BlockState previousDesk = decor(HideoutLayout.PREVIOUS_MEDBAY_BLOCK, Direction.EAST);
            if (level.getBlockState(HideoutLayout.MEDBAY).equals(previousDesk)
                    && (!ownerPresent || kind.equals(managedKind(level, HideoutLayout.MEDBAY)))) {
                result.add(new Placement(HideoutLayout.MEDBAY, previousDesk));
                BlockState kit = decor(HideoutLayout.MEDBAY_KIT_BLOCK, Direction.EAST);
                if (!ownerPresent && level.getBlockState(HideoutLayout.MEDBAY_KIT).equals(kit)) {
                    result.add(new Placement(HideoutLayout.MEDBAY_KIT, kit));
                }
            }
            return result;
        }
        if (kind.equals("board")) {
            List<Placement> result = new ArrayList<>();
            if (level.getBlockState(HideoutLayout.LEGACY_BOARD).is(HideoutContent.BOARD.get()))
                result.add(new Placement(HideoutLayout.LEGACY_BOARD, level.getBlockState(HideoutLayout.LEGACY_BOARD)));
            try {
                BlockState poster = decor("sfz_heibanbao_2", Direction.SOUTH);
                if (level.getBlockState(HideoutLayout.LEGACY_WALL_BOARD).equals(poster))
                    result.add(new Placement(HideoutLayout.LEGACY_WALL_BOARD, poster));
            } catch (IllegalStateException ignored) { }
            return result;
        }
        return retiredBlockInstallation(level, kind);
    }

    public static String managedKind(ServerLevel level, BlockPos pos) {
        if (level.getBlockState(pos).isAir()) return "";
        ListTag cells = HideoutData.get(level).world().getList("Cells", Tag.TAG_COMPOUND);
        for (int i = 0; i < cells.size(); i++) {
            CompoundTag cell = cells.getCompound(i);
            if (cell.getLong("Pos") == pos.asLong()) {
                var block = ForgeRegistries.BLOCKS.getKey(level.getBlockState(pos).getBlock());
                if (cell.contains("Block") && !cell.getString("Block").equals(String.valueOf(block))) return "";
                return cell.getString("Kind");
            }
        }
        return "";
    }

    public static boolean managed(ServerLevel level, BlockPos pos) { return !managedKind(level, pos).isEmpty(); }

    private static void record(ServerLevel level, String kind, Set<BlockPos> positions) {
        HideoutData data = HideoutData.get(level);
        ListTag cells = data.world().getList("Cells", Tag.TAG_COMPOUND);
        cells.removeIf(tag -> kind.equals(((CompoundTag) tag).getString("Kind")));
        data.world().put("Cells", cells);
        for (BlockPos pos : positions) {
            CompoundTag cell = new CompoundTag();
            cell.putLong("Pos", pos.asLong());
            cell.putString("Kind", kind);
            cell.putString("Block", String.valueOf(ForgeRegistries.BLOCKS.getKey(level.getBlockState(pos).getBlock())));
            cells.add(cell);
        }
        data.setDirty();
    }

    public static boolean access(ServerPlayer player, String kind, BlockPos pos) {
        if (!applicable(player.serverLevel()) || !owns(player) || com.raidpack.extraction.AgropromRaid.isActive(player)
                || !player.isAlive() || player.isSpectator()
                || player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) > 36
                || !kind.equals(managedKind(player.serverLevel(), pos))) return false;
        try {
            if (kind.equals("workshop")) {
                var level = player.serverLevel();
                if (level.getBlockState(HideoutLayout.WORKSHOP).is(HideoutContent.WORKSHOP.get())
                        && hitsFurniture(level, pos, HideoutLayout.WORKSHOP)) return true;
                return legacyInstallation(level, kind).stream().anyMatch(p ->
                        (p.pos.equals(HideoutLayout.LEGACY_WORKSHOP) || p.pos.equals(HideoutLayout.PREVIOUS_WORKSHOP))
                                && hitsFurniture(level, pos, p.pos));
            }
            return !HideoutLayout.equipment(kind).isEmpty() && (installation(kind).stream().allMatch(p -> player.serverLevel().getBlockState(p.pos).equals(p.state))
                    || !legacyInstallation(player.serverLevel(), kind).isEmpty());
        } catch (IllegalStateException unavailable) { return false; }
    }

    private static boolean hitsFurniture(ServerLevel level, BlockPos pos, BlockPos anchor) {
        return pos.equals(anchor) || ZcraftHideoutCompat.proxyOf(level, pos, anchor);
    }

    public static List<Placement> installation(String kind) {
        return HideoutLayout.equipment(kind).stream()
                .map(p -> new Placement(p.pos(), ZcraftHideoutCompat.state(p.block(), p.facing()))).toList();
    }

    private static BlockState decor(String id, Direction facing) {
        return ZcraftHideoutCompat.state(id, facing);
    }

    public static BlockState oriented(Block block, Direction facing) {
        BlockState state = block.defaultBlockState();
        return state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                ? state.setValue(BlockStateProperties.HORIZONTAL_FACING, facing) : state;
    }

    public static String installationError(ServerPlayer player, String id) {
        if (!HideoutRules.UPGRADES.contains(id)) return "g2.hideout.upgrade_unavailable";
        if (state(player).getBoolean(id)) return "g2.hideout.already_installed";
        try { return installationError(player.serverLevel(), id, installation(id), Set.of()); }
        catch (IllegalStateException error) { return error.getMessage(); }
    }

    private static String installationError(ServerLevel level, String id, List<Placement> plan, Set<BlockPos> removable) {
        var area = HideoutLayout.site(id);
        Set<BlockPos> required = new LinkedHashSet<>();
        for (Placement p : plan) required.addAll(ZcraftHideoutCompat.occupiedCells(p.state, p.pos));
        required.addAll(HideoutFootprint.cells(HideoutLayout.occupants(id)));
        // Furniture beside or above the actual model does not obstruct a purchase.
        for (BlockPos pos : required) {
            if (!level.getBlockState(pos).isAir() && !removable.contains(pos))
                return "g2.hideout.obstructed\u0001" + obstructionLabelKey(level, pos);
        }
        Set<BlockPos> occupied = new LinkedHashSet<>();
        for (Placement p : plan) {
            var equipment = HideoutLayout.equipment(id).stream().filter(e -> e.pos().equals(p.pos)).findFirst().orElseThrow();
            var visual = ZcraftHideoutCompat.bounds(p.state, p.pos);
            // JSON quarter-turn rotations can leave tiny floating point residues on cell boundaries.
            var limit = area.bounds().inflate(1.0e-6);
            if (visual.minX < limit.minX || visual.maxX > limit.maxX || visual.minY < limit.minY
                    || visual.maxY > limit.maxY || visual.minZ < limit.minZ || visual.maxZ > limit.maxZ)
                return "g2.hideout.out_of_area";
            for (BlockPos cell : ZcraftHideoutCompat.cells(p.state, p.pos)) {
                if (!occupied.add(cell)) return "g2.hideout.overlap";
                BlockPos support = cell.below();
                if (equipment.mount() == HideoutLayout.Mount.FLOOR && cell.getY() == p.pos.getY()
                        && !level.getBlockState(support).isFaceSturdy(level, support, Direction.UP))
                    return "g2.hideout.no_support";
            }
            if (equipment.mount() == HideoutLayout.Mount.TABLE && plan.stream().filter(other -> other != p)
                    .noneMatch(other -> HideoutSupports.onSurface(ZcraftHideoutCompat.modelBoxes(p.state, p.pos),
                            ZcraftHideoutCompat.modelBoxes(other.state, other.pos)))) return "g2.hideout.no_tabletop";
            if (equipment.mount() == HideoutLayout.Mount.WALL) {
                BlockPos wall = p.pos.relative(equipment.facing().getOpposite());
                if (!level.getBlockState(wall).isFaceSturdy(level, wall, equipment.facing())) return "g2.hideout.no_wall";
            }
            if (!level.getEntities(null, visual).isEmpty()) return "g2.hideout.step_away";
        }
        return "";
    }

    private static String obstructionLabelKey(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (ZcraftHideoutCompat.isProxy(level, pos)) {
            try {
                BlockPos origin = ZcraftHideoutCompat.proxyOrigin(level, pos);
                if (origin != null && !level.getBlockState(origin).isAir()) {
                    state = level.getBlockState(origin);
                } else {
                    return "g2.hideout.obstructed_furniture";
                }
            } catch (IllegalStateException ignored) {
                return "g2.hideout.obstructed_furniture";
            }
        }
        String descId = state.getBlock().getDescriptionId();
        if (descId.endsWith(".collision_proxy")) return "g2.hideout.obstructed_furniture";
        return descId;
    }

    private static Set<BlockPos> ownedCells(ServerLevel level, List<Placement> plan) {
        Set<BlockPos> result = new LinkedHashSet<>();
        for (Placement p : plan) {
            if (!level.getBlockState(p.pos).equals(p.state)) continue;
            result.add(p.pos);
            for (BlockPos cell : ZcraftHideoutCompat.cells(p.state, p.pos))
                if (ZcraftHideoutCompat.proxyOf(level, cell, p.pos)) result.add(cell);
        }
        return result;
    }

    private static void removeEquipment(ServerLevel level, List<Placement> plan) {
        Set<BlockPos> cells = ownedCells(level, plan);
        for (Placement p : plan) if (level.getBlockState(p.pos).equals(p.state)) level.setBlock(p.pos, Blocks.AIR.defaultBlockState(), 3);
        for (BlockPos pos : cells) if (ZcraftHideoutCompat.isProxy(level, pos)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
    }

    /** Snapshot block entities as well as states: a failed replacement must restore the proxy origins. */
    private static boolean assemble(String kind, List<Placement> plan, List<Placement> previous, ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        Set<BlockPos> touched = ownedCells(level, previous);
        for (Placement p : plan) touched.addAll(ZcraftHideoutCompat.cells(p.state, p.pos));
        Map<BlockPos, SavedCell> originals = new LinkedHashMap<>();
        for (BlockPos pos : touched) {
            var entity = level.getBlockEntity(pos);
            originals.put(pos, new SavedCell(level.getBlockState(pos), entity == null ? null : entity.saveWithFullMetadata()));
        }
        try {
            removeEquipment(level, previous);
            for (Placement p : plan) {
                if (!level.setBlock(p.pos, p.state, 3)) throw new IllegalStateException("Cannot place equipment");
                p.state.getBlock().setPlacedBy(level, p.pos, p.state, player, new ItemStack(p.state.getBlock()));
            }
            for (Placement p : plan) if (!level.getBlockState(p.pos).equals(p.state)) throw new IllegalStateException("Equipment anchor changed");
            record(level, kind, ownedCells(level, plan));
            return true;
        } catch (RuntimeException error) {
            removeEquipment(level, plan);
            originals.forEach((pos, saved) -> level.setBlock(pos, saved.state, 3));
            originals.forEach((pos, saved) -> {
                var entity = level.getBlockEntity(pos);
                if (entity != null && saved.entity != null) { entity.load(saved.entity); entity.setChanged(); }
            });
            ExampleMod.LOGGER.warn("Shelter equipment replacement rolled back: {}", kind, error);
            return false;
        }
    }

    public static String purchase(ServerPlayer player, String id) {
        String problem = installationError(player, id);
        if (!problem.isBlank()) return problem;
        int price = HideoutRules.price(id);
        if (ProjectYCurrency.getRoubles(player) < price) return "g2.hideout.not_enough_roubles";
        if (!assemble(id, installation(id), List.of(), player)) return "g2.hideout.install_failed_refunded";
        HideoutProgression.setLevel(state(player), id, 1);
        if (id.equals("radio")) HideoutRadio.purchase(player);
        var data = HideoutData.get(player.serverLevel());
        var versions = data.world().getCompound("EquipmentVersions");
        versions.putInt(id, equipmentVersion(id));
        data.world().put("EquipmentVersions", versions);
        ProjectYCurrency.addRoubles(player, -price);
        data.setDirty();
        syncNeeded(player);
        return "";
    }

    /** Deposits matching items from the backpack into the station's next upgrade stage. */
    public static String contribute(ServerPlayer player, String argument) {
        if (argument == null || argument.isBlank()) return "g2.hideout.upgrade_unavailable";
        int sep = argument.indexOf(':');
        String station = sep < 0 ? argument : argument.substring(0, sep);
        String onlyItem = sep < 0 ? "" : argument.substring(sep + 1);
        if (!HideoutRules.UPGRADES.contains(station)) return "g2.hideout.upgrade_unavailable";
        CompoundTag st = state(player);
        int current = HideoutProgression.level(st, station);
        if (current <= 0 || current >= HideoutProgression.MAX_LEVEL) return "g2.hideout.upgrade_unavailable";
        HideoutProgression.Stage next = HideoutProgression.nextStage(station, current);
        if (next == null) return "g2.hideout.upgrade_unavailable";

        var backpack = ProjectYBackpackInventory.of(player);
        int activeSlot = ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
        int totalTaken = 0;

        for (HideoutProgression.Requirement req : next.items()) {
            if (!onlyItem.isBlank() && !req.itemId().equals(onlyItem)) continue;
            int have = HideoutProgression.contributed(st, station, next.level(), req.itemId());
            int remaining = req.count() - have;
            if (remaining <= 0) continue;
            int taken = takeFromBackpack(backpack, activeSlot, req.itemId(), remaining);
            if (taken > 0) {
                HideoutProgression.setContributed(st, station, next.level(), req.itemId(), have + taken);
                totalTaken += taken;
            }
        }
        if (totalTaken <= 0) return "g2.hideout.no_matching_resources";
        HideoutData.get(player.serverLevel()).setDirty();
        backpack.setChanged();
        player.inventoryMenu.broadcastChanges();
        syncNeeded(player);
        return "";
    }

    /** Advances a station to its next level once all required items are contributed and roubles suffice. */
    public static String upgrade(ServerPlayer player, String station) {
        if (!HideoutRules.UPGRADES.contains(station)) return "g2.hideout.upgrade_unavailable";
        CompoundTag st = state(player);
        int current = HideoutProgression.level(st, station);
        if (current <= 0) return purchase(player, station);
        if (current >= HideoutProgression.MAX_LEVEL) return "g2.hideout.max_level";
        HideoutProgression.Stage next = HideoutProgression.nextStage(station, current);
        if (next == null) return "g2.hideout.upgrade_unavailable";
        if (!HideoutProgression.itemsComplete(st, next)) return "g2.hideout.missing_resources";
        if (ProjectYCurrency.getRoubles(player) < next.roubles()) return "g2.hideout.not_enough_roubles";
        ProjectYCurrency.addRoubles(player, -next.roubles());
        HideoutProgression.setLevel(st, station, next.level());
        HideoutProgression.clearStageProgress(st, station, next.level());
        HideoutData.get(player.serverLevel()).setDirty();
        if (station.equals("radio")) HideoutRadio.sync(player);
        syncNeeded(player);
        return "";
    }

    /** Crafts one specialized storage block into the player's backpack from roubles + loot materials. */
    public static String craftStorage(ServerPlayer player, String recipeId) {
        HideoutProgression.StorageRecipe recipe = HideoutProgression.storage(recipeId);
        if (recipe == null) return "g2.hideout.upgrade_unavailable";
        if (level(player, "workshop") < recipe.requiredWorkshopLevel()) {
            return "g2.hideout.requires_workshop_level\u0001" + HideoutProgression.roman(recipe.requiredWorkshopLevel());
        }
        if (ProjectYCurrency.getRoubles(player) < recipe.roubles()) return "g2.hideout.not_enough_roubles";
        Item outputItem = ForgeRegistries.ITEMS.getValue(new ResourceLocation(recipe.blockId()));
        if (outputItem == null || outputItem == Items.AIR) return "g2.hideout.upgrade_unavailable";

        var backpack = ProjectYBackpackInventory.of(player);
        int activeSlot = ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
        for (HideoutProgression.Requirement req : recipe.items()) {
            if (countInBackpack(backpack, activeSlot, req.itemId()) < req.count()) {
                return "g2.hideout.missing_resources";
            }
        }
        Map<Integer, ItemStack> backup = new LinkedHashMap<>();
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            backup.put(i, backpack.getItem(i).copy());
        }
        for (HideoutProgression.Requirement req : recipe.items()) {
            int taken = takeFromBackpack(backpack, activeSlot, req.itemId(), req.count());
            if (taken < req.count()) {
                restoreBackpack(backpack, backup);
                return "g2.hideout.missing_resources";
            }
        }
        BackpackInsertion insertion = BackpackInsertion.prepare(player, List.of(new ItemStack(outputItem)));
        if (insertion == null) {
            restoreBackpack(backpack, backup);
            return "g2.hideout.backpack_full";
        }
        insertion.commit(player);
        ProjectYCurrency.addRoubles(player, -recipe.roubles());
        backpack.setChanged();
        player.inventoryMenu.broadcastChanges();
        return "";
    }

    /** Deposits matching intel from backpack into the permanent T2 route scouting stage. */
    public static String contributeTier2Route(ServerPlayer player, String onlyItem) {
        CompoundTag st = state(player);
        if (HideoutProgression.isTier2Unlocked(st)) return "g2.routes.already_unlocked";
        var backpack = ProjectYBackpackInventory.of(player);
        int activeSlot = ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
        int totalTaken = 0;
        for (HideoutProgression.Requirement req : HideoutProgression.TIER2_ROUTE_STAGE.items()) {
            if (onlyItem != null && !onlyItem.isBlank() && !req.itemId().equals(onlyItem)) continue;
            int have = HideoutProgression.contributed(st, HideoutProgression.TIER2_ROUTE_STATION, 1, req.itemId());
            int remaining = req.count() - have;
            if (remaining <= 0) continue;
            int taken = takeFromBackpack(backpack, activeSlot, req.itemId(), remaining);
            if (taken > 0) {
                HideoutProgression.setContributed(st, HideoutProgression.TIER2_ROUTE_STATION, 1, req.itemId(), have + taken);
                totalTaken += taken;
            }
        }
        if (totalTaken <= 0) return "g2.hideout.no_matching_resources";
        HideoutData.get(player.serverLevel()).setDirty();
        backpack.setChanged();
        player.inventoryMenu.broadcastChanges();
        syncNeeded(player);
        return "";
    }

    /** Permanently unlocks Tier 2 deployment once Radio II + intel + roubles are ready; grants 1 starter North Trail Map. */
    public static String unlockTier2Route(ServerPlayer player) {
        CompoundTag st = state(player);
        if (HideoutProgression.isTier2Unlocked(st)) return "g2.routes.already_unlocked";
        if (HideoutProgression.level(st, "radio") < HideoutProgression.TIER2_REQUIRED_RADIO_LEVEL) {
            return "g2.routes.requires_radio_level\u0001" + HideoutProgression.roman(HideoutProgression.TIER2_REQUIRED_RADIO_LEVEL);
        }
        HideoutProgression.Stage stage = HideoutProgression.TIER2_ROUTE_STAGE;
        if (!HideoutProgression.itemsComplete(st, stage)) return "g2.hideout.missing_resources";
        if (ProjectYCurrency.getRoubles(player) < stage.roubles()) return "g2.hideout.not_enough_roubles";
        BackpackInsertion insertion = BackpackInsertion.prepare(player, List.of(new ItemStack(ExampleMod.TIER2_PASS.get())));
        if (insertion == null) return "g2.hideout.backpack_full";
        ProjectYCurrency.addRoubles(player, -stage.roubles());
        HideoutProgression.setTier2Unlocked(st, true);
        HideoutProgression.clearStageProgress(st, HideoutProgression.TIER2_ROUTE_STATION, 1);
        insertion.commit(player);
        HideoutData.get(player.serverLevel()).setDirty();
        ProjectYBackpackInventory.of(player).setChanged();
        player.inventoryMenu.broadcastChanges();
        syncNeeded(player);
        return "";
    }

    /** Executes one abroad barter order via the hideout laptop terminal. */
    public static String executeLaptopBarter(ServerPlayer player, String recipeId) {
        HideoutProgression.BarterRecipe recipe = HideoutProgression.barter(recipeId);
        if (recipe == null) return "g2.hideout.upgrade_unavailable";
        if (level(player, "laptop") < recipe.requiredLaptopLevel()) {
            return "g2.laptop.requires_level\u0001" + HideoutProgression.roman(recipe.requiredLaptopLevel());
        }
        if (recipe.roubles() > 0 && ProjectYCurrency.getRoubles(player) < recipe.roubles()) {
            return "g2.hideout.not_enough_roubles";
        }
        Item outputItem = ForgeRegistries.ITEMS.getValue(new ResourceLocation(recipe.outputItemId()));
        if (outputItem == null || outputItem == Items.AIR) return "g2.hideout.upgrade_unavailable";

        var backpack = ProjectYBackpackInventory.of(player);
        int activeSlot = ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
        for (HideoutProgression.Requirement req : recipe.items()) {
            if (countInBackpack(backpack, activeSlot, req.itemId()) < req.count()) {
                return "g2.hideout.missing_resources";
            }
        }
        Map<Integer, ItemStack> backup = new LinkedHashMap<>();
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            backup.put(i, backpack.getItem(i).copy());
        }
        for (HideoutProgression.Requirement req : recipe.items()) {
            int taken = takeFromBackpack(backpack, activeSlot, req.itemId(), req.count());
            if (taken < req.count()) {
                restoreBackpack(backpack, backup);
                return "g2.hideout.missing_resources";
            }
        }
        ItemStack reward = HideoutProgression.RARE_ARTEFACT_PACK_ITEM_ID.equals(recipe.outputItemId())
                ? com.raidpack.ai.events.AnomalousContainerItem.sealedRarePack(player.serverLevel())
                : new ItemStack(outputItem, recipe.outputCount());
        BackpackInsertion insertion = BackpackInsertion.prepare(player, List.of(reward));
        if (insertion == null) {
            restoreBackpack(backpack, backup);
            return "g2.hideout.backpack_full";
        }
        insertion.commit(player);
        if (recipe.roubles() > 0) ProjectYCurrency.addRoubles(player, -recipe.roubles());
        backpack.setChanged();
        player.inventoryMenu.broadcastChanges();
        player.serverLevel().playSound(null, player.blockPosition(), ExampleMod.UI_CONFIRM.get(),
                net.minecraft.sounds.SoundSource.PLAYERS, 0.75F, 1.05F);
        return "";
    }

    /**
     * Instant post-raid rehabilitation and decontamination at the hideout medbay (no drug synthesis).
     * Lvl I: full HP heal + remove harmful effects + extinguish fire.
     * Lvl II: also full 4-channel contamination scrub + toxicity clear + hunger/saturation restore.
     * Lvl III: also applies a 5-minute pre-raid prophylaxis effect (+15% healing, -5% incoming damage).
     */
    public static String rehabilitateAtMedbay(ServerPlayer player) {
        int medbayLevel = level(player, "medbay");
        if (medbayLevel <= 0) return "g2.medbay.not_installed";
        if (!player.isAlive() || com.raidpack.extraction.AgropromRaid.isActive(player)) {
            return "g2.hideout.upgrade_unavailable";
        }
        boolean treated = false;
        if (player.getHealth() < player.getMaxHealth()) {
            player.setHealth(player.getMaxHealth());
            treated = true;
        }
        if (player.isOnFire()) {
            player.clearFire();
            treated = true;
        }
        List<net.minecraft.world.effect.MobEffect> harmful = new ArrayList<>();
        for (var inst : player.getActiveEffects()) {
            if (inst.getEffect().getCategory() == net.minecraft.world.effect.MobEffectCategory.HARMFUL) {
                harmful.add(inst.getEffect());
            }
        }
        for (var eff : harmful) {
            player.removeEffect(eff);
            treated = true;
        }
        if (medbayLevel >= 2) {
            var inf = com.raidpack.infection.PlayerInfections.get(player);
            if (inf.bio() > 0 || inf.thermal() > 0 || inf.radiation() > 0 || inf.psi() > 0) {
                com.raidpack.infection.PlayerInfections.drainAll(player, 10_000);
                treated = true;
            }
            if (com.raidpack.infection.PlayerToxicity.get(player) > 0) {
                com.raidpack.infection.PlayerToxicity.clear(player);
                com.raidpack.infection.PlayerInfections.sync(player);
                treated = true;
            }
            var food = player.getFoodData();
            if (food.getFoodLevel() < 20 || food.getSaturationLevel() < 10.0F) {
                food.setFoodLevel(20);
                food.setSaturation(12.0F);
                treated = true;
            }
        }
        if (medbayLevel >= 3) {
            int duration = com.raidpack.medical.MedicalEffects.PROPHYLAXIS_DURATION_TICKS;
            var prophylaxis = com.raidpack.medical.MedicalEffects.PROPHYLAXIS.get();
            var cur = player.getEffect(prophylaxis);
            boolean hadLegacy = player.removeEffect(com.raidpack.medical.HideoutMealEffects.RECOVERY.get());
            hadLegacy |= player.removeEffect(com.raidpack.medical.HideoutMealEffects.HEARTY.get());
            if (hadLegacy || cur == null || cur.getDuration() < duration - 200) {
                player.addEffect(new net.minecraft.world.effect.MobEffectInstance(prophylaxis, duration, 0, false, false, true));
                treated = true;
            }
        }
        if (!treated) {
            return "g2.medbay.already_healthy";
        }
        player.serverLevel().playSound(null, player.blockPosition(), ExampleMod.UI_CONFIRM.get(),
                net.minecraft.sounds.SoundSource.PLAYERS, 0.70F, 1.15F);
        return "";
    }

    /** Crafts one medical injector at the hideout medbay (Tier II+) from backpack ingredients. */
    public static String craftMedicine(ServerPlayer player, String recipeId) {
        HideoutProgression.MedicalRecipe recipe = HideoutProgression.medicalCraft(recipeId);
        if (recipe == null) return "g2.hideout.upgrade_unavailable";
        if (level(player, "medbay") < recipe.requiredMedbayLevel()) {
            return "g2.medbay.craft_requires_level";
        }
        if (recipe.roubles() > 0 && ProjectYCurrency.getRoubles(player) < recipe.roubles()) {
            return "g2.hideout.not_enough_roubles";
        }
        Item outputItem = ForgeRegistries.ITEMS.getValue(new ResourceLocation(recipe.outputItemId()));
        if (outputItem == null || outputItem == Items.AIR) return "g2.hideout.upgrade_unavailable";

        var backpack = ProjectYBackpackInventory.of(player);
        int activeSlot = ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
        for (HideoutProgression.Requirement req : recipe.items()) {
            if (countInBackpack(backpack, activeSlot, req.itemId()) < req.count()) {
                return "g2.hideout.missing_resources";
            }
        }
        Map<Integer, ItemStack> backup = new LinkedHashMap<>();
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            backup.put(i, backpack.getItem(i).copy());
        }
        for (HideoutProgression.Requirement req : recipe.items()) {
            int taken = takeFromBackpack(backpack, activeSlot, req.itemId(), req.count());
            if (taken < req.count()) {
                restoreBackpack(backpack, backup);
                return "g2.hideout.missing_resources";
            }
        }
        ItemStack result = new ItemStack(outputItem, recipe.outputCount());
        BackpackInsertion insertion = BackpackInsertion.prepare(player, List.of(result));
        if (insertion == null) {
            restoreBackpack(backpack, backup);
            return "g2.hideout.backpack_full";
        }
        insertion.commit(player);
        if (recipe.roubles() > 0) ProjectYCurrency.addRoubles(player, -recipe.roubles());
        backpack.setChanged();
        player.inventoryMenu.broadcastChanges();
        player.serverLevel().playSound(null, player.blockPosition(), ExampleMod.UI_CONFIRM.get(),
                net.minecraft.sounds.SoundSource.PLAYERS, 0.75F, 1.1F);
        return "";
    }

    /** Assembles one custom modular field medkit from 2..4 distinct medical consumables at Medbay Tier II+. */
    public static String craftCustomMedkit(ServerPlayer player, String rawComponents) {
        int medbayLevel = level(player, "medbay");
        List<String> ids = new ArrayList<>();
        if (rawComponents != null && !rawComponents.isBlank()) {
            for (String token : rawComponents.split(",")) {
                String trimmed = token.trim();
                if (!trimmed.isEmpty()) ids.add(trimmed);
            }
        }
        String err = com.raidpack.medical.CustomMedkitRules.validate(ids, medbayLevel);
        if (!err.isBlank()) return err;

        var backpack = ProjectYBackpackInventory.of(player);
        int activeSlot = ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
        for (String id : ids) {
            if (countInBackpack(backpack, activeSlot, id) < 1) {
                return "g2.hideout.missing_resources";
            }
        }
        Map<Integer, ItemStack> backup = new LinkedHashMap<>();
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            backup.put(i, backpack.getItem(i).copy());
        }
        for (String id : ids) {
            int taken = takeFromBackpack(backpack, activeSlot, id, 1);
            if (taken < 1) {
                restoreBackpack(backpack, backup);
                return "g2.hideout.missing_resources";
            }
        }
        ItemStack kit = com.raidpack.medical.CustomMedkitItem.create(ids);
        BackpackInsertion insertion = BackpackInsertion.prepare(player, List.of(kit));
        if (insertion == null) {
            restoreBackpack(backpack, backup);
            return "g2.hideout.backpack_full";
        }
        insertion.commit(player);
        backpack.setChanged();
        player.inventoryMenu.broadcastChanges();
        player.serverLevel().playSound(null, player.blockPosition(), ExampleMod.UI_CONFIRM.get(),
                net.minecraft.sounds.SoundSource.PLAYERS, 0.75F, 1.1F);
        return "";
    }

    /** True when the player has anything the installed medbay can heal, scrub or stabilize. */
    public static boolean needsMedbayTreatment(ServerPlayer player) {
        int medbayLevel = level(player, "medbay");
        if (medbayLevel <= 0 || !player.isAlive()) return false;
        if (player.getHealth() < player.getMaxHealth() || player.isOnFire()) return true;
        for (var inst : player.getActiveEffects()) {
            if (inst.getEffect().getCategory() == net.minecraft.world.effect.MobEffectCategory.HARMFUL) return true;
        }
        if (medbayLevel >= 2) {
            var inf = com.raidpack.infection.PlayerInfections.get(player);
            if (inf.bio() > 0 || inf.thermal() > 0 || inf.radiation() > 0 || inf.psi() > 0) return true;
            if (com.raidpack.infection.PlayerToxicity.get(player) > 0) return true;
            if (player.getFoodData().getFoodLevel() < 20 || player.getFoodData().getSaturationLevel() < 10.0F) return true;
        }
        if (medbayLevel >= 3) {
            int threshold = com.raidpack.medical.MedicalEffects.PROPHYLAXIS_DURATION_TICKS - 200;
            var prophylaxis = player.getEffect(com.raidpack.medical.MedicalEffects.PROPHYLAXIS.get());
            if (prophylaxis == null || prophylaxis.getDuration() < threshold) return true;
        }
        return false;
    }

    /** Counts North Trail Maps (T2) carried anywhere by the player (hands, backpack or inventory). */
    public static int countTier2Passes(net.minecraft.world.entity.player.Player player) {
        if (player == null) return 0;
        Item passItem = ExampleMod.TIER2_PASS.get();
        int total = 0;
        ItemStack main = player.getMainHandItem();
        if (main.is(passItem)) total += main.getCount();
        ItemStack off = player.getOffhandItem();
        if (off.is(passItem)) total += off.getCount();
        var backpack = ProjectYBackpackInventory.of(player);
        for (int i = 0; i < ProjectYBackpackInventory.SLOT_COUNT; i++) {
            ItemStack s = backpack.getItem(i);
            if (s.is(passItem) && s != main) total += s.getCount();
        }
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.is(passItem) && s != main && s != off) total += s.getCount();
        }
        return total;
    }

    /** Consumes one North Trail Map (T2) from hands, backpack or inventory; returns false if none present. */
    public static boolean consumeTier2Pass(ServerPlayer player) {
        if (player == null) return false;
        Item passItem = ExampleMod.TIER2_PASS.get();
        ItemStack main = player.getMainHandItem();
        if (main.is(passItem)) {
            main.shrink(1);
            player.inventoryMenu.broadcastChanges();
            return true;
        }
        var backpack = ProjectYBackpackInventory.of(player);
        for (int i = 0; i < ProjectYBackpackInventory.SLOT_COUNT; i++) {
            ItemStack s = backpack.getItem(i);
            if (s.is(passItem)) {
                s.shrink(1);
                backpack.setChanged();
                player.inventoryMenu.broadcastChanges();
                return true;
            }
        }
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.is(passItem)) {
                s.shrink(1);
                player.getInventory().setChanged();
                player.inventoryMenu.broadcastChanges();
                return true;
            }
        }
        ItemStack off = player.getOffhandItem();
        if (off.is(passItem)) {
            off.shrink(1);
            player.inventoryMenu.broadcastChanges();
            return true;
        }
        return false;
    }

    public static Map<String, Integer> backpackCounts(ServerPlayer player, Set<String> itemIds) {
        var backpack = ProjectYBackpackInventory.of(player);
        int activeSlot = ProjectYWeaponLoadout.loadFor(player).getActiveInventorySlot();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String id : itemIds) counts.put(id, 0);
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            if (i == activeSlot) continue;
            ItemStack stack = backpack.getItem(i);
            if (stack.isEmpty()) continue;
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (key != null && counts.containsKey(key.toString())) {
                counts.put(key.toString(), counts.get(key.toString()) + stack.getCount());
            }
        }
        return counts;
    }

    private static int countInBackpack(ProjectYBackpackInventory backpack, int activeSlot, String itemId) {
        int total = 0;
        for (int i = 0; i < backpack.getContainerSize(); i++) {
            if (i == activeSlot) continue;
            ItemStack stack = backpack.getItem(i);
            if (stack.isEmpty()) continue;
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (key != null && key.toString().equals(itemId)) total += stack.getCount();
        }
        return total;
    }

    private static int takeFromBackpack(ProjectYBackpackInventory backpack, int activeSlot, String itemId, int limit) {
        int left = limit;
        for (int i = 0; i < backpack.getContainerSize() && left > 0; i++) {
            if (i == activeSlot) continue;
            ItemStack stack = backpack.getItem(i);
            if (stack.isEmpty()) continue;
            ResourceLocation key = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (key == null || !key.toString().equals(itemId)) continue;
            int take = Math.min(left, stack.getCount());
            backpack.removeItem(i, take);
            left -= take;
        }
        return limit - left;
    }

    private static void restoreBackpack(ProjectYBackpackInventory backpack, Map<Integer, ItemStack> backup) {
        backup.forEach(backpack::setItem);
    }
}
