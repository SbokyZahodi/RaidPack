package com.example.examplemod.blowout;

import com.example.examplemod.Config;
import com.example.examplemod.anomalies.AnomalyInstance;
import com.example.examplemod.anomalies.AnomalyPlacementStore;
import com.example.examplemod.anomalies.AnomalyType;
import com.example.examplemod.anomalies.AnomalyZoneSpawner;
import com.example.examplemod.content.ArtefactContent;
import com.example.examplemod.content.artefact.ArtefactItem;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the Zone looks like after the strike: anomaly fields migrate and the
 * fertile window opens. Each field rolls once at 10% right away, then every
 * 2 minutes rolls again with a linearly decaying chance (2.5% -&gt; 0) until
 * the 10-minute window closes. At most one artefact per field per blowout and
 * at most {@code artefactMaxPerBlowout} server-wide, so artefacts stay rare.
 *
 * <p>Surfaced artefacts decay on the ground after 30 minutes, and leftovers
 * are swept when the next blowout starts: sitting out 3-4 emissions on the
 * base and batch-collecting afterwards is not possible.</p>
 */
public final class BlowoutAftermath {
    /** Share of temporary anomaly fields torn up by one blowout. */
    private static final double RESHUFFLE_FRACTION = 0.5D;

    /** Persistent tag marking our surfaced artefact entities. */
    static final String TAG_ARTEFACT = "projecty_artefact";
    /** Persistent born game-time of a surfaced artefact entity. */
    static final String TAG_BORN = "projecty_artefact_born";

    /** Fields that already surfaced this cycle (in-memory, cleared per blowout). */
    private static final Set<String> CLAIMED_FIELDS = new HashSet<>();

    private BlowoutAftermath() {
    }

    public static void onStrikeEnd(ServerLevel overworld) {
        AnomalyZoneSpawner.reshuffle(overworld, RESHUFFLE_FRACTION);
        AnomalyZoneSpawner.regenerateRaid(overworld);
        BlowoutSavedData data = BlowoutSavedData.get(overworld);
        long now = overworld.getGameTime();
        CLAIMED_FIELDS.clear();
        data.beginFertile(now, (long) Config.blowoutFertileSec * 20L);
        initialRoll(overworld, data);
    }

    /** Starter roll: every field independently rolls the base chance once. */
    static void initialRoll(ServerLevel overworld, BlowoutSavedData data) {
        java.util.Random rng = new java.util.Random(overworld.random.nextLong());
        List<AnomalyInstance> fields = shuffledFields(overworld, rng);
        double chance = Config.artefactInitialChance;
        for (AnomalyInstance instance : fields) {
            if (ArtefactDropTable.capReached(data.artefactsSpawned(), Config.artefactMaxPerBlowout)) {
                break;
            }
            String key = fieldKey(instance);
            if (CLAIMED_FIELDS.contains(key)) {
                continue;
            }
            if (!ArtefactDropTable.rollInitial(rng, chance)) {
                continue;
            }
            if (spawnInField(overworld, instance, rng)) {
                CLAIMED_FIELDS.add(key);
                data.recordArtefact();
            }
        }
    }

    /** Decaying retick: fields that stayed empty roll again with less chance. */
    static void retick(ServerLevel overworld, BlowoutSavedData data) {
        long now = overworld.getGameTime();
        long total = (long) Config.blowoutFertileSec * 20L;
        long remaining = Math.max(0L, data.fertileUntilGameTime() - now);
        if (remaining <= 0L) {
            return;
        }
        java.util.Random rng = new java.util.Random(overworld.random.nextLong());
        List<AnomalyInstance> fields = shuffledFields(overworld, rng);
        for (AnomalyInstance instance : fields) {
            if (ArtefactDropTable.capReached(data.artefactsSpawned(), Config.artefactMaxPerBlowout)) {
                break;
            }
            String key = fieldKey(instance);
            if (CLAIMED_FIELDS.contains(key)) {
                continue;
            }
            if (!ArtefactDropTable.rollRetick(rng, remaining, total,
                    Config.artefactRetickBaseChance)) {
                continue;
            }
            if (spawnInField(overworld, instance, rng)) {
                CLAIMED_FIELDS.add(key);
                data.recordArtefact();
            }
        }
    }

    private static List<AnomalyInstance> shuffledFields(ServerLevel overworld, java.util.Random rng) {
        List<AnomalyInstance> fields = collectFields(overworld);
        Collections.shuffle(fields, rng);
        return fields;
    }

    /** Point placements, authored regions and live spawner fields, deduplicated by id. */
    static List<AnomalyInstance> collectFields(ServerLevel overworld) {
        String dimensionId = overworld.dimension().location().toString();
        List<AnomalyInstance> fields = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (AnomalyInstance placed : AnomalyPlacementStore.get(overworld).inDimension(dimensionId)) {
            if (seen.add(placed.region().id())) {
                fields.add(placed);
            }
        }
        for (ZoneRegion region : ZoneRegionStore.get(overworld).all()) {
            if (!region.dimensionId().equals(dimensionId)) {
                continue;
            }
            AnomalyType type = AnomalyType.resolve(region.type(), region.id());
            if (type == null) {
                continue;
            }
            if (seen.add(region.id())) {
                fields.add(new AnomalyInstance(region, type));
            }
        }
        for (AnomalyInstance spawned : AnomalyZoneSpawner.activeInstances(dimensionId)) {
            if (seen.add(spawned.region().id())) {
                fields.add(spawned);
            }
        }
        return fields;
    }

    private static String fieldKey(AnomalyInstance instance) {
        return instance.dimensionId() + "\n" + instance.region().id();
    }

    private static boolean spawnInField(ServerLevel overworld, AnomalyInstance instance,
                                        java.util.Random rng) {
        String artefactId = ArtefactDropTable.rollArtefactId(rng, instance.type().id());
        ItemStack stack = stackFor(overworld, artefactId);
        if (stack.isEmpty()) {
            return false;
        }
        BlockPos landing = findLanding(overworld, instance);
        if (landing == null) {
            return false;
        }
        ItemEntity artefact = new ItemEntity(overworld,
                landing.getX() + 0.5D, landing.getY() + 1.0D, landing.getZ() + 0.5D, stack);
        artefact.setDefaultPickUpDelay();
        long lifetimeTicks = (long) Config.artefactLifetimeSec * 20L;
        artefact.lifespan = (int) Math.min(Integer.MAX_VALUE, Math.max(6000L, lifetimeTicks));
        artefact.getPersistentData().putBoolean(TAG_ARTEFACT, true);
        artefact.getPersistentData().putLong(TAG_BORN, overworld.getGameTime());
        if (!overworld.addFreshEntity(artefact)) {
            return false;
        }
        overworld.sendParticles(ParticleTypes.END_ROD,
                landing.getX() + 0.5D, landing.getY() + 1.2D, landing.getZ() + 0.5D,
                8, 0.4D, 0.5D, 0.4D, 0.02D);
        return true;
    }

    private static ItemStack stackFor(ServerLevel level, String artefactId) {
        for (ArtefactContent.Entry entry : ArtefactContent.entries()) {
            if (entry.definition().id().equals(artefactId)) {
                return ArtefactItem.createFind(entry.item().get(), level.random);
            }
        }
        List<ArtefactContent.Entry> catalog = ArtefactContent.entries();
        if (catalog.isEmpty()) {
            return ItemStack.EMPTY;
        }
        // Registry not ready or id renamed: fall back instead of dropping the roll.
        return ArtefactItem.createFind(catalog.get(0).item().get(), level.random);
    }

    private static BlockPos findLanding(ServerLevel overworld, AnomalyInstance instance) {
        java.util.Random rng = new java.util.Random(overworld.random.nextLong());
        double radius = Math.max(1.0D, instance.horizontalSize() / 2.0D);
        for (int attempt = 0; attempt < 6; attempt++) {
            double angle = rng.nextDouble() * Math.PI * 2.0D;
            double dist = rng.nextDouble() * radius;
            int x = (int) Math.round(instance.center().x + Math.cos(angle) * dist);
            int z = (int) Math.round(instance.center().z + Math.sin(angle) * dist);
            int surface;
            try {
                surface = overworld.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            } catch (Exception ignored) {
                continue;
            }
            if (surface <= overworld.getMinBuildHeight() + 1
                    || surface >= overworld.getMaxBuildHeight() - 2) {
                continue;
            }
            BlockPos pos = new BlockPos(x, surface, z);
            if (!overworld.isLoaded(pos)) {
                continue;
            }
            return pos;
        }
        return null;
    }

    /**
     * Decays surfaced artefacts older than the configured lifetime.
     * Runs periodically from the director; unloaded chunks are checked as
     * soon as they load because the born game-time keeps ticking.
     */
    static int sweepExpired(ServerLevel overworld, long lifetimeTicks) {
        long now = overworld.getGameTime();
        int removed = 0;
        for (Entity entity : overworld.getAllEntities()) {
            if (!(entity instanceof ItemEntity item) || item.isRemoved()) {
                continue;
            }
            if (!item.getPersistentData().getBoolean(TAG_ARTEFACT)) {
                continue;
            }
            long born = item.getPersistentData().getLong(TAG_BORN);
            if (born <= 0L) {
                continue;
            }
            if (!ArtefactDropTable.isExpired(now, born, lifetimeTicks)) {
                continue;
            }
            overworld.sendParticles(ParticleTypes.SMOKE,
                    item.getX(), item.getY() + 0.5D, item.getZ(),
                    6, 0.3D, 0.3D, 0.3D, 0.02D);
            item.discard();
            removed++;
        }
        return removed;
    }

    /** Removes every uncollected surfaced artefact (next blowout starts). */
    static int clearLeftovers(ServerLevel overworld) {
        int removed = 0;
        for (Entity entity : overworld.getAllEntities()) {
            if (!(entity instanceof ItemEntity item) || item.isRemoved()) {
                continue;
            }
            if (!item.getPersistentData().getBoolean(TAG_ARTEFACT)) {
                continue;
            }
            item.discard();
            removed++;
        }
        CLAIMED_FIELDS.clear();
        return removed;
    }

    /** Test hook: forgets per-cycle claims without touching the world. */
    static void clearClaimsForTests() {
        CLAIMED_FIELDS.clear();
    }
}
