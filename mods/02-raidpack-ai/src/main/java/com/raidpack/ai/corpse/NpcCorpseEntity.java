package com.raidpack.ai.corpse;

import com.raidpack.content.LegacyArmorItem;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.compat.tacznpcs.RankedNpcCombat;
import com.raidpack.inventory.LootNpcIdentity;
import com.raidpack.simulation.api.FactionMembership;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Lootable physical body of a TACZ: NPCs operator.
 *
 * <p>The original operator is removed after its death event has been observed;
 * this entity keeps only the presentation data needed by clients. Loot lives
 * on the corpse itself, so there is no second backpack at the death point.</p>
 */
public final class NpcCorpseEntity extends CorpseEntity {
    // Texture locations are resolved verbatim: the file, with its extension,
    // must exist at assets/<namespace>/<path>. Operator skins use the same
    // "raidpack:entity/npc/<faction>-hd.png" convention.
    private static final String DEFAULT_SKIN = "raidpack:entity/npc/stalker-hd.png";

    private String skin = DEFAULT_SKIN;
    private String armorSuit = "";
    private boolean slim;
    private float bodyYaw;
    private float impulseX;
    private float impulseY;
    private float impulseZ;
    private int seed;
    private final Vector3f deathDirection = new Vector3f();
    private NpcDeathKind deathKind = NpcDeathKind.GENERIC;
    private DeathImpact deathImpact = DeathImpact.NONE;
    private LootNpcIdentity identity;

    public NpcCorpseEntity(EntityType<? extends NpcCorpseEntity> type, Level level) {
        super(type, level);
        seed = getUUID().hashCode();
    }

    void setDeathDirection(Vec3 direction) {
        deathDirection.set((float) direction.x, 0, (float) direction.z);
    }

    void setDeathImpact(DeathImpact impact) {
        deathImpact = impact == null ? DeathImpact.NONE : impact;
    }

    @Override
    protected CorpseRig createRig(float yaw, Vector3f velocity) {
        NpcCorpseMotion motion = new NpcCorpseMotion(seed, yaw, velocity, deathDirection);
        return new CorpseRig(corpseSkeleton(), corpseScale(), yaw, velocity, motion,
                new NpcCollapseDrive(deathKind, seed, yaw, deathDirection, velocity, deathImpact));
    }

    @Override
    public String corpseKind() {
        return "npc";
    }

    @Override
    public CorpseSkeleton corpseSkeleton() {
        return CorpseSkeleton.NPC;
    }

    @Override
    public float corpseScale() {
        return 1.0F;
    }

    /** Copies the skin variant from the living operator before it is discarded. */
    public void setup(AutoGunOperator operator, Vec3 impulse, int seed, NpcDeathKind deathKind) {
        SquadRank rank = RankedNpcCombat.rankOf(operator);
        identity = new LootNpcIdentity(FactionMembership.of(operator),
                rank == null ? "" : rank.title(), rank == null ? 0 : rank.ordinal() + 1);
        ResourceLocation playerSkin = operator.getPlayerSkin();
        skin = playerSkin == null ? DEFAULT_SKIN : playerSkin.toString();
        ItemStack chestplate = operator.getItemBySlot(EquipmentSlot.CHEST);
        armorSuit = chestplate.getItem() instanceof LegacyArmorItem armor
                ? armor.definition().id() : "";
        slim = operator.isSlim();
        bodyYaw = operator.yBodyRot;
        impulseX = (float) impulse.x;
        impulseY = (float) impulse.y;
        impulseZ = (float) impulse.z;
        this.seed = seed;
        this.deathKind = deathKind;
    }

    public NpcDeathKind getDeathKind() {
        return deathKind;
    }

    @Override
    protected LootNpcIdentity lootNpcIdentity() {
        return identity;
    }

    public ResourceLocation getSkin() {
        ResourceLocation parsed = ResourceLocation.tryParse(skin);
        return parsed == null ? new ResourceLocation(DEFAULT_SKIN) : parsed;
    }

    public boolean isSlim() {
        return slim;
    }

    /** Project Y suit id, or empty when the NPC wears no custom Legacy armor. */
    public String getArmorSuit() {
        return armorSuit;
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
        buffer.writeUtf(skin, 256);
        buffer.writeUtf(armorSuit, 128);
        buffer.writeBoolean(slim);
        buffer.writeFloat(bodyYaw);
        buffer.writeFloat(impulseX);
        buffer.writeFloat(impulseY);
        buffer.writeFloat(impulseZ);
        buffer.writeInt(seed);
        buffer.writeUtf(deathKind.id(), 16);
        writeInitialPose(buffer);
    }

    @Override
    public void readSpawnData(FriendlyByteBuf buffer) {
        skin = buffer.readUtf(256);
        armorSuit = buffer.readUtf(128);
        slim = buffer.readBoolean();
        bodyYaw = buffer.readFloat();
        impulseX = buffer.readFloat();
        impulseY = buffer.readFloat();
        impulseZ = buffer.readFloat();
        seed = buffer.readInt();
        deathKind = NpcDeathKind.byId(buffer.readUtf(16));
        readInitialPose(buffer);
    }
}
