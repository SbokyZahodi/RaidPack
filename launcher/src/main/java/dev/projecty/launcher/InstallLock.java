package dev.projecty.launcher;

import java.io.IOException;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;

public final class InstallLock implements AutoCloseable {
    private final FileChannel channel;
    private final FileLock lock;
    private InstallLock(FileChannel channel, FileLock lock) { this.channel = channel; this.lock = lock; }
    public static InstallLock acquire(Path root) throws IOException {
        FilesEx.safe(root, "launcher-state/install.lock");
        Files.createDirectories(root.resolve("launcher-state"));
        FileChannel channel = FileChannel.open(root.resolve("launcher-state/install.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            FileLock lock = channel.tryLock();
            if (lock == null) throw new IOException("Установка используется другим лаунчером или игрой");
            InstallLock result = new InstallLock(channel, lock);
            try { result.checkGame(root); return result; }
            catch (Exception e) { result.close(); throw e; }
        } catch (OverlappingFileLockException e) { channel.close(); throw new IOException("Установка занята", e); }
        catch (IOException e) { channel.close(); throw e; }
    }
    private void checkGame(Path root) throws IOException {
        Path pidPath = root.resolve("launcher-state/game-process.json");
        if (Files.exists(pidPath)) {
            var pid = Json.read(pidPath, ProcessIdentity.class);
            Optional<ProcessHandle> process = ProcessHandle.of(pid.pid);
            if (process.isPresent() && process.get().isAlive()
                    && process.get().info().startInstant().map(i -> i.toString().equals(pid.started)).orElse(true))
                throw new IOException("Игра ещё запущена. Закройте её перед обновлением");
        }
        String game = root.resolve("game").toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
        String marker = "@../launcher-state/" + argumentFileName(root);
        String argfile = root.resolve("launcher-state/" + argumentFileName(root)).toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
        boolean running = ProcessHandle.allProcesses().anyMatch(p -> p.pid() != ProcessHandle.current().pid()
                && p.info().commandLine().map(s -> s.toLowerCase(Locale.ROOT).contains(argfile) || s.contains(marker) || (s.toLowerCase(Locale.ROOT).contains(game)
                && (s.contains("BootstrapLauncher") || s.contains("net.minecraft")))).orElse(false));
        if (running) throw new IOException("Обнаружена запущенная игра в этой установке");
        Path saves = root.resolve("game/saves");
        if (Files.isDirectory(saves)) try (var dirs = Files.list(saves)) {
            for (Path world : dirs.filter(Files::isDirectory).toList()) {
                Path session = world.resolve("session.lock");
                if (!Files.isRegularFile(session)) continue;
                try (FileChannel file = FileChannel.open(session, StandardOpenOption.WRITE)) {
                    try (FileLock held = file.tryLock()) {
                        if (held == null) throw new IOException("Открыто сохранение. Закройте игру");
                    }
                } catch (OverlappingFileLockException e) { throw new IOException("Открыто сохранение", e); }
            }
        }
    }
    public record ProcessIdentity(long pid, String started) { }
    static String argumentFileName(Path root) {
        return "game-" + UUID.nameUUIDFromBytes(root.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT).getBytes(java.nio.charset.StandardCharsets.UTF_8)) + ".args";
    }
    @Override public void close() throws IOException { lock.release(); channel.close(); }
}
