package dev.projecty.launcher;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

public final class Launch {
    private Launch() { }
    public static List<String> arguments(Path root, Installer.State state, Auth.Account account, int memory, String clientId) throws IOException {
        if (account == null || account.expiresAt() <= Instant.now().getEpochSecond()) throw new IOException("Сессия истекла. Повторите вход");
        if (memory < 2048 || memory > 32768) throw new IOException("Недопустимый объём памяти");
        Minecraft.Plan plan = state.plan();
        Map<String, String> values = new HashMap<>();
        // Java 17 reads @files in the Windows system code page. Keep installation paths
        // relative to game/ so an English Windows can also launch a Cyrillic data folder.
        values.put("root", ".."); values.put("auth_player_name", account.name()); values.put("auth_uuid", account.uuid());
        values.put("auth_access_token", account.accessToken()); values.put("auth_xuid", account.xuid()); values.put("clientid", clientId);
        values.put("version_name", plan.version()); values.put("version_type", "release"); values.put("user_type", "msa");
        values.put("game_directory", "."); values.put("assets_root", "../cache/assets");
        FilesEx.safe(root, plan.natives());
        values.put("assets_index_name", plan.assetsIndex()); values.put("natives_directory", "../" + plan.natives());
        values.put("launcher_name", "ProjectY"); values.put("launcher_version", "0.2.0"); values.put("classpath_separator", File.pathSeparator);
        String libraryDir = plan.natives().substring(0, plan.natives().lastIndexOf('/')) + "/libraries";
        FilesEx.safe(root, libraryDir); values.put("library_directory", "../" + libraryDir);
        values.put("classpath", replace(plan.classpath(), values));
        List<String> args = new ArrayList<>(); args.add("-Xms1024M"); args.add("-Xmx" + memory + "M");
        args.add("-javaagent:project-y-agent/project-y-early-agent.jar");
        for (String arg : plan.jvm()) args.add(replace(arg, values));
        args.add(plan.mainClass()); for (String arg : plan.game()) args.add(replace(arg, values));
        return List.copyOf(args);
    }
    private static String replace(String value, Map<String, String> values) throws IOException {
        for (int i = 0; i < 3; i++) for (var entry : values.entrySet()) value = value.replace("${" + entry.getKey() + "}", entry.getValue());
        if (value.contains("${")) throw new IOException("Неизвестная переменная в аргументах запуска");
        return value;
    }
    public static void writeArguments(Path file, List<String> args) throws IOException {
        List<String> lines = new ArrayList<>();
        for (String arg : args) {
            if (arg.indexOf('\n') >= 0 || arg.indexOf('\r') >= 0 || arg.indexOf('\0') >= 0) throw new IOException("Недопустимый аргумент Java");
            lines.add("\"" + arg.replace("\\", "\\\\").replace("\"", "\\\"") + "\"");
        }
        java.nio.charset.Charset encoding = java.nio.charset.Charset.forName(System.getProperty("native.encoding", java.nio.charset.Charset.defaultCharset().name()));
        try {
            var encoded = encoding.newEncoder().onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(String.join(System.lineSeparator(), lines)));
            byte[] bytes = new byte[encoded.remaining()]; encoded.get(bytes); Secrets.write(file, bytes);
        } catch (java.nio.charset.CharacterCodingException e) { throw new IOException("Аргумент Java не представим в системной кодировке Windows", e); }
    }
    /** Called only from an explicit player click. Automated checks only construct arguments. */
    public static int play(Path root, Net net, Auth.Account account, int memory, String clientId, Consumer<String> status) throws Exception {
        Installer installer = new Installer(root, net, p -> { });
        List<String> broken = installer.verify();
        if (!broken.isEmpty()) throw new IOException("Требуется восстановление файлов: " + broken.get(0));
        try (InstallLock ignored = InstallLock.acquire(root)) {
            installer.recover(); Installer.State state = installer.current();
            List<String> args = arguments(root, state, account, memory, clientId);
            String argName = InstallLock.argumentFileName(root);
            Path file = FilesEx.safe(root, "launcher-state/" + argName); writeArguments(file, args);
            Path pid = root.resolve("launcher-state/game-process.json");
            Files.createDirectories(root.resolve("game/logs"));
            Process game = null;
            try {
                game = new ProcessBuilder(FilesEx.safe(root, state.javaHome() + "/bin/javaw.exe").toString(), "@../launcher-state/" + argName)
                        .directory(root.resolve("game").toFile()).redirectErrorStream(true).start();
                Json.write(pid, new InstallLock.ProcessIdentity(game.pid(), game.info().startInstant().orElse(Instant.now()).toString()));
                status.accept("Игра запущена · обновление будет доступно после выхода");
                try (BufferedReader in = game.inputReader(StandardCharsets.UTF_8);
                     BufferedWriter out = Files.newBufferedWriter(root.resolve("game/logs/launcher-game.log"), StandardCharsets.UTF_8)) {
                    String line;
                    while ((line = in.readLine()) != null) {
                        out.write(line.replace(account.accessToken(), "[REDACTED]")); out.newLine();
                    }
                }
                int exit = game.waitFor(); status.accept(exit == 0 ? "Игра закрыта" : "Игра завершилась с кодом " + exit);
                return exit;
            } finally {
                // Even disk/log failures must not release the update lock while the child still uses JARs.
                boolean interrupted = false;
                if (game != null) while (game.isAlive()) try { game.waitFor(); } catch (InterruptedException e) { interrupted = true; }
                Files.deleteIfExists(file); Files.deleteIfExists(pid);
                if (interrupted) Thread.currentThread().interrupt();
            }
        }
    }
}
