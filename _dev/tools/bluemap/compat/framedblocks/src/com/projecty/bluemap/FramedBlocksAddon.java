package com.projecty.bluemap;

import de.bluecolored.bluemap.core.logger.Logger;
import de.bluecolored.bluemap.core.map.hires.block.BlockRendererType;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.mca.blockentity.BlockEntityType;
import de.bluecolored.bluemap.core.world.mca.blockentity.MCABlockEntity;

/** Native BlueMap 5.29 integration. Never loads Minecraft or writes world files. */
public final class FramedBlocksAddon implements Runnable {
    @Override public void run() {
        BlockEntityType.REGISTRY.register(new BlockEntityType.Impl(
                Key.parse("framedblocks:framed_collapsible_block"), FrameEntity.class));
        BlockEntityType.REGISTRY.register(new BlockEntityType.Impl(
                Key.parse("framedblocks:framed_tile"), FrameEntity.class));
        BlockRendererType.REGISTRY.register(new BlockRendererType.Impl(
                Key.parse("raidpack:framedblocks"), FrameRenderer::new));
        BlockRendererType.REGISTRY.register(new BlockRendererType.Impl(
                Key.parse("raidpack:sloped_plant"), SlopedPlantRenderer::new));
        // Tanks placed after the namespace rename use `raidpack`; chunks written
        // before it still carry `examplemod`, and BlueMap reads those regions directly.
        for (String namespace : new String[]{"raidpack", "examplemod"}) {
            BlockEntityType.REGISTRY.register(new BlockEntityType.Impl(
                    Key.parse(namespace + ":agroprom_storage_tank"), TankEntity.class));
        }
        BlockRendererType.REGISTRY.register(new BlockRendererType.Impl(
                Key.parse("raidpack:authored_tank"), StorageTankRenderer::new));
        Logger.global.logInfo("RaidPack: FramedBlocks terrain renderer registered (BlueMap 5.29 / FramedBlocks 9.4.3).");
    }

    public static final class FrameEntity extends MCABlockEntity {
        public Camo camo;
        public int face = -1;
        public int offsets;
        public boolean glowing;
        public boolean reinforced;
    }

    public static final class Camo {
        public String type;
        public BlockState state;
    }

    public static final class TankEntity extends MCABlockEntity {
        public int turn;
    }
}
