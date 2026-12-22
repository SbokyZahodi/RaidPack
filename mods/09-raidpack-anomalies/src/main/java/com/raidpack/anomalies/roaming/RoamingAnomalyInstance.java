package com.raidpack.anomalies.roaming;

import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Authoritative server-side runtime state of a single roaming predator anomaly.
 * Pure state container driven at 20 Hz by its type-specific {@link RoamingAnomalyBehavior}.
 */
public final class RoamingAnomalyInstance {
    private final int id;
    private final RoamingAnomalyType type;
    private final String dimensionId;
    private final String boundaryId;
    private final long seed;
    private final boolean persistent;
    private final long expiresAtTick;

    private Vec3 homePos;
    private double leashRadius;
    private Vec3 pos;
    private Vec3 prevPos;
    private Vec3 vel = Vec3.ZERO;
    private float radius;

    private RoamingPhase phase = RoamingPhase.PATROL;
    private int phaseTicks;
    private int phaseDurationTicks;

    /** Primary normalized visual/audio intensity in [0..1]. */
    private float intensity;
    /** Secondary type-specific telemetry in [0..1] (e.g. Vortex tension, Katun bounce flash, Mole mound height). */
    private float secondaryMetric;
    /** Small synced integer counter (e.g. Katun pass count 1..3, bounce count). */
    private int auxCounter;
    /** Currently locked target entity ID on client, or -1 if none. */
    private int targetEntityId = -1;
    private UUID targetUuid;

    // Server-only behavior scratch registers (keeps behaviors stateless/singleton & zero-allocation).
    private double customDouble0;
    private double customDouble1;
    private double customDouble2;
    private double customDouble3;
    private int customInt0;
    private int customInt1;
    private int customInt2;
    private int customInt3;
    private Vec3 customVec0 = Vec3.ZERO;
    private Vec3 customVec1 = Vec3.ZERO;
    private long lastTickedGameTime = Long.MIN_VALUE;

    public RoamingAnomalyInstance(int id, RoamingAnomalyType type, String dimensionId, String boundaryId,
                                  Vec3 homePos, double leashRadius, long seed,
                                  boolean persistent, long expiresAtTick) {
        this.id = id;
        this.type = type;
        this.dimensionId = dimensionId;
        this.boundaryId = boundaryId == null ? "" : boundaryId;
        this.homePos = homePos;
        this.leashRadius = Math.max(12.0D, leashRadius);
        this.pos = homePos;
        this.prevPos = homePos;
        this.radius = type.defaultRadius();
        this.seed = seed;
        this.persistent = persistent;
        this.expiresAtTick = expiresAtTick;
    }

    public int id() { return id; }
    public RoamingAnomalyType type() { return type; }
    public String dimensionId() { return dimensionId; }
    public String boundaryId() { return boundaryId; }
    public long seed() { return seed; }
    public boolean persistent() { return persistent; }
    public long expiresAtTick() { return expiresAtTick; }

    public Vec3 homePos() { return homePos; }
    public void setHomePos(Vec3 homePos) { this.homePos = homePos; }
    public double leashRadius() { return leashRadius; }
    public void setLeashRadius(double leashRadius) { this.leashRadius = Math.max(8.0D, leashRadius); }

    public Vec3 pos() { return pos; }
    public Vec3 prevPos() { return prevPos; }
    public Vec3 vel() { return vel; }
    public float radius() { return radius; }
    public void setRadius(float radius) { this.radius = Math.max(0.35F, radius); }

    public void moveTo(Vec3 nextPos, Vec3 nextVel) {
        this.prevPos = this.pos;
        this.pos = nextPos;
        this.vel = nextVel;
    }

    public void setVel(Vec3 vel) {
        this.vel = vel;
    }

    public void snapTo(Vec3 nextPos) {
        this.prevPos = nextPos;
        this.pos = nextPos;
    }

    public RoamingPhase phase() { return phase; }
    public int phaseTicks() { return phaseTicks; }
    public int phaseDurationTicks() { return phaseDurationTicks; }

    public void setPhase(RoamingPhase nextPhase, int expectedDurationTicks) {
        this.phase = nextPhase;
        this.phaseTicks = 0;
        this.phaseDurationTicks = Math.max(0, expectedDurationTicks);
    }

    public void advancePhaseTick() {
        this.phaseTicks++;
    }

    public float phaseProgress() {
        if (phaseDurationTicks <= 0) {
            return 0.0F;
        }
        return Math.min(1.0F, Math.max(0.0F, phaseTicks / (float) phaseDurationTicks));
    }

    public float intensity() { return intensity; }
    public void setIntensity(float intensity) {
        this.intensity = Math.max(0.0F, Math.min(1.0F, intensity));
    }

    public float secondaryMetric() { return secondaryMetric; }
    public void setSecondaryMetric(float secondaryMetric) {
        this.secondaryMetric = Math.max(0.0F, Math.min(1.0F, secondaryMetric));
    }

    public int auxCounter() { return auxCounter; }
    public void setAuxCounter(int auxCounter) { this.auxCounter = auxCounter; }

    public int targetEntityId() { return targetEntityId; }
    public UUID targetUuid() { return targetUuid; }

    public void setTarget(UUID uuid, int entityId) {
        this.targetUuid = uuid;
        this.targetEntityId = entityId;
    }

    public void clearTarget() {
        this.targetUuid = null;
        this.targetEntityId = -1;
    }

    public double customDouble0() { return customDouble0; }
    public void setCustomDouble0(double v) { this.customDouble0 = v; }
    public double customDouble1() { return customDouble1; }
    public void setCustomDouble1(double v) { this.customDouble1 = v; }
    public double customDouble2() { return customDouble2; }
    public void setCustomDouble2(double v) { this.customDouble2 = v; }
    public double customDouble3() { return customDouble3; }
    public void setCustomDouble3(double v) { this.customDouble3 = v; }

    public int customInt0() { return customInt0; }
    public void setCustomInt0(int v) { this.customInt0 = v; }
    public int customInt1() { return customInt1; }
    public void setCustomInt1(int v) { this.customInt1 = v; }
    public int customInt2() { return customInt2; }
    public void setCustomInt2(int v) { this.customInt2 = v; }
    public int customInt3() { return customInt3; }
    public void setCustomInt3(int v) { this.customInt3 = v; }

    public Vec3 customVec0() { return customVec0; }
    public void setCustomVec0(Vec3 v) { this.customVec0 = v == null ? Vec3.ZERO : v; }
    public Vec3 customVec1() { return customVec1; }
    public void setCustomVec1(Vec3 v) { this.customVec1 = v == null ? Vec3.ZERO : v; }

    public long lastTickedGameTime() { return lastTickedGameTime; }
    public void setLastTickedGameTime(long t) { this.lastTickedGameTime = t; }
}
