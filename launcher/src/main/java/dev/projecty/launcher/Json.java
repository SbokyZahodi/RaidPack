package dev.projecty.launcher;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

public final class Json {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private Json() { }
    public static <T> T read(Path path, Class<T> type) throws IOException {
        try { return GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), type); }
        catch (RuntimeException e) { throw new IOException("Некорректный JSON: " + path.getFileName(), e); }
    }
    public static void write(Path path, Object value) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        Path temp = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(temp, GSON.toJson(value), StandardCharsets.UTF_8);
        try (var file = java.nio.channels.FileChannel.open(temp, StandardOpenOption.WRITE)) { file.force(true); }
        move(temp, path);
    }
    public static void move(Path from, Path to) throws IOException {
        Files.createDirectories(to.toAbsolutePath().getParent());
        try { Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException e) { Files.move(from, to, StandardCopyOption.REPLACE_EXISTING); }
    }
}
