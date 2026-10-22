package com.example.examplemod.ai.corpse;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYPickupRelay;
import com.example.examplemod.network.ProjectYNotifications;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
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

    @Override
    public CorpseSkeleton corpseSkeleton() {
        return CorpseSkeleton.mutant(kind);
    }

    @Override
    public float corpseScale() {
        var mutant = com.example.examplemod.ai.mutant.MutantContent.find("mutant_" + kind);
        return mutant == null ? 1.0F : mutant.height() / corpseSkeleton().height;
    }

    /**
     * Right-click cuts the remaining parts off the body straight into the
     * player's inventory; no loot screen is opened for mutant remains.
     */
    @Override
    protected void interact(ServerPlayer player) {
        MutantSkinning.start(player, this);
    }

    /** Called by the server action at the knife's contact marker, never from rendering. */
    void finishCut(ServerPlayer player) {
        boolean cut = false;
        for (int slot = 0; slot < getContainerSize(); slot++) {
            ItemStack part = getItem(slot);
            if (part.isEmpty()) {
                continue;
            }
            ItemStack remainder = ProjectYPickupRelay.addBackpackFirst(
                    player.getInventory(), part.copy());
            int receivedCount = part.getCount() - remainder.getCount();
            if (receivedCount > 0) {
                ItemStack received = part.copy();
                received.setCount(receivedCount);
                ProjectYNotifications.itemReceived(player, received,
                        Component.translatable("pda.examplemod.notification.from_mutant"));
            }
            if (!remainder.isEmpty()) {
                player.drop(remainder, false);
                ProjectYNotifications.notify(player,
                        Component.translatable("pda.examplemod.notification.dropped_no_space",
                                remainder.getHoverName(), remainder.getCount()).getString());
            }
            removeItemNoUpdate(slot);
            cut = true;
        }
        if (cut) {
            player.serverLevel().playSound(null, blockPosition(), ExampleMod.LOOT_SKIN.get(),
                    SoundSource.PLAYERS, 1.0F, 0.85F + random.nextFloat() * 0.3F);
        } else {
            ProjectYNotifications.notify(player, "С мутанта больше нечего срезать.");
        }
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
