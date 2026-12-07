package com.example.examplemod.compat.distanthorizons;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import xfacthd.framedblocks.api.block.FramedBlockEntity;
import xfacthd.framedblocks.api.camo.CamoContainer;

import java.util.concurrent.atomic.AtomicBoolean;

/** Material substitution at DH's chunk-input boundary, never in the game world. */
public final class FramedLodMaterial {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final AtomicBoolean WARNED = new AtomicBoolean();

    private FramedLodMaterial() { }

    public static BlockState resolve(BlockState original, ChunkAccess chunk, int localX, int y, int localZ) {
        // The common terrain path must not query block entities or optional APIs.
        if (original == null || chunk == null || !original.hasBlockEntity()) return original;
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(original.getBlock());
        if (id == null || !"framedblocks".equals(id.getNamespace())) return original;
        try {
            BlockPos pos = new BlockPos(chunk.getPos().getMinBlockX() + localX, y,
                    chunk.getPos().getMinBlockZ() + localZ);
            // Only inspect already-loaded entities. getBlockEntity() can instantiate
            // pending entities and modify a live chunk from a DH worker thread.
            LevelChunk loaded = chunk instanceof LevelChunk level ? level
                    : chunk instanceof ImposterProtoChunk imposter ? imposter.getWrapped() : null;
            if (loaded != null) {
                BlockEntity entity = loaded.getBlockEntities().get(pos);
                if (entity != null) return FramedAccess.liveMaterial(original, entity);
            }
            // DH also reads saved chunks outside the vanilla render distance. Their
            // block entities may exist only as packed NBT, including keepPacked tags.
            return FramedAccess.savedMaterial(original, chunk.getBlockEntityNbt(pos));
        } catch (RuntimeException | LinkageError error) {
            if (WARNED.compareAndSet(false, true)) {
                LOGGER.warn("DH FramedBlocks material lookup failed; keeping the original frame material", error);
            }
            return original;
        }
    }

    // Optional FramedBlocks symbols are linked only for its registered blocks.
    private static final class FramedAccess {
        private static BlockState liveMaterial(BlockState original, BlockEntity entity) {
            return entity instanceof FramedBlockEntity frame ? material(original, frame.getCamo()) : original;
        }

        private static BlockState savedMaterial(BlockState original, CompoundTag entity) {
            if (entity == null) return original;
            CompoundTag camo = entity.getCompound("camo");
            // The block camo factory preserves state properties (e.g. snowy). Do not
            // instantiate arbitrary custom camo/block-entity factories on DH workers.
            if (!"framedblocks:block".equals(camo.getString("type"))) return original;
            return material(original, CamoContainer.load(camo));
        }

        private static BlockState material(BlockState original, CamoContainer camo) {
            if (camo == null || camo.isEmpty()) return original;
            BlockState state = camo.getState();
            return state == null || state.isAir() ? original : state;
        }
    }
}
