package com.example.examplemod.client.vegetation;

import java.util.function.LongSupplier;

/** Cooperative CPU budget, checked before each scan column or leaf, never after a whole tile. */
final class GrassWorkBudget {
    private final LongSupplier clock;
    private final long start, nanos;
    private int remaining;

    GrassWorkBudget(long nanos, int units) { this(nanos, units, System::nanoTime); }

    GrassWorkBudget(long nanos, int units, LongSupplier clock) {
        this.clock = clock;
        this.start = clock.getAsLong();
        this.nanos = nanos;
        this.remaining = units;
    }

    boolean take() {
        if (remaining <= 0 || clock.getAsLong() - start >= nanos) return false;
        remaining--;
        return true;
    }
}
