package com.example.examplemod.content.watch;

/** Four seven-segment digits, minutes/seconds. No local countdown competes with the server. */
public final class WatchDisplay {
    private static final int[] DIGITS = {0x3f, 0x06, 0x5b, 0x4f, 0x66, 0x6d, 0x7d, 0x07, 0x7f, 0x6f};
    private WatchDisplay() { }

    public static int[] segments(boolean raid, int remainingSeconds) {
        if (!raid) return new int[]{0x40, 0x40, 0x40, 0x40};
        int seconds = Math.max(0, Math.min(99 * 60 + 59, remainingSeconds));
        return new int[]{DIGITS[seconds / 600], DIGITS[seconds / 60 % 10],
                DIGITS[seconds % 60 / 10], DIGITS[seconds % 10]};
    }
}
