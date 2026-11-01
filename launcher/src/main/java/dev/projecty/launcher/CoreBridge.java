package dev.projecty.launcher;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Private JSON-lines pipe between Electron main and the installer. Tokens never cross it. */
public final class CoreBridge {
    private static final Gson WIRE = new Gson();
    private static final Set<String> ACTIONS = Set.of("snapshot", "check", "install", "repair", "verify", "login", "logout", "play", "settings", "cancel", "app-check", "app-install");
    private final Bootstrap config;
    private Settings settings;
    private final PrintStream out;
    private final Net net = new Net();
    private final Auth auth;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "installer-worker"));
    private final AtomicLong lastProgress = new AtomicLong();
    private volatile boolean busy, playing, cancelled;
    private volatile Thread operation;
    private Release latest;
    private Installer.State installed;
    private String accountName = "";
    private AppUpdate.Prepared appUpdate;
    public CoreBridge(Bootstrap config, Settings settings, PrintStream out) { this.config = config; this.settings = settings; this.out = out; this.auth = new Auth(config.microsoftClientId()); }
    public void serve(InputStream input) throws Exception {
        try { reload(); } catch (IOException e) { send("error", "", message(e)); }
        send("snapshot", "", snapshot());
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                try {
                    if (line.length() > 65536) throw new IOException("Слишком большой запрос");
                    JsonObject request = JsonParser.parseString(line).getAsJsonObject();
                    accept(request.get("id").getAsString(), request.get("action").getAsString(), request.has("payload") ? request.getAsJsonObject("payload") : new JsonObject());
                } catch (Exception e) { send("error", "", message(e)); }
            }
        } finally {
            // A running game keeps its update lock even after the Electron window closes.
            if (!playing) { cancelled = true; Thread active = operation; if (active != null) active.interrupt(); }
            worker.shutdown();
        }
    }
    void accept(String id, String action, JsonObject payload) throws IOException {
        if (id == null || !id.matches("[A-Za-z0-9-]{1,80}") || !ACTIONS.contains(action)) throw new IOException("Недопустимая команда лаунчера");
        if (action.equals("snapshot")) { send("snapshot", id, snapshot()); return; }
        if (action.equals("cancel")) {
            if (busy && !playing) { cancelled = true; Thread active = operation; if (active != null) active.interrupt(); }
            send("done", id, Map.of("cancelRequested", !playing)); return;
        }
        if (busy) { send("error", id, "Дождитесь завершения текущей операции"); return; }
        busy = true; playing = action.equals("play"); cancelled = false; send("snapshot", id, snapshot());
        worker.submit(() -> {
            operation = Thread.currentThread();
            try {
                if (cancelled) throw new InterruptedException();
                execute(action, payload); send("done", id, Map.of("action", action));
            } catch (InterruptedException | CancellationException e) { send("cancelled", id, "Операция отменена. Проверенные загрузки сохранены"); Thread.currentThread().interrupt(); }
            catch (Exception e) { send("error", id, message(e)); }
            finally { operation = null; busy = false; playing = false; send("snapshot", id, snapshot()); }
        });
    }
    private Installer installer() throws IOException { return new Installer(settings.root(), net, this::progress); }
    private void reload() throws IOException { installed = installer().current(); }
    private void execute(String action, JsonObject payload) throws Exception {
        switch (action) {
            case "check" -> { latest = new Feed(net, config).latest(settings.channel(), settings.root().resolve("launcher-state")); }
            case "install" -> {
                if (latest == null) latest = new Feed(net, config).latest(settings.channel(), settings.root().resolve("launcher-state"));
                installer().install(latest); reload();
            }
            case "repair" -> { if (installed == null) throw new IOException("Игра ещё не установлена"); installer().install(installed.release()); reload(); }
            case "verify" -> {
                var broken = installer().verify();
                if (!broken.isEmpty()) throw new IOException("Требуется проверка: " + String.join(", ", broken.subList(0, Math.min(4, broken.size()))));
                send("notice", "", "Все управляемые файлы целы");
            }
            case "login" -> { accountName = auth.login().name(); }
            case "logout" -> { auth.logout(); accountName = ""; }
            case "play" -> {
                Auth.Account session = auth.refresh(); accountName = session.name();
                Launch.play(settings.root(), net, session, settings.memoryMb(), config.microsoftClientId(), text -> send("notice", "", text));
            }
            case "settings" -> {
                Settings next = new Settings(payload.get("dataDirectory").getAsString(), payload.get("channel").getAsString(), payload.get("memoryMb").getAsInt());
                next.save(); settings = next; latest = null; appUpdate = null; reload();
            }
            case "app-check" -> { try (InstallLock ignored = InstallLock.acquire(settings.root())) { appUpdate = AppUpdate.prepare(config, net, settings.root()); } send("notice", "", appUpdate == null ? "Установлена актуальная версия лаунчера" : "Загружена версия " + appUpdate.version()); }
            case "app-install" -> {
                if (appUpdate == null) throw new IOException("Сначала скачайте обновление лаунчера");
                try (InstallLock ignored = InstallLock.acquire(settings.root())) { new ProcessBuilder(appUpdate.verifiedInstaller().toString()).start(); }
                send("quit", "", "Установщик лаунчера запущен");
            }
            default -> throw new IOException("Недопустимая операция");
        }
    }
    Map<String, Object> snapshot() {
        Map<String, Object> value = new LinkedHashMap<>(); value.put("version", "0.2.0"); value.put("settings", settings);
        value.put("configured", config.channels().containsKey(settings.channel())); value.put("authConfigured", !config.microsoftClientId().isBlank());
        value.put("account", accountName); value.put("hasSession", auth.hasSession()); value.put("busy", busy); value.put("playing", playing);
        value.put("installed", summary(installed == null ? null : installed.release())); value.put("available", summary(latest));
        value.put("appUpdate", appUpdate == null ? "" : appUpdate.version()); return value;
    }
    private static Object summary(Release release) {
        return release == null ? null : Map.of("id", release.id(), "title", release.title(), "notes", release.notes(), "map", release.map(), "minecraft", release.minecraft(), "forge", release.forge());
    }
    private void progress(Installer.Progress value) {
        long now = System.nanoTime(), before = lastProgress.get();
        if (value.total() > 0 && value.done() < value.total() && now - before < TimeUnit.MILLISECONDS.toNanos(100)) return;
        lastProgress.set(now); send("progress", "", value);
    }
    private synchronized void send(String type, String id, Object data) { out.println(WIRE.toJson(Map.of("type", type, "id", id, "data", data))); out.flush(); }
    private static String message(Exception e) { return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }
}
