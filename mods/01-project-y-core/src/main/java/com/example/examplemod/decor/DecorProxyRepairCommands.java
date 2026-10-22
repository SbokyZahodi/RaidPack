package com.example.examplemod.decor;

import com.example.examplemod.ExampleMod;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.function.Supplier;

/**
 * Восстановление невидимых сегментов {@code collision_proxy} у контейнеров,
 * которые попали в мир в обход {@code setPlacedBy} ZCraft (карта, WorldEdit,
 * скрипты). Без прокси верхние части моделей (холодильник, шкаф) — воздух:
 * клик по ним не открывает хранилище и не даёт коллизии.
 *
 * <p>Команда воспроизводит штатный алгоритм ZCraft по байткоду
 * {@code ModelBasedFacingBlock#m_6402_}: для каждого якоря-контейнера по
 * facing-границам модели ({@code ModelShapeCache.getOrCreateIntBounds}) в
 * воздушные клетки с локальной формой ({@code hasLocalShape}) ставится
 * {@code ModBlocks.COLLISION_PROXY} (default state, флаг 3), а его BlockEntity
 * конфигурируется {@code configure(якорь, blockName, facing)}. Классы ZCraft
 * пересиливаются рефлексией, сам мод остаётся опциональным.</p>
 *
 * <p>Работает идемпотентно: заполненные и не-воздушные клетки пропускаются,
 * повторный запуск расставляет только недостающее.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DecorProxyRepairCommands {
    /** Радиус скана от командующего в блоках. */
    private static final int SCAN_RADIUS = 96;

    private DecorProxyRepairCommands() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("projecty")
                .then(Commands.literal("crates")
                        .then(Commands.literal("repair")
                                .requires(source -> source.hasPermission(2))
                                .executes(DecorProxyRepairCommands::repair))));
    }

    /** Сознаёт отражённый доступ к ZCraft при первом запуске команды. */
    private static volatile boolean reflectionFailed;
    private static Supplier<Block> proxyBlock;
    private static Method isMultiBlock;
    private static Method intBoundsFor;
    private static Method hasLocalShape;
    private static Method boundsMinX, boundsMaxX, boundsMinY, boundsMaxY, boundsMinZ, boundsMaxZ;
    private static Method proxyConfigure;

    private static boolean initReflection() {
        if (proxyBlock != null) {
            return true;
        }
        if (reflectionFailed) {
            return false;
        }
        synchronized (DecorProxyRepairCommands.class) {
            if (proxyBlock != null) {
                return true;
            }
            if (reflectionFailed) {
                return false;
            }
            try {
                Object registryObject = Class
                        .forName("com.zcraft.decorations.registry.ModBlocks")
                        .getField("COLLISION_PROXY").get(null);
                Block block = (Block) registryObject.getClass().getMethod("get").invoke(registryObject);
                proxyBlock = () -> block;

                Class<?> shapeCache = Class.forName("com.zcraft.decorations.model.ModelShapeCache");
                isMultiBlock = shapeCache.getMethod("isMultiBlock", String.class, Direction.class);
                intBoundsFor = shapeCache.getMethod("getOrCreateIntBounds", String.class, Direction.class);
                hasLocalShape = shapeCache.getMethod("hasLocalShape",
                        String.class, Direction.class, int.class, int.class, int.class);
                Class<?> bounds = intBoundsFor.getReturnType();
                boundsMinX = bounds.getMethod("minX");
                boundsMaxX = bounds.getMethod("maxX");
                boundsMinY = bounds.getMethod("minY");
                boundsMaxY = bounds.getMethod("maxY");
                boundsMinZ = bounds.getMethod("minZ");
                boundsMaxZ = bounds.getMethod("maxZ");

                Class<?> proxyEntity = Class
                        .forName("com.zcraft.decorations.block.entity.CollisionProxyBlockEntity");
                proxyConfigure = proxyEntity.getMethod("configure", BlockPos.class, String.class, Direction.class);
                return true;
            } catch (ReflectiveOperationException | RuntimeException e) {
                reflectionFailed = true;
                return false;
            }
        }
    }

    private static int repair(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        if (!initReflection()) {
            context.getSource().sendFailure(Component.literal(
                    "[Project Y] ZCraft Decorations не найден — восстановление прокси невозможно."));
            return 0;
        }

        ChunkPos center = new ChunkPos(player.blockPosition());
        int anchors = 0;
        int placed = 0;
        int radius = SCAN_RADIUS / 16;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                LevelChunk chunk = (LevelChunk) level.getChunkSource().getChunk(center.x + dx, center.z + dz,
                        ChunkStatus.FULL, false);
                if (chunk == null) {
                    continue;
                }
                for (int s = 0; s < chunk.getSections().length; s++) {
                    LevelChunkSection section = chunk.getSections()[s];
                    if (section == null || section.hasOnlyAir()
                            || !section.getStates().maybeHas(DecorProxyRepairCommands::isCrateState)) {
                        continue;
                    }
                    int baseY = level.getMinBuildHeight() + s * 16;
                    for (int bx = 0; bx < 16; bx++) {
                        for (int by = 0; by < 16; by++) {
                            for (int bz = 0; bz < 16; bz++) {
                                BlockState state = section.getBlockState(bx, by, bz);
                                if (!DecorCrateEvents.isLootCrateBlock(state.getBlock())) {
                                    continue;
                                }
                                BlockPos anchor = new BlockPos(
                                        chunk.getPos().x * 16 + bx, baseY + by, chunk.getPos().z * 16 + bz);
                                int result = repairAnchor(level, anchor, state);
                                if (result < 0) {
                                    continue;
                                }
                                placed += result;
                                if (result > 0) {
                                    anchors++;
                                }
                            }
                        }
                    }
                }
            }
        }

        final int placedProxies = placed;
        final int repairedAnchors = anchors;
        context.getSource().sendSuccess(() -> Component.literal(
                        "[Project Y] Хранилища: восстановлено " + placedProxies + " прокси у " + repairedAnchors
                                + " контейнеров (радиус " + SCAN_RADIUS + ").")
                .withStyle(placedProxies > 0 ? ChatFormatting.GREEN : ChatFormatting.GOLD), false);
        return 1;
    }

    private static boolean isCrateState(BlockState state) {
        return DecorCrateEvents.isLootCrateBlock(state.getBlock());
    }

    /**
     * Ставит недостающие прокси одного якоря. Возвращает число поставленных
     * сегментов, 0 — сегменты уже на месте, -1 — восстановление невозможно
     * (не модель ZCraft, нет facing или ошибка отражения).
     */
    private static int repairAnchor(ServerLevel level, BlockPos anchor, BlockState state) {
        try {
            String blockName = zcraftBlockName(state.getBlock());
            if (blockName == null) {
                return -1;
            }
            Direction facing = Direction.NORTH;
            for (net.minecraft.world.level.block.state.properties.Property<?> property : state.getProperties()) {
                if (property instanceof DirectionProperty direction && "facing".equals(direction.getName())) {
                    facing = state.getValue(direction);
                    break;
                }
            }
            if (!(Boolean) isMultiBlock.invoke(null, blockName, facing)) {
                return -1;
            }
            Object bounds = intBoundsFor.invoke(null, blockName, facing);
            int minX = (Integer) boundsMinX.invoke(bounds);
            int maxX = (Integer) boundsMaxX.invoke(bounds);
            int minY = (Integer) boundsMinY.invoke(bounds);
            int maxY = (Integer) boundsMaxY.invoke(bounds);
            int minZ = (Integer) boundsMinZ.invoke(bounds);
            int maxZ = (Integer) boundsMaxZ.invoke(bounds);
            BlockState proxy = proxyBlock.get().defaultBlockState();
            int placed = 0;
            for (int dx = minX; dx <= maxX; dx++) {
                for (int dy = minY; dy <= maxY; dy++) {
                    for (int dz = minZ; dz <= maxZ; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        if (!(Boolean) hasLocalShape.invoke(null, blockName, facing, dx, dy, dz)) {
                            continue;
                        }
                        BlockPos pos = anchor.offset(dx, dy, dz);
                        if (!level.getBlockState(pos).isAir()) {
                            continue;
                        }
                        level.setBlock(pos, proxy, 3);
                        BlockEntity entity = level.getBlockEntity(pos);
                        if (entity != null && "com.zcraft.decorations.block.entity.CollisionProxyBlockEntity"
                                .equals(entity.getClass().getName())) {
                            proxyConfigure.invoke(entity, anchor, blockName, facing);
                        }
                        placed++;
                    }
                }
            }
            return placed;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1;
        }
    }

    /**
     * Блок-имя из приватного поля {@code blockName} модели ZCraft; запасной
     * вариант — registry path. Расхождение сломало бы выборку форм.
     */
    private static String zcraftBlockName(Block block) {
        if (!block.getClass().getName().startsWith("com.zcraft.decorations.")) {
            return null;
        }
        for (Class<?> c = block.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField("blockName");
                field.setAccessible(true);
                Object value = field.get(block);
                if (value instanceof String name && !name.isEmpty()) {
                    return name;
                }
            } catch (ReflectiveOperationException | SecurityException ignored) {
                // следующих классов по иерархии
            }
        }
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(block);
        return id == null ? null : id.getPath();
    }
}
