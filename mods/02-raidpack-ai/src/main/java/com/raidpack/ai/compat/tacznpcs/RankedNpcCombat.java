package com.raidpack.ai.compat.tacznpcs;

import com.raidpack.ExampleMod;
import com.raidpack.ai.FactionTraits;
import com.raidpack.ai.SquadRank;
import com.raidpack.ai.tactics.NpcAim;
import com.raidpack.simulation.api.Faction;
import com.raidpack.simulation.api.FactionMembership;
import com.tacz.guns.api.event.common.EntityHurtByGunEvent;
import com.tacz.guns.entity.EntityKineticBullet;
import mod.cdv.tnpc.data.TemplateDataManager;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.LogicalSide;

/** Server-side aim and bullet damage balance for Project Y operators, including saved NPCs. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class RankedNpcCombat {
    private static final String RANK_KEY = "project_y_squad_rank";
    private static final String AIM_APPLIED_KEY = "project_y_rank_aim_applied";
    private static final float BULLET_DAMAGE_MULTIPLIER = 0.65F;

    private RankedNpcCombat() {}

    @SubscribeEvent
    public static void onBulletHit(EntityHurtByGunEvent.Pre event) {
        if (event.getLogicalSide() != LogicalSide.SERVER
                || !(event.getAttacker() instanceof AutoGunOperator npc)
                || rankOf(npc) == null) return;
        // Scale once before TaCZ applies headshots and splits armor-piercing damage.
        event.setBaseAmount(event.getBaseAmount() * BULLET_DAMAGE_MULTIPLIER);
    }

    @SubscribeEvent
    public static void onBulletSpawn(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || event.loadedFromDisk()
                || !(event.getEntity() instanceof EntityKineticBullet bullet)
                || !(bullet.getOwner() instanceof AutoGunOperator npc)
                || bullet.getPersistentData().getBoolean(AIM_APPLIED_KEY)) return;
        SquadRank rank = rankOf(npc);
        if (rank == null) return;
        // TaCZ computes weapon spread before inserting the bullet into the world.
        Vec3 motion = bullet.getDeltaMovement();
        Faction faction = FactionMembership.of(npc);
        double deviation = FactionTraits.aimDeviationDegrees(faction, rank.aimDeviationDegrees())
                * com.raidpack.ai.tactics.SquadCoordinator.accuracyMultiplier(npc, rank);
        double[] scattered = NpcAim.scatter(motion.x, motion.y, motion.z, deviation,
                npc.getRandom().nextGaussian(), npc.getRandom().nextGaussian());
        bullet.setDeltaMovement(scattered[0], scattered[1], scattered[2]);
        Vec3 direction = bullet.getDeltaMovement();
        bullet.setYRot((float) Math.toDegrees(Math.atan2(direction.x, direction.z)));
        bullet.setXRot((float) Math.toDegrees(Math.atan2(direction.y, direction.horizontalDistance())));
        bullet.yRotO = bullet.getYRot();
        bullet.xRotO = bullet.getXRot();
        bullet.getPersistentData().putBoolean(AIM_APPLIED_KEY, true);
    }

    /** Shared by combat and corpse labels: resolve the actual rank without rerolling it. */
    public static SquadRank rankOf(AutoGunOperator npc) {
        SquadRank saved = SquadRank.parse(npc.getPersistentData().getString(RANK_KEY));
        if (saved != null) return saved;
        if (npc.getTemplate() == null) return null;
        // Saved simulation NPCs predate rank NBT; recover from the actual loadout, not their gun.
        for (var entry : TemplateDataManager.TEMPLATES.entrySet()) {
            if (entry.getKey().startsWith("project_y_") && entry.getValue() == npc.getTemplate()) {
                SquadRank rank = SquadRank.forTemplate(entry.getKey());
                npc.getPersistentData().putString(RANK_KEY, rank.name());
                return rank;
            }
        }
        return null;
    }
}
