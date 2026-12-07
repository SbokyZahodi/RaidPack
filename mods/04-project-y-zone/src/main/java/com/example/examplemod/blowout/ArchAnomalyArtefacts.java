package com.example.examplemod.blowout;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.anomalies.AnomalyType;
import com.example.examplemod.anomalies.AnomalyZoneSpawner;
import com.example.examplemod.content.ArtefactContent;
import com.example.examplemod.content.artefact.ArtefactItem;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import com.example.examplemod.world.RaidModifier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Populates authored arch-anomalies and tiered hazard zones with standing
 * artefacts at the start of each raid so artefact hunting stays rewarding even
 * between blowouts.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ArchAnomalyArtefacts {
    private static final String TAG_STANDING = "projecty_standing_artefact";
    private static final String TAG_SESSION = "projecty_standing_session";
    private static final int STANDING_LIFESPAN_TICKS = 20 * 60 * 25;

    private ArchAnomalyArtefacts() {
    }

    public static void onRaidStarted(ServerLevel level, String boundaryId,
                                     boolean allowRareOnLocation, RaidModifier modifier) {
        if (level == null || boundaryId == null || boundaryId.isBlank()) {
            return;
        }
        Store store = Store.get(level);
        long session = store.nextSession();
        discardLoaded(level);

        ZoneRegionStore regions = ZoneRegionStore.get(level);
        ZoneRegion boundary = regions.find(boundaryId).orElse(null);
        if (boundary == null) {
            return;
        }
        String dimensionId = level.dimension().location().toString();
        List<ZoneRegion> protectedZones = protectedRegions(regions, dimensionId);
        Random rng = new Random(level.random.nextLong());
        boolean fever = modifier != null && modifier.boostsStandingArtefacts();

        for (ZoneRegion zone : regions.all()) {
            if (!zone.dimensionId().equals(dimensionId)
                    || !AnomalyZoneSpawner.isArchAnomalyZone(zone.type())
                    || !overlapsBoundary(zone, boundary, dimensionId)) {
                continue;
            }
            List<AnomalyType> types = AnomalyZoneSpawner.zoneAnomalyTypes(zone.type());
            if (types.isEmpty()) {
                continue;
            }
            List<String> typeIds = types.stream().map(AnomalyType::id).toList();
            int count = ArchAnomalyArtefactRules.rollCount(rng, fever);
            for (int i = 0; i < count; i++) {
                String artefactId = ArchAnomalyArtefactRules.rollArtefactId(
                        rng, typeIds, allowRareOnLocation, fever);
                spawnInZone(level, zone, dimensionId, protectedZones, artefactId, session, rng);
            }
        }
    }

    public static void finish(ServerLevel level) {
        if (level == null) {
            return;
        }
        Store.get(level).nextSession();
        discardLoaded(level);
    }

    @SubscribeEvent
    public static void onItemJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof ItemEntity item)
                || !event.loadedFromDisk()) {
            return;
        }
        CompoundTag data = item.getPersistentData();
        if (!data.getBoolean(TAG_STANDING)) {
            return;
        }
        long currentSession = Store.get(level).currentSession();
        if (data.getLong(TAG_SESSION) != currentSession) {
            event.setCanceled(true);
        }
    }

    private static void discardLoaded(ServerLevel level) {
        for (Entity entity : level.getEntities(EntityType.ITEM,
                candidate -> candidate.getPersistentData().getBoolean(TAG_STANDING))) {
            entity.discard();
        }
    }

    private static void spawnInZone(ServerLevel level, ZoneRegion zone, String dimensionId,
                                    List<ZoneRegion> protectedZones, String artefactId,
                                    long session, Random rng) {
        ItemStack stack = stackFor(level, artefactId);
        if (stack.isEmpty()) {
            return;
        }
        BlockPos landing = findLanding(level, zone, dimensionId, protectedZones, rng);
        if (landing == null) {
            return;
        }
        ItemEntity artefact = new ItemEntity(level,
                landing.getX() + 0.5D, landing.getY() + 0.6D, landing.getZ() + 0.5D, stack);
        artefact.setDefaultPickUpDelay();
        artefact.lifespan = STANDING_LIFESPAN_TICKS;
        artefact.getPersistentData().putBoolean(TAG_STANDING, true);
        artefact.getPersistentData().putLong(TAG_SESSION, session);
        if (level.addFreshEntity(artefact)) {
            level.sendParticles(ParticleTypes.END_ROD,
                    landing.getX() + 0.5D, landing.getY() + 1.0D, landing.getZ() + 0.5D,
                    6, 0.35D, 0.4D, 0.35D, 0.02D);
        }
    }

    private static BlockPos findLanding(ServerLevel level, ZoneRegion zone, String dimensionId,
                                        List<ZoneRegion> protectedZones, Random rng) {
        int minX = zone.min().getX() + 2;
        int maxX = Math.max(minX, zone.max().getX() - 2);
        int minZ = zone.min().getZ() + 2;
        int maxZ = Math.max(minZ, zone.max().getZ() - 2);
        for (int attempt = 0; attempt < 24; attempt++) {
            int x = minX + rng.nextInt(maxX - minX + 1);
            int z = minZ + rng.nextInt(maxZ - minZ + 1);
            BlockPos probe = new BlockPos(x, zone.min().getY(), z);
            if (!zone.containsHorizontal(dimensionId, probe)
                    || isProtected(protectedZones, dimensionId, probe)) {
                continue;
            }
            // Prepare the target chunk synchronously at raid deploy so standing artefacts
            // reliably exist inside distant arch-anomalies on arrival.
            int surface = level.getChunk(x >> 4, z >> 4)
                    .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            if (surface <= level.getMinBuildHeight() + 1 || surface >= level.getMaxBuildHeight() - 2) {
                continue;
            }
            BlockPos pos = new BlockPos(x, surface, z);
            if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.below()).isEmpty()) {
                continue;
            }
            return pos;
        }
        return null;
    }

    private static boolean overlapsBoundary(ZoneRegion zone, ZoneRegion boundary, String dimensionId) {
        BlockPos center = new BlockPos(
                (zone.min().getX() + zone.max().getX()) / 2,
                zone.min().getY(),
                (zone.min().getZ() + zone.max().getZ()) / 2);
        if (boundary.containsHorizontal(dimensionId, center)) {
            return true;
        }
        return zone.min().getX() <= boundary.max().getX() && zone.max().getX() >= boundary.min().getX()
                && zone.min().getZ() <= boundary.max().getZ() && zone.max().getZ() >= boundary.min().getZ();
    }

    private static List<ZoneRegion> protectedRegions(ZoneRegionStore regions, String dimensionId) {
        List<ZoneRegion> protectedZones = new ArrayList<>();
        for (ZoneRegion region : regions.all()) {
            if (!region.dimensionId().equals(dimensionId)) {
                continue;
            }
            if (region.type().equalsIgnoreCase("safe") || region.type().equalsIgnoreCase("extraction")) {
                protectedZones.add(region);
            }
        }
        return protectedZones;
    }

    private static boolean isProtected(List<ZoneRegion> protectedZones, String dimensionId, BlockPos pos) {
        for (ZoneRegion region : protectedZones) {
            if (region.containsHorizontal(dimensionId, pos)) {
                return true;
            }
        }
        return false;
    }

    private static ItemStack stackFor(ServerLevel level, String artefactId) {
        for (ArtefactContent.Entry entry : ArtefactContent.entries()) {
            if (entry.definition().id().equals(artefactId)) {
                return ArtefactItem.createFind(entry.item().get(), level.random);
            }
        }
        return ItemStack.EMPTY;
    }

    private static final class Store extends SavedData {
        private static final String NAME = "project_y_standing_artefacts";
        private long session;

        static Store get(ServerLevel level) {
            return level.getServer().overworld().getDataStorage()
                    .computeIfAbsent(Store::load, Store::new, NAME);
        }

        static Store load(CompoundTag tag) {
            Store store = new Store();
            store.session = tag.getLong("session");
            return store;
        }

        long currentSession() {
            return session;
        }

        long nextSession() {
            session++;
            setDirty();
            return session;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLong("session", session);
            return tag;
        }
    }
}
