package com.example.examplemod.client;

/** Human-readable server diagnostics, independent of JourneyMap and client initialization. */
public final class SimulationSquadStatus {
    private SimulationSquadStatus() {}

    public static String describe(String presence, String denial, String detail) {
        if ("NONE".equals(denial) || "FINISHED".equals(presence)) return "";
        String message = switch (denial) {
            case "CHUNKS_NOT_READY" -> "ACTIVE".equals(presence)
                    ? "ожидание загрузки сущностей" : "ожидание загрузки чанков";
            case "NO_VALID_SLOTS" -> "не удалось разместить отряд";
            case "TOO_CLOSE" -> "слишком близко к игроку или заброске";
            case "VISIBLE" -> "место появления видно игроку";
            case "RECENTLY_OBSERVED" -> "место недавно посещено";
            case "RESTRICTED" -> "защищённая зона";
            case "ROUTE_BLOCKED" -> "маршрут непроходим";
            case "BUDGET_EXHAUSTED" -> "достигнут лимит активных NPC";
            case "ADAPTER_ERROR" -> "ошибка создания NPC";
            default -> denial;
        };
        return detail.isBlank() ? message : message + ": " + detail;
    }
}
