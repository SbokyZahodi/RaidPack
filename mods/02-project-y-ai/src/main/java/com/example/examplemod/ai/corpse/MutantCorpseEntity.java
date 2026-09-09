package com.example.examplemod.ai.corpse;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Ragdoll corpse of a {@link com.example.examplemod.ai.mutant.MutantEntity}.
 *
 * <p>The client rebuilds the same imported PYMT skeleton and runs per-bone
 * ragdoll physics on it, so only the kind, body yaw, kill impulse and a pose
 * seed need to travel through the spawn channel.</p>
 */
public final class MutantCorpseEntity extends CorpseEntity {
    private String kind = "boar";
    private float bodyYaw;
    private float impulseX;
    private float impulseY;
    private float impulseZ;
    private int seed;

    public MutantCorpseEntity(EntityType<? extends MutantCorpseEntity> type, Level level) {
        super(type, level);
    }

    @Override
    public String corpseKind() {
        return "mutant:" + kind;
    }

    /** One-shot presentation setup; call before the entity enters the level. */
    public void setup(String kind, float bodyYaw, Vec3 impulse, int seed) {
        this.kind = kind;
        this.bodyYaw = bodyYaw;
        this.impulseX = (float) impulse.x;
        this.impulseY = (float) impulse.y;
        this.impulseZ = (float) impulse.z;
        this.seed = seed;
    }

    public String getKind() {
        return kind;
    }

    public float getBodyYaw() {
        return bodyYaw;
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

    public int getSeed() {
        return seed;
    }

    @Override
    public void writeSpawnData(FriendlyByteBuf buffer) {
        buffer.writeUtf(kind, 32);
        buffer.writeFloat(bodyYaw);
        buffer.writeFloat(impulseX);
        buffer.writeFloat(impulseY);
        buffer.writeFloat(impulseZ);
        buffer.writeInt(seed);
    }

    @Override
    public void readSpawnData(FriendlyByteBuf buffer) {
        kind = buffer.readUtf(32);
        bodyYaw = buffer.readFloat();
        impulseX = buffer.readFloat();
        impulseY = buffer.readFloat();
        impulseZ = buffer.readFloat();
        seed = buffer.readInt();
    }
}
