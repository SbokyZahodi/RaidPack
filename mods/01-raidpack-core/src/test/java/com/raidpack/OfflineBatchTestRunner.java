package com.raidpack;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Runs offline JavaExec-style main(String[]) checks inside a single JVM so
 * routine builds do not pay ~1s of JVM startup per test.
 */
public final class OfflineBatchTestRunner {
    private record Timing(String name, long millis) { }

    private OfflineBatchTestRunner() { }

    public static void main(String[] args) throws Exception {
        if (args.length == 5 && "--parallel-forks".equals(args[0])) {
            runParallelForks(args[1], args[2], Path.of(args[3]), Integer.parseInt(args[4]));
            return;
        }
        if (args.length != 1) {
            throw new IllegalArgumentException("Expected path to TSV test manifest");
        }
        List<String> lines = readManifest(Path.of(args[0]));
        List<Timing> timings = new ArrayList<>(lines.size());
        long totalStart = System.nanoTime();
        for (String line : lines) {
            String[] parts = line.split("\t", -1);
            String taskName = parts[0];
            String className = parts[1];
            String[] testArgs = new String[parts.length - 2];
            System.arraycopy(parts, 2, testArgs, 0, testArgs.length);
            long start = System.nanoTime();
            try {
                Class<?> testClass = Class.forName(className);
                Method main = testClass.getDeclaredMethod("main", String[].class);
                main.setAccessible(true);
                main.invoke(null, (Object) testArgs);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                long ms = (System.nanoTime() - start) / 1_000_000L;
                System.err.println("FAILED [" + taskName + "] " + className + " (" + ms + " ms):");
                cause.printStackTrace(System.err);
                if (cause instanceof Error err) throw err;
                if (cause instanceof Exception ex) throw ex;
                throw new RuntimeException(cause);
            } catch (Throwable t) {
                System.err.println("FAILED [" + taskName + "] " + className + ":");
                t.printStackTrace(System.err);
                throw t;
            }
            long ms = (System.nanoTime() - start) / 1_000_000L;
            timings.add(new Timing(taskName, ms));
        }
        long totalMs = (System.nanoTime() - totalStart) / 1_000_000L;
        timings.sort(Comparator.comparingLong(Timing::millis).reversed());
        StringBuilder top = new StringBuilder();
        int limit = Math.min(8, timings.size());
        for (int i = 0; i < limit; i++) {
            if (i > 0) top.append(", ");
            Timing t = timings.get(i);
            top.append(t.name()).append('=').append(t.millis()).append("ms");
        }
        System.out.printf("Batch unit tests passed: %d tests in %.2fs (slowest: %s)%n",
                timings.size(), totalMs / 1000.0, top);
    }

    private static void runParallelForks(String javaExe, String cpArgFile, Path manifestPath, int workers) throws Exception {
        List<String> lines = readManifest(manifestPath);
        if (lines.isEmpty()) {
            return;
        }
        int poolSize = Math.max(1, Math.min(workers, lines.size()));
        ExecutorService pool = Executors.newFixedThreadPool(poolSize);
        long totalStart = System.nanoTime();
        record ForkResult(String name, String className, int exitCode, long millis, String output) { }
        try {
            List<Callable<ForkResult>> calls = new ArrayList<>(lines.size());
            for (String line : lines) {
                String[] parts = line.split("\t", -1);
                String taskName = parts[0];
                String className = parts[1];
                List<String> cmd = new ArrayList<>(parts.length + 2);
                cmd.add(javaExe);
                cmd.add("@" + cpArgFile);
                cmd.add(className);
                for (int i = 2; i < parts.length; i++) {
                    cmd.add(parts[i]);
                }
                calls.add(() -> {
                    long start = System.nanoTime();
                    ProcessBuilder pb = new ProcessBuilder(cmd);
                    pb.redirectErrorStream(true);
                    Process p = pb.start();
                    String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                    int code = p.waitFor();
                    long ms = (System.nanoTime() - start) / 1_000_000L;
                    return new ForkResult(taskName, className, code, ms, out);
                });
            }
            List<Future<ForkResult>> futures = pool.invokeAll(calls);
            List<Timing> timings = new ArrayList<>(lines.size());
            List<ForkResult> failures = new ArrayList<>();
            for (Future<ForkResult> future : futures) {
                ForkResult r = future.get();
                timings.add(new Timing(r.name(), r.millis()));
                if (r.exitCode() != 0) {
                    failures.add(r);
                }
            }
            if (!failures.isEmpty()) {
                for (ForkResult f : failures) {
                    System.err.println("FAILED [" + f.name() + "] " + f.className() + " (exit " + f.exitCode() + ", " + f.millis() + " ms):");
                    System.err.println(f.output());
                }
                throw new AssertionError(failures.size() + " isolated registry test(s) failed");
            }
            long totalMs = (System.nanoTime() - totalStart) / 1_000_000L;
            timings.sort(Comparator.comparingLong(Timing::millis).reversed());
            StringBuilder top = new StringBuilder();
            int limit = Math.min(6, timings.size());
            for (int i = 0; i < limit; i++) {
                if (i > 0) top.append(", ");
                Timing t = timings.get(i);
                top.append(t.name()).append('=').append(t.millis()).append("ms");
            }
            System.out.printf("Batch isolated registry tests passed: %d tests in %.2fs (%d parallel JVMs; slowest: %s)%n",
                    timings.size(), totalMs / 1000.0, poolSize, top);
        } finally {
            pool.shutdownNow();
        }
    }

    private static List<String> readManifest(Path path) throws IOException {
        List<String> out = new ArrayList<>();
        for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            if (!line.isBlank()) out.add(line);
        }
        return out;
    }
}
