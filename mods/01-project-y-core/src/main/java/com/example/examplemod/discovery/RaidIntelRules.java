package com.example.examplemod.discovery;

/** Pure rules shared by server validation, client descriptions and offline checks. */
public final class RaidIntelRules {
    public static final int SEARCH_RADIUS = 40;
    public enum Status { UNREAD, READ, FOUND, EXPIRED }
    public record SearchArea(int x, int z, int radius) { }

    private RaidIntelRules() { }

    public static Status status(String itemSession, String activeSession,
                                boolean read, boolean found) {
        if (itemSession == null || itemSession.isBlank()
                || !itemSession.equals(activeSession)) {
            return Status.EXPIRED;
        }
        return found ? Status.FOUND : read ? Status.READ : Status.UNREAD;
    }

    public static SearchArea searchArea(int targetX, int targetZ, double angle, int offset) {
        if (!Double.isFinite(angle) || offset < 16 || offset > 30) {
            throw new IllegalArgumentException("Search area offset must be 16..30 blocks");
        }
        return new SearchArea(targetX + (int) Math.round(Math.cos(angle) * offset),
                targetZ + (int) Math.round(Math.sin(angle) * offset), SEARCH_RADIUS);
    }
}
