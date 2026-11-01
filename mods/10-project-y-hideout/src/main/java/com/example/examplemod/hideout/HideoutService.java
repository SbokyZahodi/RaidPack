package com.example.examplemod.hideout;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.HideoutFoodContent;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.hideout.compat.ZcraftHideoutCompat;
import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.inventory.ProjectYPickupRelay;
import com.example.examplemod.network.ProjectYNotifications;
import com.example.examplemod.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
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
            // Remove only obsolete marker records, never records belonging to installed equipment.
            ListTag cells = world.getList("Cells", Tag.TAG_COMPOUND);
            cells.removeIf(tag -> level.getBlockState(BlockPos.of(((CompoundTag)tag).getLong("Pos"))).isAir());
            world.putBoolean("MarkersRemoved", true);
            data.setDirty();
        }
        // Move the board first: its old anchor was inside the kitchen work area.
        CompoundTag versions = world.getCompound("EquipmentVersions");
        world.put("EquipmentVersions", versions);
        for (String kind : List.of("board", "kitchen", "laptop", "workshop", "radio", "laboratory")) {
            if (!kind.equals("board") && !state(player).getBoolean(kind)) continue;
            int version = kind.equals("board") ? BOARD_VERSION : EQUIPMENT_VERSION;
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
                Set<BlockPos> removable = ownedCells(level, previous);
                String error = installationError(level, kind, plan, removable);
                if (!error.isBlank()) {
                    if (kind.equals("board") && !previous.isEmpty() && player.tickCount < 100)
                        ProjectYNotifications.notify(player, "Обновление доски: " + error);
                    continue; // A personal furnishing is never displaced for migration.
                }
                if (!assemble(player, kind, plan, previous)) continue;
                versions.putInt(kind, version);
                data.setDirty();
            } catch (IllegalStateException error) {
                // Keep both the purchased flag and the legacy object if a required mod is unavailable.
                if (player.tickCount == 100) ExampleMod.LOGGER.warn("Cannot update shelter equipment {}: {}", kind, error.getMessage());
            }
        }
        if (state(player).getBoolean("laboratory"))
            com.example.examplemod.ai.trade.HideoutScientist.ensure(player);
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
    }
    /** Legacy registrations remain loadable until the transactional replacement has succeeded. */
    private static List<Placement> legacyInstallation(ServerLevel level, String kind) {
        if (!List.of("board", "kitchen", "laptop").contains(kind)) return List.of();
        if (kind.equals("board")) {
            List<Placement> result = new ArrayList<>();
            if (level.getBlockState(HideoutLayout.LEGACY_BOARD).is(HideoutContent.BOARD.get()))
                result.add(new Placement(HideoutLayout.LEGACY_BOARD, level.getBlockState(HideoutLayout.LEGACY_BOARD)));
            BlockState poster = decor("sfz_heibanbao_2", Direction.SOUTH);
            if (level.getBlockState(HideoutLayout.LEGACY_WALL_BOARD).equals(poster))
                result.add(new Placement(HideoutLayout.LEGACY_WALL_BOARD, poster));
            return result;
        }
        BlockPos anchor = kind.equals("board") ? HideoutLayout.LEGACY_BOARD
                : kind.equals("kitchen") ? HideoutLayout.KITCHEN : HideoutLayout.LAPTOP;
        Block block = kind.equals("board") ? HideoutContent.BOARD.get()
                : kind.equals("kitchen") ? HideoutContent.KITCHEN.get() : HideoutContent.LAPTOP.get();
        if (!level.getBlockState(anchor).is(block)) return List.of();
        List<Placement> result = new ArrayList<>();
        result.add(new Placement(anchor, level.getBlockState(anchor)));
        if (kind.equals("kitchen")) {
            for (var part : HideoutLayout.equipment(kind)) {
                if (part.pos().equals(anchor)) continue;
                BlockState expected = decor(part.block(), part.facing());
                if (level.getBlockState(part.pos()).equals(expected)) result.add(new Placement(part.pos(), expected));
            }
        }
        return result;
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
        cells.removeIf(tag -> kind.equals(((CompoundTag)tag).getString("Kind")));
        data.world().put("Cells", cells);
        for (BlockPos pos : positions) {
            CompoundTag cell = new CompoundTag(); cell.putLong("Pos", pos.asLong()); cell.putString("Kind", kind);
            cell.putString("Block", String.valueOf(ForgeRegistries.BLOCKS.getKey(level.getBlockState(pos).getBlock())));
            cells.add(cell);
        }
        data.setDirty();
    }
    public static boolean access(ServerPlayer player, String kind, BlockPos pos) {
        if (!applicable(player.serverLevel()) || !owns(player) || AgropromRaid.isActive(player)
                || !player.isAlive() || player.isSpectator()
                || player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5) > 36
                || !kind.equals(managedKind(player.serverLevel(), pos))) return false;
        try {
            return !HideoutLayout.equipment(kind).isEmpty() && (installation(kind).stream().allMatch(p -> player.serverLevel().getBlockState(p.pos).equals(p.state))
                    || !legacyInstallation(player.serverLevel(), kind).isEmpty());
        } catch (IllegalStateException unavailable) { return false; }
    }
    public static List<Placement> installation(String kind) {
        return HideoutLayout.equipment(kind).stream()
                .map(p -> new Placement(p.pos(), decor(p.block(), p.facing()))).toList();
    }
    private static BlockState decor(String id, Direction facing) {
        ResourceLocation key = new ResourceLocation("zcraft_decorations", id);
        if (!ForgeRegistries.BLOCKS.containsKey(key)) throw new IllegalStateException("Не найдено оборудование ZCraft: " + id + ".");
        return oriented(ForgeRegistries.BLOCKS.getValue(key), facing);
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
        for (var occupant : HideoutLayout.occupants(id)) {
            if (!level.noCollision(occupant) || !level.getEntities(null, occupant).isEmpty())
                return "Освободите место учёного.";
            BlockPos floor = BlockPos.containing(occupant.minX + .3, occupant.minY - 1, occupant.minZ + .3);
            if (!level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)) return "Нет опоры для учёного.";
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
    private static boolean assemble(ServerPlayer player, String kind, List<Placement> plan, List<Placement> previous) {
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
            if (kind.equals("laboratory") && !com.example.examplemod.ai.trade.HideoutScientist.ensure(player))
                throw new IllegalStateException("Cannot place scientist");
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
        if (!assemble(player, id, installation(id), List.of())) return "Не удалось установить оборудование; деньги сохранены.";
        state(player).putBoolean(id, true);
        if (id.equals("radio")) HideoutRadio.restart(player);
        var data = HideoutData.get(player.serverLevel());
        var versions = data.world().getCompound("EquipmentVersions");
        versions.putInt(id, EQUIPMENT_VERSION); data.world().put("EquipmentVersions", versions);
        ProjectYCurrency.addRoubles(player, -price);
        data.setDirty();
        ProjectYNotifications.notify(player, HideoutRules.title(id) + ": улучшение установлено.");
        return "";
    }
    public static String takeMeal(ServerPlayer player, String meal) {
        CompoundTag state = state(player);
        if (!state.getBoolean("kitchen")) return "Кухня ещё не оборудована.";
        if (state.getLong("KitchenRemaining") > 0) return "Следующая порция ещё готовится.";
        HideoutFoodContent.Meal recipe = HideoutFoodContent.Meal.byId(meal);
        if (recipe == null) return "Блюдо недоступно.";
        ItemStack stack = recipe.stack();
        ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(player.getInventory(), stack.copy());
        if (!remainder.isEmpty()) return "Нет места в рюкзаке.";
        state.putLong("KitchenRemaining", HideoutRules.MEAL_COOLDOWN);
        HideoutData.get(player.serverLevel()).setDirty();
        player.inventoryMenu.broadcastChanges();
        ProjectYNotifications.itemReceived(player, stack, net.minecraft.network.chat.Component.literal("Кухня"));
        return "";
    }
}
