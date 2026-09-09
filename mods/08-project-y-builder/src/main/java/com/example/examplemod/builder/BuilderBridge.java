package com.example.examplemod.builder;

import com.example.examplemod.ExampleMod;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.UUID;

/** Each server session owns its bridge; an ephemeral port prevents stale bridge reuse. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class BuilderBridge {
    private static Process process;
    private static URI endpoint;
    private static String token;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    private static synchronized void start() throws Exception {
        if (process != null && process.isAlive() && endpoint != null) return;
        stop();
        Path directory = Path.of(System.getProperty("user.dir"), "config", "project-y-builder");
        Files.createDirectories(directory);
        Path script = directory.resolve("codex-bridge.mjs");
        try (var input = BuilderBridge.class.getResourceAsStream("/codex-bridge.mjs")) {
            if (input == null) throw new IllegalStateException("Missing bridge resource");
            Files.copy(input, script, StandardCopyOption.REPLACE_EXISTING);
        }
        Path schema = directory.resolve("plan-schema.json");
        try (var input = BuilderBridge.class.getResourceAsStream("/plan-schema.json")) {
            if (input == null) throw new IllegalStateException("Missing plan schema resource");
            Files.copy(input, schema, StandardCopyOption.REPLACE_EXISTING);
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

    static String ask(String payload) {
        try {
            start();
            URI uri; String secret;
            synchronized (BuilderBridge.class) { uri = endpoint; secret = token; }
            var request = HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(11))
                    .header("Authorization", "Bearer " + secret).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            var response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new IllegalStateException(response.body());
            return response.body();
        } catch (Exception error) { throw new IllegalStateException(error.getMessage(), error); }
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) { stop(); }

    private static synchronized void stop() {
        if (process != null) {
            process.descendants().forEach(child -> child.destroy());
            process.destroy();
        }
        process = null;
        endpoint = null;
    }
}
