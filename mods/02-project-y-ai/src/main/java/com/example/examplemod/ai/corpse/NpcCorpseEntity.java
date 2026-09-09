package com.example.examplemod.ai.corpse;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Ragdoll corpse of a human NPC (TACZ raid operators).
 *
 * <p>The client re-renders the body as a vanilla player model with the
 * operator's skin and copied equipment, so the spawn channel carries skin,
 * build, a pose seed and the six equipment stacks. While the dying entity is
 * still tracked (its vanilla 20-tick death animation), the corpse stays
 * hidden; the ragdoll takes over the frame the moment the original
 * disappears, continuing the fall physically.</p>
 */
public final class NpcCorpseEntity extends CorpseEntity {
    /** Equipment slots mirrored through the spawn channel, in write order. */
    public static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private String skin = "";
    private boolean slim;
    private int seed;
    private int parentId;
    private float impulseX;
    private float impulseY;
    private float impulseZ;

    public NpcCorpseEntity(EntityType<? extends NpcCorpseEntity> type, Level level) {
        super(type, level);
    }

    @Override
    public String corpseKind() {
        return "npc";
    }

    /** One-shot presentation setup; call before the entity enters the level. */
    public void setup(String skin, boolean slim, int seed, int parentId, Vec3 impulse) {
        this.skin = skin == null ? "" : skin;
        this.slim = slim;
        this.seed = seed;
        this.parentId = parentId;
        this.impulseX = (float) impulse.x;
        this.impulseY = (float) impulse.y;
        this.impulseZ = (float) impulse.z;
    }

    public String getSkin() {
        return skin;
    }

    public boolean isSlim() {
        return slim;
    }

    public int getSeed() {
        return seed;
    }

    /** Entity id of the dying NPC whose death animation precedes this corpse. */
    public int getParentId() {
        return parentId;
    }

    public float getImpulseX() {
        return impulseX;
    }

    public float getImpulseY() {
        return impulseY;
    }

    public float getImpulseZ() {
        return impulseZ;
    }

    @Override
    public void writeSpawnData(FriendlyByteBuf buffer) {
        buffer.writeUtf(skin, 256);
        buffer.writeBoolean(slim);
        buffer.writeInt(seed);
        buffer.writeInt(parentId);
        buffer.writeFloat(impulseX);
        buffer.writeFloat(impulseY);
        buffer.writeFloat(impulseZ);
        for (EquipmentSlot slot : SLOTS) {
            buffer.writeItem(getItemBySlot(slot));
        }
    }

    @Override
    public void readSpawnData(FriendlyByteBuf buffer) {
        skin = buffer.readUtf(256);
        slim = buffer.readBoolean();
        seed = buffer.readInt();
        parentId = buffer.readInt();
        impulseX = buffer.readFloat();
        impulseY = buffer.readFloat();
        impulseZ = buffer.readFloat();
        for (EquipmentSlot slot : SLOTS) {
            setItemSlot(slot, buffer.readItem());
        }
    }
}
