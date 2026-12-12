package com.raidpack.builder;

import com.raidpack.ExampleMod;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraft.network.chat.Component;
// import net.minecraftforge.fml.common.Mod; // временно отключено вместе с подпиской выше
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

/**
 * Each server session owns its bridge; an ephemeral port prevents stale bridge reuse.
 * Backend is selected by PROJECT_Y_BUILDER_BACKEND: `opencode` (default,
 * configured OpenCode model) or `codex` (local Codex CLI).
 */
// TEMPORARILY DISABLED (2026-12-09): строительный модуль отключён по просьбе пользователя.
// Раскомментировать две строки ниже и вернуть импорт Mod, чтобы включить обратно.
// @Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class BuilderBridge {
    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
    private static Process process;
    private static URI endpoint;
    private static String token;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    private static synchronized void start() throws Exception {
        if (process != null && process.isAlive() && endpoint != null) return;
        stop();
        String backend = System.getenv("PROJECT_Y_BUILDER_BACKEND");
        if (backend == null || backend.isBlank()) backend = "opencode";
        backend = backend.trim().toLowerCase(Locale.ROOT);
        if (!backend.equals("opencode") && !backend.equals("codex"))
            throw new IllegalStateException("Unknown PROJECT_Y_BUILDER_BACKEND: " + backend + " (expected opencode or codex)");
        boolean codex = backend.equals("codex");
        Path directory = Path.of(System.getProperty("user.dir"), "config", "project-y-builder");
        Files.createDirectories(directory);
        Path script = directory.resolve(codex ? "codex-bridge.mjs" : "opencode-bridge.mjs");
        copyResource(codex ? "/codex-bridge.mjs" : "/opencode-bridge.mjs", script);
        // Схема используется Codex (--output-schema); OpenCode валидирует план без неё.
        copyResource("/plan-schema.json", directory.resolve("plan-schema.json"));
        for (String name : new String[]{"builder-plan.mjs", "builder-scene.mjs", "builder-preview.mjs", "builder-cycle.mjs", "builder-placement.mjs"})
            copyResource("/" + name, directory.resolve(name));
        if (!codex) {
            // Bridge-scoped конфиг; explicit --model in the bridge preserves the configured model.
            copyResource("/builder-opencode.json", directory.resolve("opencode.json"));
        }
        token = UUID.randomUUID().toString();
        ProcessBuilder builder = new ProcessBuilder("node", script.toString()).directory(directory.toFile());
        builder.environment().put("PROJECT_Y_BRIDGE_TOKEN", token);
        builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        process = builder.start();
        try {
            // Холодный старт Node на Windows (особенно с активным антивирусом) бывает дольше 10 секунд.
            long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
            var reader = process.inputReader();
            while (!reader.ready()) {
                if (!process.isAlive()) throw new IllegalStateException("Node bridge exited during startup");
                if (System.nanoTime() > deadline) throw new IllegalStateException("Node bridge startup timed out");
                Thread.sleep(50);
            }
            String line = reader.readLine();
            if (line == null || !line.startsWith("READY ")) throw new IllegalStateException("Invalid bridge handshake");
            int port = Integer.parseInt(line.substring(6));
            if (port < 1 || port > 65535) throw new IllegalStateException("Invalid bridge port");
            endpoint = URI.create("http://127.0.0.1:" + port + "/build");
        } catch (Exception error) { stop(); throw error; }
    }

    private static void copyResource(String resource, Path target) throws Exception {
        try (var input = BuilderBridge.class.getResourceAsStream(resource)) {
            if (input == null) throw new IllegalStateException("Missing bridge resource: " + resource);
            Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static String ask(String payload, long budgetMs) {
        long deadline = System.nanoTime() + Duration.ofMillis(budgetMs).toNanos();
        try {
            start();
            URI uri; String secret;
            synchronized (BuilderBridge.class) { uri = endpoint; secret = token; }
            long remaining = (deadline - System.nanoTime()) / 1_000_000;
            if (remaining <= 0) throw new IllegalStateException(tr("g3.builder.time_limit"));
            var request = HttpRequest.newBuilder(uri).timeout(Duration.ofMillis(remaining))
                    .header("Authorization", "Bearer " + secret).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            var response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new IllegalStateException(response.body());
            return response.body();
        } catch (HttpTimeoutException error) {
            throw new IllegalStateException(tr("g3.builder.time_limit_shorten"), error);
        } catch (InterruptedException error) {
            // Closing the HTTP request aborts the CLI in Node; its finally blocks clean temporary files.
            Thread.currentThread().interrupt();
            throw new IllegalStateException(tr("g3.builder.job_cancelled"), error);
        } catch (Exception error) { throw new IllegalStateException(error.getMessage(), error); }
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) { stop(); BuilderService.clearSession(); }

    private static synchronized void stop() {
        if (process != null) {
            process.descendants().forEach(child -> child.destroy());
            process.destroy();
        }
        process = null;
        endpoint = null;
    }
}
