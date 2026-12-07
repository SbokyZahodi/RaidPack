package com.example.examplemod.ai.mutant;

/** Registry-independent base trophy prices shared by registration and contract economics. */
public final class MutantPartPrices {
    private MutantPartPrices() { }
    public static int price(String kind) {
        return switch (kind) {
            case "boar" -> 2_000;
            case "flesh" -> 1_800;
            case "dog" -> 2_200;
            case "pseudodog" -> 3_500;
            case "snork" -> 5_000;
            case "krovosos" -> 8_000;
            case "chimera" -> 12_000;
            case "pseudogigant" -> 15_000;
            case "tushkan" -> 800;
            case "cat" -> 1_200;
            default -> 0;
        };
    }
}
