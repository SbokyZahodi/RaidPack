package dev.projecty.launcher;

import java.io.IOException;
import java.nio.file.*;

public record Settings(String dataDirectory, String channel, int memoryMb) {
    public static Path location() { return Path.of(System.getenv().getOrDefault("LOCALAPPDATA", System.getProperty("user.home")), "ProjectY", "settings.json"); }
    public static Settings load() throws IOException {
        return Files.exists(location()) ? Json.read(location(), Settings.class)
                : new Settings(location().getParent().toString(), "alpha", 6144);
    }
    public Path root() throws IOException {
        Path path = Path.of(dataDirectory).toAbsolutePath().normalize();
        if (!path.isAbsolute() || path.toString().startsWith("\\\\") || path.getParent() == null
                || path.toString().toLowerCase(java.util.Locale.ROOT).contains("prismlauncher"))
            throw new IOException("Выберите отдельную локальную папку для установки Project Y");
        for (Path parent = path; parent != null; parent = parent.getParent())
            if (Files.exists(parent.resolve("PROJECT_RULES.md")) || Files.exists(parent.resolve("mmc-pack.json")))
                throw new IOException("Не используйте рабочий проект или Prism instance для установки игрока");
        FilesEx.safe(path, "launcher-state");
        return path;
    }
    public void save() throws IOException {
        if (!java.util.Set.of("alpha", "stable").contains(channel) || memoryMb < 2048 || memoryMb > 32768)
            throw new IOException("RAM должна быть от 2048 до 32768 МБ; канал — alpha или stable");
        root(); Json.write(location(), this);
    }
}
