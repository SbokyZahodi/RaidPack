package com.raidpack.client;

import net.minecraft.client.resources.language.I18n;

/** Human-readable server diagnostics, independent of JourneyMap and client initialization. */
public final class SimulationSquadStatus {
    private static String tr(String key, Object... args) { return I18n.get(key, args); }
    private SimulationSquadStatus() {}

    public static String describe(String presence, String denial, String detail) {
        if ("NONE".equals(denial) || "FINISHED".equals(presence)) return "";
        String message = switch (denial) {
            case "CHUNKS_NOT_READY" -> "ACTIVE".equals(presence)
                    ? tr("g1.squad.waiting_entities") : tr("g1.squad.waiting_chunks");
            case "NO_VALID_SLOTS" -> tr("g1.squad.no_valid_slots");
            case "TOO_CLOSE" -> tr("g1.squad.too_close");
            case "VISIBLE" -> tr("g1.squad.visible");
            case "RECENTLY_OBSERVED" -> tr("g1.squad.recently_observed");
            case "RESTRICTED" -> tr("g1.squad.restricted");
            case "ROUTE_BLOCKED" -> tr("g1.squad.route_blocked");
            case "BUDGET_EXHAUSTED" -> tr("g1.squad.budget_exhausted");
            case "ADAPTER_ERROR" -> tr("g1.squad.adapter_error");
            default -> denial;
        };
        return detail.isBlank() ? message : message + ": " + detail;
    }
}
