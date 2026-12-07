package com.example.examplemod.content.structures;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

public final class StorageTankBlockEntity extends BlockEntity {
    private int turn;
    public StorageTankBlockEntity(BlockPos pos,BlockState state) { super(StorageTankContent.TYPE.get(),pos,state); }
    public int turn() { return turn; }
    @Override public void load(CompoundTag tag) { super.load(tag); turn=Math.floorMod(tag.getInt("turn"),4); }
    @Override protected void saveAdditional(CompoundTag tag) { super.saveAdditional(tag); tag.putInt("turn",turn); }
    @Override public CompoundTag getUpdateTag() { return saveWithoutMetadata(); }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    @Override public AABB getRenderBoundingBox() {
        BlockPos p=getBlockPos();
        return new AABB(p.getX()-7.5,p.getY(),p.getZ()-7.5,p.getX()+7.5,p.getY()+8,p.getZ()+7.5);
    }
}
