package com.example.examplemod.ai.corpse;

import com.example.examplemod.ExampleMod;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraftforge.entity.IEntityAdditionalSpawnData;
import net.minecraftforge.network.NetworkHooks;

/**
 * Server-side marker of a ragdoll corpse.
 *
 * <p>The corpse itself never moves and owns no gameplay: loot is dropped by
 * the regular death pipeline, and the body presentation (flight, tumble,
 * settling) is simulated independently on every client. The server entity
 * only carries identity data through the Forge spawn channel and enforces the
 * corpse lifetime. Corpses are never saved — a reload simply clears them.</p>
 */
public abstract class CorpseEntity extends Mob implements IEntityAdditionalSpawnData {
    protected CorpseEntity(EntityType<? extends CorpseEntity> type, Level level) {
        super(type, level);
        setNoAi(true);
        setSilent(true);
        setNoGravity(true);
        setPersistenceRequired();
    }

    /** Stable presentation key, e.g. {@code mutant:boar} or {@code npc}. */
    public abstract String corpseKind();

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && tickCount >= CorpseBalance.LIFETIME_TICKS) {
            discard();
        }
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return true;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean canBeHitByProjectile() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
