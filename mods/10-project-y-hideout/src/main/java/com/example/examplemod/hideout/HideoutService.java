package com.example.examplemod.hideout;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.hideout.compat.ZcraftHideoutCompat;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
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
    private static final Set<String> REMOVED_UPGRADES = Set.of("kitchen", "laptop", "laboratory");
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
        for (String kind : List.of("board", "workshop", "radio")) {
            if (!kind.equals("board") && !state(player).getBoolean(kind)) continue;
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
                if (kind.equals("workshop")) {
                    // The current workbench already fits the wall. It can share the upgrade
                    // transaction with the old decor when the new shelf still needs assembly.
                    var bench = plan.get(0);
                    if (level.getBlockState(bench.pos).equals(bench.state) && kind.equals(managedKind(level, bench.pos))) {
                        var replacement = new ArrayList<>(previous);
                        replacement.add(bench);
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
            default -> EQUIPMENT_VERSION;
        };
    }

    /** Removes equipment, cells, scientist NPCs and saved flags from retired station types. */
    private static void removeObsoleteStations(ServerPlayer player, HideoutData data) {
        ServerLevel level = player.serverLevel();
        CompoundTag world = data.world();
        CompoundTag playerState = state(player);
        CompoundTag versions = world.getCompound("EquipmentVersions");
        boolean changed = com.example.examplemod.ai.trade.HideoutScientist.resetCopy(level) > 0;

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
            List<Placement> old = legacyInstallation(level, legacy);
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
        com.example.examplemod.ai.trade.HideoutScientist.resetCopy(level);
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
        for (String retired : List.of("kitchen", "laptop")) {
            List<Placement> old = legacyInstallation(level, retired);
            if (!old.isEmpty()) removeEquipment(level, old);
        }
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
        if (!List.of("board", "kitchen", "laptop").contains(kind)) return List.of();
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
        BlockPos anchor = kind.equals("kitchen") ? LEGACY_KITCHEN : LEGACY_LAPTOP;
        Block block = kind.equals("kitchen") ? HideoutContent.KITCHEN.get() : HideoutContent.LAPTOP.get();
        if (!level.getBlockState(anchor).is(block)) return List.of();
        return List.of(new Placement(anchor, level.getBlockState(anchor)));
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
        if (!applicable(player.serverLevel()) || !owns(player) || com.example.examplemod.extraction.AgropromRaid.isActive(player)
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
        if (!HideoutRules.UPGRADES.contains(id)) return "Такое улучшение недоступно.";
        if (state(player).getBoolean(id)) return "Уже установлено.";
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
                return "Мешает " + level.getBlockState(pos).getBlock().getName().getString() + " ("
                        + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ").";
        }
        Set<BlockPos> occupied = new LinkedHashSet<>();
        for (Placement p : plan) {
            var equipment = HideoutLayout.equipment(id).stream().filter(e -> e.pos().equals(p.pos)).findFirst().orElseThrow();
            var visual = ZcraftHideoutCompat.bounds(p.state, p.pos);
            // JSON quarter-turn rotations can leave tiny floating point residues on cell boundaries.
            var limit = area.bounds().inflate(1.0e-6);
            if (visual.minX < limit.minX || visual.maxX > limit.maxX || visual.minY < limit.minY
                    || visual.maxY > limit.maxY || visual.minZ < limit.minZ || visual.maxZ > limit.maxZ)
                return "Оборудование выходит за выделенное место.";
            for (BlockPos cell : ZcraftHideoutCompat.cells(p.state, p.pos)) {
                if (!occupied.add(cell)) return "Пересекаются части оборудования.";
                BlockPos support = cell.below();
                if (equipment.mount() == HideoutLayout.Mount.FLOOR && cell.getY() == p.pos.getY()
                        && !level.getBlockState(support).isFaceSturdy(level, support, Direction.UP))
                    return "Нет опоры для оборудования.";
            }
            if (equipment.mount() == HideoutLayout.Mount.TABLE && plan.stream().filter(other -> other != p)
                    .noneMatch(other -> HideoutSupports.onSurface(ZcraftHideoutCompat.modelBoxes(p.state, p.pos),
                            ZcraftHideoutCompat.modelBoxes(other.state, other.pos)))) return "Нет столешницы под прибором.";
            if (equipment.mount() == HideoutLayout.Mount.WALL) {
                BlockPos wall = p.pos.relative(equipment.facing().getOpposite());
                if (!level.getBlockState(wall).isFaceSturdy(level, wall, equipment.facing())) return "Нет стены для настенного оборудования.";
            }
            if (!level.getEntities(null, visual).isEmpty()) return "Отойдите от места установки оборудования.";
        }
        return "";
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
        if (ProjectYCurrency.getRoubles(player) < price) return "Недостаточно рублей.";
        if (!assemble(id, installation(id), List.of(), player)) return "Не удалось установить оборудование; деньги сохранены.";
        state(player).putBoolean(id, true);
        if (id.equals("radio")) HideoutRadio.purchase(player);
        var data = HideoutData.get(player.serverLevel());
        var versions = data.world().getCompound("EquipmentVersions");
        versions.putInt(id, equipmentVersion(id));
        data.world().put("EquipmentVersions", versions);
        ProjectYCurrency.addRoubles(player, -price);
        data.setDirty();
        return "";
    }
}
