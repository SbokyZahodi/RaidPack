package com.raidpack.client.roaming;

import com.raidpack.ExampleMod;
import com.raidpack.anomalies.roaming.RoamingAnomalyType;
import com.raidpack.anomalies.roaming.RoamingEventKind;
import com.raidpack.anomalies.roaming.RoamingPhase;
import com.raidpack.network.RoamingAnomalyEventPacket;
import com.raidpack.network.RoamingAnomalySyncPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Client-side interpolated store of active roaming predator anomalies, their
 * recent motion trails (for earth fissures, spark wakes, dust paths), and
 * instantaneous one-shot events (bounces, strikes, eruptions, throws).
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class RoamingAnomalyClientStore {
    public static final int TRAIL_CAPACITY = 28;

    /** Smoothly interpolated client state for one roaming predator. */
    public static final class ClientRoamingState {
        private final int id;
        private final RoamingAnomalyType type;
        private final String dimensionId;
        private final long seed;

        private Vec3 prevRenderPos;
        private Vec3 currRenderPos;
        private Vec3 targetPos;
        private Vec3 vel = Vec3.ZERO;
        private float radius;

        private RoamingPhase phase = RoamingPhase.PATROL;
        private int phaseTicks;
        private int phaseDurationTicks;

        private float prevIntensity;
        private float intensity;
        private float prevSecondary;
        private float secondaryMetric;
        private int auxCounter;
        private int targetEntityId = -1;
        private long lastSyncClientTick;

        // Ring buffer of recent world positions for trails (Mole cracks, Katun crushed turf, Ball Lightning wake).
        private final Vec3[] trail = new Vec3[TRAIL_CAPACITY];
        private int trailHead;
        private int trailCount;
        private Vec3 lastTrailSample;

        ClientRoamingState(String dimensionId, RoamingAnomalySyncPacket.Entry entry, long clientTick) {
            this.id = entry.id();
            this.type = RoamingAnomalyType.fromOrdinal(entry.typeOrdinal());
            this.dimensionId = dimensionId;
            this.seed = entry.seed();
            Vec3 initial = new Vec3(entry.x(), entry.y(), entry.z());
            this.prevRenderPos = initial;
            this.currRenderPos = initial;
            this.targetPos = initial;
            this.lastTrailSample = initial;
            pushTrailPoint(initial);
            applyEntry(entry, clientTick, true);
        }

        void applyEntry(RoamingAnomalySyncPacket.Entry entry, long clientTick, boolean snap) {
            Vec3 nextTarget = new Vec3(entry.x(), entry.y(), entry.z());
            this.vel = new Vec3(entry.vx(), entry.vy(), entry.vz());
            this.radius = entry.radius();
            this.phase = RoamingPhase.fromOrdinal(entry.phaseOrdinal());
            this.phaseTicks = entry.phaseTicks();
            this.phaseDurationTicks = entry.phaseDurationTicks();
            this.targetPos = nextTarget;
            if (snap || currRenderPos.distanceToSqr(nextTarget) > 25.0D) {
                this.prevRenderPos = nextTarget;
                this.currRenderPos = nextTarget;
                this.prevIntensity = entry.intensity();
                this.prevSecondary = entry.secondaryMetric();
            }
            this.intensity = entry.intensity();
            this.secondaryMetric = entry.secondaryMetric();
            this.auxCounter = entry.auxCounter();
            this.targetEntityId = entry.targetEntityId();
            this.lastSyncClientTick = clientTick;
        }

        void clientTick() {
            this.prevRenderPos = this.currRenderPos;
            this.prevIntensity = this.intensity;
            this.prevSecondary = this.secondaryMetric;
            // Smoothly step toward latest server target + slight velocity lead to stay crisp between 10 Hz syncs.
            Vec3 desired = targetPos.add(vel.scale(0.35D));
            this.currRenderPos = new Vec3(
                    Mth.lerp(0.58D, currRenderPos.x, desired.x),
                    Mth.lerp(0.58D, currRenderPos.y, desired.y),
                    Mth.lerp(0.58D, currRenderPos.z, desired.z));
            if (currRenderPos.distanceToSqr(lastTrailSample) >= 0.42D * 0.42D) {
                pushTrailPoint(currRenderPos);
                lastTrailSample = currRenderPos;
            }
        }

        private void pushTrailPoint(Vec3 point) {
            trail[trailHead] = point;
            trailHead = (trailHead + 1) % TRAIL_CAPACITY;
            if (trailCount < TRAIL_CAPACITY) {
                trailCount++;
            }
        }

        public int id() { return id; }
        public RoamingAnomalyType type() { return type; }
        public String dimensionId() { return dimensionId; }
        public long seed() { return seed; }
        public Vec3 vel() { return vel; }
        public float radius() { return radius; }
        public RoamingPhase phase() { return phase; }
        public int phaseTicks() { return phaseTicks; }
        public int phaseDurationTicks() { return phaseDurationTicks; }
        public float intensity() { return intensity; }
        public float secondaryMetric() { return secondaryMetric; }
        public int auxCounter() { return auxCounter; }
        public int targetEntityId() { return targetEntityId; }
        public long lastSyncClientTick() { return lastSyncClientTick; }

        public float phaseProgress() {
            if (phaseDurationTicks <= 0) {
                return 0.0F;
            }
            return Mth.clamp(phaseTicks / (float) phaseDurationTicks, 0.0F, 1.0F);
        }

        public Vec3 lerpPos(float partialTick) {
            double p = Mth.clamp(partialTick, 0.0F, 1.0F);
            return new Vec3(
                    Mth.lerp(p, prevRenderPos.x, currRenderPos.x),
                    Mth.lerp(p, prevRenderPos.y, currRenderPos.y),
                    Mth.lerp(p, prevRenderPos.z, currRenderPos.z));
        }

        public float lerpIntensity(float partialTick) {
            return Mth.lerp(Mth.clamp(partialTick, 0.0F, 1.0F), prevIntensity, intensity);
        }

        public float lerpSecondary(float partialTick) {
            return Mth.lerp(Mth.clamp(partialTick, 0.0F, 1.0F), prevSecondary, secondaryMetric);
        }

        public int trailSize() {
            return trailCount;
        }

        /** Returns trail point where index 0 is oldest and trailSize()-1 is newest. */
        public Vec3 trailPoint(int index) {
            int oldest = (trailHead - trailCount + TRAIL_CAPACITY) % TRAIL_CAPACITY;
            return trail[(oldest + index) % TRAIL_CAPACITY];
        }
    }

    /** Transient one-shot visual/audio/camera event received from the server. */
    public record ClientRoamingEvent(
            int anomalyId,
            RoamingAnomalyType type,
            RoamingEventKind kind,
            Vec3 pos,
            Vec3 dir,
            float strength,
            long createdTick,
            int ttlTicks
    ) {
        public long expireTick() {
            return createdTick + ttlTicks;
        }

        public float age(long tick, float partial) {
            if (ttlTicks <= 0) {
                return 1.0F;
            }
            return Mth.clamp(((tick - createdTick) + partial) / (float) ttlTicks, 0.0F, 1.0F);
        }
    }

    private static final Map<Integer, ClientRoamingState> STATES = new HashMap<>();
    private static final CopyOnWriteArrayList<ClientRoamingEvent> EVENTS = new CopyOnWriteArrayList<>();
    private static String activeDimension = "";

    private RoamingAnomalyClientStore() {
    }

    public static void applySync(RoamingAnomalySyncPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        String dim = packet.dimensionId();
        if (!dim.equals(activeDimension)) {
            STATES.clear();
            EVENTS.clear();
            activeDimension = dim;
        }
        long now = mc.level.getGameTime();
        Set<Integer> seen = new HashSet<>(packet.entries().size() * 2);
        for (RoamingAnomalySyncPacket.Entry entry : packet.entries()) {
            RoamingAnomalyType type = RoamingAnomalyType.fromOrdinal(entry.typeOrdinal());
            if (type == null) {
                continue;
            }
            seen.add(entry.id());
            ClientRoamingState existing = STATES.get(entry.id());
            if (existing == null || existing.type() != type) {
                STATES.put(entry.id(), new ClientRoamingState(dim, entry, now));
            } else {
                existing.applyEntry(entry, now, false);
            }
        }
        STATES.keySet().retainAll(seen);
    }

    public static void applyEvent(RoamingAnomalyEventPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        RoamingAnomalyType type = RoamingAnomalyType.fromOrdinal(packet.typeOrdinal());
        RoamingEventKind kind = RoamingEventKind.fromOrdinal(packet.eventOrdinal());
        if (type == null || kind == null) {
            return;
        }
        int ttl = defaultTtl(kind);
        ClientRoamingEvent event = new ClientRoamingEvent(
                packet.anomalyId(), type, kind,
                new Vec3(packet.x(), packet.y(), packet.z()),
                new Vec3(packet.dx(), packet.dy(), packet.dz()),
                packet.strength(),
                mc.level.getGameTime(), ttl);
        EVENTS.add(event);

        double dist = mc.player == null ? 999.0D : mc.player.position().distanceTo(event.pos());
        RoamingAnomalyFeedbackClient.onEvent(event, dist);
        RoamingVisualRenderer visual = RoamingAnomalyRenderer.visualFor(type);
        if (visual != null) {
            visual.onClientEvent(mc.level, event, dist);
        }
    }

    private static int defaultTtl(RoamingEventKind kind) {
        return switch (kind) {
            case TELEGRAPH_PULSE -> 16;
            case BOUNCE -> 18;
            case STRIKE -> 22;
            case ERUPT -> 28;
            case THROW -> 26;
            case DISCHARGE -> 16;
            case SUBSIDE -> 24;
            case PHASE_SHIFT -> 16;
        };
    }

    public static Collection<ClientRoamingState> states() {
        return STATES.values();
    }

    public static ClientRoamingState get(int id) {
        return STATES.get(id);
    }

    public static List<ClientRoamingEvent> events() {
        return EVENTS;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            STATES.clear();
            EVENTS.clear();
            activeDimension = "";
            return;
        }
        if (mc.isPaused()) {
            return;
        }
        String dim = mc.level.dimension().location().toString();
        if (!dim.equals(activeDimension) && !STATES.isEmpty()) {
            STATES.clear();
            EVENTS.clear();
            activeDimension = dim;
            return;
        }
        long now = mc.level.getGameTime();
        Iterator<ClientRoamingState> it = STATES.values().iterator();
        while (it.hasNext()) {
            ClientRoamingState state = it.next();
            if (now - state.lastSyncClientTick() > 60L) {
                it.remove();
                continue;
            }
            state.clientTick();
            RoamingVisualRenderer visual = RoamingAnomalyRenderer.visualFor(state.type());
            if (visual != null && mc.player.position().distanceToSqr(state.lerpPos(1.0F)) < 64.0D * 64.0D) {
                visual.tickParticles(mc.level, state, mc.level.random);
            }
        }
        EVENTS.removeIf(e -> now >= e.expireTick());
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        STATES.clear();
        EVENTS.clear();
        activeDimension = "";
    }

    public static List<ClientRoamingState> snapshotList() {
        return new ArrayList<>(STATES.values());
    }
}
