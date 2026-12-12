package com.raidpack.compat.zcraft;

import com.raidpack.ExampleMod;
import com.raidpack.client.ZoneRegionClientCache;
import com.raidpack.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Light emission levels for ZCraft Decorations light fixtures.
 *
 * <p>ZCraft registers its blocks through {@code ModelBasedFacingBlock} without a
 * {@code lightLevel} property, so lamps emit 0 light by default.
 * An optional Forge coremod delegates {@code IForgeBlock.getLightEmission} here.
 * Fixtures stay powered inside {@code safe} zones (the player's hideout/base)
 * and remain unpowered (dark, 0 light) in abandoned raid locations.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ZcraftLight {
    private static final String OVERWORLD_ID = Level.OVERWORLD.location().toString();

    private ZcraftLight() {
    }

    /** Called by the injected Forge {@code getLightEmission} hook on both logical sides. */
    public static int lightEmission(BlockState state, BlockGetter level, BlockPos pos) {
        int emission = lightEmission(state);
        if (emission <= 0 || pos == null) {
            return 0;
        }
        return isPowered(level, pos) ? emission : 0;
    }

    /** Base light emission level for a ZCraft fixture blockstate regardless of location. */
    public static int lightEmission(BlockState state) {
        if (state == null) {
            return 0;
        }
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return id == null ? 0 : lightLevelForBlockId(id.toString());
    }

    /** Returns true only when the position sits inside an authored {@code safe} zone (hideout/base). */
    public static boolean isPowered(BlockGetter level, BlockPos pos) {
        String dimensionId = resolveDimensionId(level);
        if (level instanceof ServerLevel serverLevel) {
            ZoneRegionStore.get(serverLevel);
            return ZoneRegionStore.isInServerSafeZone(dimensionId, pos);
        }
        if (level instanceof LevelChunk chunk && chunk.getLevel() instanceof ServerLevel serverLevel) {
            ZoneRegionStore.get(serverLevel);
            return ZoneRegionStore.isInServerSafeZone(dimensionId, pos);
        }
        if (ZoneRegionClientCache.hasRegions()) {
            return ZoneRegionClientCache.isInSafeZone(dimensionId, pos);
        }
        // Integrated singleplayer fallback before the initial zone sync packet reaches the client.
        return ZoneRegionStore.isInServerSafeZone(dimensionId, pos);
    }

    private static String resolveDimensionId(BlockGetter level) {
        if (level instanceof Level world) {
            return world.dimension().location().toString();
        }
        if (level instanceof LevelChunk chunk && chunk.getLevel() != null) {
            return chunk.getLevel().dimension().location().toString();
        }
        return OVERWORLD_ID;
    }

    /** Clears stale persisted block light on unpowered ZCraft fixtures when existing chunks load. */
    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) {
            return;
        }
        ZoneRegionStore.get(level);
        String dimId = level.dimension().location().toString();
        LevelChunkSection[] sections = chunk.getSections();
        int minSection = chunk.getMinSection();
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        var lightEngine = level.getChunkSource().getLightEngine();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section == null || section.hasOnlyAir()) {
                continue;
            }
            if (!section.maybeHas(state -> lightEmission(state) > 0)) {
                continue;
            }
            int baseY = (minSection + i) << 4;
            for (int ly = 0; ly < 16; ly++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        BlockState state = section.getBlockState(lx, ly, lz);
                        if (lightEmission(state) > 0) {
                            cursor.set(baseX + lx, baseY + ly, baseZ + lz);
                            if (!ZoneRegionStore.isInServerSafeZone(dimId, cursor)) {
                                lightEngine.checkBlock(cursor.immutable());
                            }
                        }
                    }
                }
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ZoneRegionStore.clearServerSafeZones();
    }

    /** Returns the emitted block light level (0..15) for a full registry id. */
    public static int lightLevelForBlockId(String blockId) {
        if (blockId == null) {
            return 0;
        }
        return switch (blockId) {
            case "zcraft_decorations:deng_1",
                    "zcraft_decorations:deng_3",
                    "zcraft_decorations:tan_zhao_deng_1",
                    "zcraft_decorations:lu_deng_3" -> 15;
            case "zcraft_decorations:sfz_taidenggao" -> 14;
            case "zcraft_decorations:sfz_taidengai" -> 13;
            case "zcraft_decorations:sfz_yingguangbang",
                    "zcraft_decorations:sfz_jingdeng",
                    "zcraft_decorations:sfz_jingdeng_2" -> 10;
            default -> 0;
        };
    }
}
