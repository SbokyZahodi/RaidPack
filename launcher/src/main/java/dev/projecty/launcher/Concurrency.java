package dev.projecty.launcher;

import java.util.concurrent.*;

final class Concurrency {
    private Concurrency() { }
    static void join(ExecutorService pool) {
        boolean interrupted = false;
        try {
            while (!pool.isTerminated()) {
                try { pool.awaitTermination(1, TimeUnit.SECONDS); }
                catch (InterruptedException e) { interrupted = true; }
            }
        } finally { if (interrupted) Thread.currentThread().interrupt(); }
    }
}
