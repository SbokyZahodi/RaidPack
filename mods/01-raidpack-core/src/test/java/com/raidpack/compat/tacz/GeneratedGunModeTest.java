package com.raidpack.compat.tacz;

import com.tacz.guns.api.item.gun.FireMode;

import java.util.Arrays;
import java.util.List;

/** Pure checks for default fire-mode selection and missing-mode detection; no Minecraft started. */
public final class GeneratedGunModeTest {
    public static void main(String[] args) {
        // SPAS-12: [SEMI, BURST] must select SEMI instead of leaving UNKNOWN
        check(FireMode.SEMI == GeneratedGunMode.selectDefault(List.of(FireMode.SEMI, FireMode.BURST)),
                "SPAS-12 [SEMI, BURST] must default to SEMI");
        // M16A4 / B93R style: [BURST, SEMI] must preserve gun's primary mode BURST
        check(FireMode.BURST == GeneratedGunMode.selectDefault(List.of(FireMode.BURST, FireMode.SEMI)),
                "[BURST, SEMI] must default to BURST");
        // Rifles/SMGs with AUTO still prefer AUTO regardless of list order
        check(FireMode.AUTO == GeneratedGunMode.selectDefault(List.of(FireMode.SEMI, FireMode.AUTO)),
                "[SEMI, AUTO] must prefer AUTO");
        check(FireMode.AUTO == GeneratedGunMode.selectDefault(List.of(FireMode.BURST, FireMode.SEMI, FireMode.AUTO)),
                "[BURST, SEMI, AUTO] must prefer AUTO");
        // Single-mode semi-automatic / bolt-action / pump guns
        check(FireMode.SEMI == GeneratedGunMode.selectDefault(List.of(FireMode.SEMI)),
                "[SEMI] must default to SEMI");
        // Skip UNKNOWN / null entries before picking first valid mode
        check(FireMode.SEMI == GeneratedGunMode.selectDefault(Arrays.asList(null, FireMode.UNKNOWN, FireMode.SEMI)),
                "must skip null and UNKNOWN");
        check(GeneratedGunMode.selectDefault(List.of(FireMode.UNKNOWN)) == null,
                "only UNKNOWN yields null");
        check(GeneratedGunMode.selectDefault(List.of()) == null, "empty list yields null");
        check(GeneratedGunMode.selectDefault(null) == null, "null list yields null");

        // Valid stored modes pass through resolveMissing untouched (never resets player choice)
        check(FireMode.SEMI == GeneratedGunMode.resolveMissing(FireMode.SEMI, null), "SEMI passes through");
        check(FireMode.BURST == GeneratedGunMode.resolveMissing(FireMode.BURST, null), "BURST passes through");
        check(FireMode.AUTO == GeneratedGunMode.resolveMissing(FireMode.AUTO, null), "AUTO passes through");
        check(FireMode.UNKNOWN == GeneratedGunMode.resolveMissing(FireMode.UNKNOWN, null),
                "UNKNOWN with null stack safely stays UNKNOWN");

        // Raw NBT missing/corrupt detection
        check(GeneratedGunMode.isMissingFireModeTag(null), "null tag is missing");
        check(GeneratedGunMode.isMissingFireModeTag(""), "empty tag is missing");
        check(GeneratedGunMode.isMissingFireModeTag("UNKNOWN"), "UNKNOWN tag is missing");
        check(GeneratedGunMode.isMissingFireModeTag("INVALID_MODE"), "corrupt tag is missing");
        check(!GeneratedGunMode.isMissingFireModeTag("SEMI"), "SEMI tag is valid");
        check(!GeneratedGunMode.isMissingFireModeTag("BURST"), "BURST tag is valid");
        check(!GeneratedGunMode.isMissingFireModeTag("AUTO"), "AUTO tag is valid");

        System.out.println("GeneratedGunModeTest OK (no Minecraft started).");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
