package com.projecty.coremod.test;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Runs coremod bytecode checks inside a single JVM so routine builds avoid
 * spawning dozens of separate Java processes.
 */
public final class CoremodBatchTestRunner {
    private record Timing(String name, long millis) { }

    private CoremodBatchTestRunner() { }

    public static void main(String[] args) throws Exception {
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
        System.out.printf("Batch coremod tests passed: %d tests in %.2fs (slowest: %s)%n",
                timings.size(), totalMs / 1000.0, top);
    }

    private static List<String> readManifest(Path path) throws IOException {
        List<String> out = new ArrayList<>();
        for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            if (!line.isBlank()) out.add(line);
        }
        return out;
    }
}
