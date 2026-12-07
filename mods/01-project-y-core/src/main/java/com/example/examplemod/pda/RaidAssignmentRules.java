package com.example.examplemod.pda;

/** One raid's optional work: +15 for each completed task, -15 for each unfinished one. */
public final class RaidAssignmentRules {
    public static final int COUNT = 4;
    public static final int RATING_PER_TASK = 15;

    private RaidAssignmentRules() { }

    /** Weighted draw without replacement; apex hunts retain their deliberately rare role. */
    public static java.util.List<ProjectYPdaCatalog.Task> roll(java.util.Random random) {
        var pool = new java.util.ArrayList<>(ProjectYPdaCatalog.TASKS);
        var result = new java.util.ArrayList<ProjectYPdaCatalog.Task>();
        while (!pool.isEmpty()) {
            int total = pool.stream().mapToInt(task -> weight(task.type())).sum();
            int pick = random.nextInt(total);
            for (int index = 0; index < pool.size(); index++) {
                pick -= weight(pool.get(index).type());
                if (pick < 0) {
                    result.add(pool.remove(index));
                    break;
                }
            }
        }
        return java.util.List.copyOf(result);
    }

    private static int weight(ProjectYPdaCatalog.Type type) {
        return type == ProjectYPdaCatalog.Type.HUNTER_HUNT ? 1 : 8;
    }

    public static int ratingDelta(int completed, int issued) {
        int total = Math.max(0, issued);
        int done = Math.max(0, Math.min(completed, total));
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE,
                ((long) done * 2 - total) * RATING_PER_TASK));
    }

    public static int money(ProjectYPdaCatalog.Type type) {
        return switch (type) {
            case TERRITORY_CHECK, STASH_RAID, POTERYASHKA -> 1_500;
            case INFORMANT_EXTRACTION, MUTANT_HUNT -> 2_000;
            case SQUAD_HUNT, ARTIFACT_DELIVERY -> 2_500;
            case HUNTER_HUNT -> 3_000;
            default -> 0;
        };
    }

    public static int money(ProjectYPdaCatalog.Type type, int tier) {
        int base = money(type);
        return tier >= 2 ? base + base / 4 : base;
    }

    public static boolean delivery(ProjectYPdaCatalog.Type type) {
        return type == ProjectYPdaCatalog.Type.STASH_RAID
                || type == ProjectYPdaCatalog.Type.INFORMANT_EXTRACTION
                || type == ProjectYPdaCatalog.Type.POTERYASHKA
                || type == ProjectYPdaCatalog.Type.ARTIFACT_DELIVERY;
    }
}
