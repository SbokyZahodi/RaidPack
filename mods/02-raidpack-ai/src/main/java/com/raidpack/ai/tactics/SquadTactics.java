package com.raidpack.ai.tactics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pure-Java squad fire-and-maneuver ("bounding overwatch") coordinator.
 *
 * <p>Ensures that in any 2+ fighter squad at least one shooter stays on
 * overwatch/suppression while another bounds to a fresh cover position or
 * flanking sector, and reserves chosen cover spots so allies spread out.</p>
 */
public final class SquadTactics {
    public static final long MANEUVER_LEASE_TICKS = 95L;
    public static final double COVER_RESERVE_RADIUS = 2.6;

    public enum Role { OVERWATCH, MANEUVER, RECOVERING }

    public enum FlankSector {
        LEFT(-1), CENTER(0), RIGHT(1);
        private final int sign;
        FlankSector(int sign) { this.sign = sign; }
        public int sign() { return sign; }
    }

    public record MemberSnapshot(
            UUID id,
            boolean hasLos,
            boolean canShoot,
            boolean reloading,
            boolean healing,
            boolean pinned,
            WeaponClass weapon,
            double healthRatio,
            long lastManeuverEndTick,
            boolean heavySuppressor
    ) {
        public MemberSnapshot(
                UUID id,
                boolean hasLos,
                boolean canShoot,
                boolean reloading,
                boolean healing,
                boolean pinned,
                WeaponClass weapon,
                double healthRatio,
                long lastManeuverEndTick
        ) {
            this(id, hasLos, canShoot, reloading, healing, pinned, weapon, healthRatio, lastManeuverEndTick, false);
        }
    }

    public record Directive(Role role, FlankSector sector, boolean shouldSuppress, boolean allyNeedsCover) {
        public static final Directive SOLO = new Directive(Role.MANEUVER, FlankSector.CENTER, false, false);
    }

    private record Reservation(double x, double z, long untilTick) {}

    private final Map<UUID, Long> maneuverLeaseUntil = new HashMap<>();
    private final Map<UUID, FlankSector> sectors = new HashMap<>();
    private final Map<UUID, Reservation> coverReservations = new HashMap<>();
    private final Map<UUID, Directive> currentDirectives = new HashMap<>();
    private long lastUpdateTick = Long.MIN_VALUE;

    /** Recomputes squad roles and flank sectors for all active fighters in this squad. */
    public Map<UUID, Directive> assign(long now, List<MemberSnapshot> members) {
        lastUpdateTick = now;
        pruneReservations(now);
        currentDirectives.clear();
        if (members == null || members.isEmpty()) {
            maneuverLeaseUntil.clear();
            return Map.of();
        }
        if (members.size() == 1) {
            MemberSnapshot solo = members.get(0);
            Role role = solo.reloading() || solo.healing() || solo.pinned() ? Role.RECOVERING
                    : (solo.heavySuppressor() ? Role.OVERWATCH : Role.MANEUVER);
            Directive dir = new Directive(role, FlankSector.CENTER,
                    role == Role.OVERWATCH && solo.heavySuppressor(), false);
            currentDirectives.put(solo.id(), dir);
            return Map.copyOf(currentDirectives);
        }

        // Remove expired or absent leases.
        Map<UUID, MemberSnapshot> byId = new HashMap<>();
        for (MemberSnapshot m : members) byId.put(m.id(), m);
        maneuverLeaseUntil.entrySet().removeIf(e -> !byId.containsKey(e.getKey()) || now >= e.getValue());
        sectors.keySet().retainAll(byId.keySet());

        assignSectors(members);

        // Classify recovering vs combat-capable members.
        List<MemberSnapshot> active = new ArrayList<>();
        List<MemberSnapshot> recovering = new ArrayList<>();
        for (MemberSnapshot m : members) {
            if (m.reloading() || m.healing() || m.pinned()) {
                recovering.add(m);
                maneuverLeaseUntil.remove(m.id());
            } else {
                active.add(m);
            }
        }

        // How many fighters may bound simultaneously while leaving at least 1 on overwatch?
        int maxManeuvering = active.size() <= 1 ? 0 : active.size() >= 4 ? 2 : 1;

        // Keep valid ongoing maneuver leases if enough overwatch remains.
        List<UUID> movers = new ArrayList<>();
        for (MemberSnapshot m : active) {
            if (m.heavySuppressor() && m.hasLos()) {
                maneuverLeaseUntil.remove(m.id());
                continue;
            }
            Long until = maneuverLeaseUntil.get(m.id());
            if (until != null && now < until && movers.size() < maxManeuvering) {
                movers.add(m.id());
            }
        }

        // Ensure at least one shooter with LOS/ability to fire stays on overwatch.
        long overwatchCapable = active.stream()
                .filter(m -> !movers.contains(m.id()) && m.canShoot())
                .count();
        if (overwatchCapable == 0 && !movers.isEmpty()) {
            // Pull back a mover to hold overwatch if nobody else can cover.
            UUID pulled = movers.remove(movers.size() - 1);
            maneuverLeaseUntil.remove(pulled);
        }

        // Grant fresh maneuver leases if slots are available and at least one shooter covers.
        if (movers.size() < maxManeuvering) {
            List<MemberSnapshot> candidates = active.stream()
                    .filter(m -> !movers.contains(m.id()))
                    .filter(m -> !(m.heavySuppressor() && m.hasLos()))
                    .sorted(Comparator
                            .comparingInt((MemberSnapshot m) -> m.heavySuppressor() ? 1 : 0)
                            .thenComparingLong(MemberSnapshot::lastManeuverEndTick)
                            .thenComparingInt(m -> m.weapon() == WeaponClass.CLOSE ? 0
                                    : m.weapon() == WeaponClass.ASSAULT ? 1 : 2)
                            .thenComparingInt(m -> m.hasLos() ? 1 : 0))
                    .toList();
            for (MemberSnapshot candidate : candidates) {
                if (movers.size() >= maxManeuvering) break;
                long remainingCover = active.stream()
                        .filter(m -> !m.id().equals(candidate.id()) && !movers.contains(m.id()) && m.canShoot())
                        .count();
                if (remainingCover < 1) continue;
                movers.add(candidate.id());
                maneuverLeaseUntil.put(candidate.id(), now + MANEUVER_LEASE_TICKS);
            }
        }

        boolean anyoneMovingOrRecovering = !movers.isEmpty() || !recovering.isEmpty();

        for (MemberSnapshot m : recovering) {
            currentDirectives.put(m.id(), new Directive(Role.RECOVERING, sectorOf(m.id()), false, false));
        }
        for (MemberSnapshot m : active) {
            if (movers.contains(m.id())) {
                currentDirectives.put(m.id(), new Directive(Role.MANEUVER, sectorOf(m.id()), false, false));
            } else {
                // Overwatch fighter suppresses when a teammate bounds/recovers; heavy suppressors always keep fire up.
                currentDirectives.put(m.id(), new Directive(Role.OVERWATCH, sectorOf(m.id()),
                        anyoneMovingOrRecovering || m.heavySuppressor(), anyoneMovingOrRecovering));
            }
        }
        return Map.copyOf(currentDirectives);
    }

    /** Called when a maneuvering member completes its bound, freeing the slot for a teammate. */
    public void completeManeuver(UUID member) {
        maneuverLeaseUntil.remove(member);
    }

    public Directive directive(UUID member) {
        return currentDirectives.getOrDefault(member, Directive.SOLO);
    }

    public void reserveCover(UUID member, double x, double z, long untilTick) {
        if (member != null) {
            coverReservations.put(member, new Reservation(x, z, untilTick));
        }
    }

    public void releaseCover(UUID member) {
        if (member != null) {
            coverReservations.remove(member);
        }
    }

    public boolean isReservedByOther(UUID member, double x, double z, long now) {
        double r2 = COVER_RESERVE_RADIUS * COVER_RESERVE_RADIUS;
        for (Map.Entry<UUID, Reservation> entry : coverReservations.entrySet()) {
            if (entry.getKey().equals(member)) continue;
            Reservation res = entry.getValue();
            if (now >= res.untilTick()) continue;
            double dx = res.x() - x;
            double dz = res.z() - z;
            if (dx * dx + dz * dz <= r2) return true;
        }
        return false;
    }

    public long lastUpdateTick() { return lastUpdateTick; }

    private void pruneReservations(long now) {
        Iterator<Map.Entry<UUID, Reservation>> it = coverReservations.entrySet().iterator();
        while (it.hasNext()) {
            if (now >= it.next().getValue().untilTick()) it.remove();
        }
    }

    private void assignSectors(List<MemberSnapshot> members) {
        List<MemberSnapshot> ordered = new ArrayList<>(members);
        ordered.sort(Comparator.comparing(MemberSnapshot::id));
        FlankSector[] pattern = { FlankSector.LEFT, FlankSector.RIGHT, FlankSector.CENTER };
        for (int i = 0; i < ordered.size(); i++) {
            UUID id = ordered.get(i).id();
            sectors.putIfAbsent(id, pattern[i % pattern.length]);
        }
        // If two fighters ended up on the same side when 2+ are alive, rebalance cleanly.
        if (ordered.size() == 2 && sectors.get(ordered.get(0).id()) == sectors.get(ordered.get(1).id())) {
            sectors.put(ordered.get(0).id(), FlankSector.LEFT);
            sectors.put(ordered.get(1).id(), FlankSector.RIGHT);
        }
    }

    private FlankSector sectorOf(UUID id) {
        return sectors.getOrDefault(id, FlankSector.CENTER);
    }
}
