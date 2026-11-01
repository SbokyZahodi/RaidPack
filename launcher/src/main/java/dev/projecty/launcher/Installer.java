package dev.projecty.launcher;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

public final class Installer {
    public record Progress(String phase, String detail, long done, long total) { }
    public record State(Release release, Minecraft.Plan plan, String javaHome) { }
    record Change(String path, boolean old, boolean replacement) { }
    record Journal(String transaction, List<Change> changes) { }
    private final Path root;
    private final Net net;
    private final Consumer<Progress> progress;
    private final java.util.function.IntConsumer checkpoint;
    public Installer(Path root, Net net, Consumer<Progress> progress) { this(root, net, progress, n -> { }); }
    Installer(Path root, Net net, Consumer<Progress> progress, java.util.function.IntConsumer checkpoint) {
        this.root = root.toAbsolutePath().normalize(); this.net = net; this.progress = progress; this.checkpoint = checkpoint;
    }
    public State current() throws IOException {
        Path file = FilesEx.safe(root, "launcher-state/current.json");
        return Files.exists(file) ? Json.read(file, State.class) : null;
    }
    public List<String> verify() throws IOException {
        try (InstallLock ignored = InstallLock.acquire(root)) {
            recover(); State state = current();
            if (state == null) return List.of("Игра не установлена");
            List<String> broken = new ArrayList<>();
            for (Release.Artifact f : state.release.files()) {
                if ("seed".equals(f.policy()) && Files.exists(FilesEx.safe(root.resolve("game"), f.path()))) continue;
                if (!Net.valid(FilesEx.safe(root.resolve("game"), f.path()), f)) broken.add(f.path());
            }
            for (Minecraft.CheckedFile f : state.plan.files()) if (!f.valid(root)) broken.add(f.path());
            if (!Files.isRegularFile(FilesEx.safe(root, state.javaHome + "/bin/javaw.exe"))) broken.add("Java 17");
            Path receipt = FilesEx.safe(root, state.javaHome.substring(0, state.javaHome.indexOf('/', "runtimes/".length())) + "/runtime-files.json");
            if (!Files.exists(receipt)) broken.add("Манифест Java 17");
            else for (Minecraft.CheckedFile f : Json.read(receipt, Minecraft.CheckedFile[].class)) if (!f.valid(root)) broken.add(f.path());
            Path mods = root.resolve("game/mods");
            Set<String> known = new HashSet<>(); state.release.files().forEach(f -> known.add(f.path().toLowerCase(Locale.ROOT)));
            if (Files.isDirectory(mods)) try (var walk = Files.walk(mods)) {
                for (Path file : walk.filter(Files::isRegularFile).toList()) {
                    String relative = root.resolve("game").relativize(file).toString().replace('\\', '/');
                    if (relative.endsWith(".jar") && !known.contains(relative.toLowerCase(Locale.ROOT))) broken.add("Посторонний мод: " + relative);
                }
            }
            return broken;
        }
    }
    public void install(Release release) throws Exception {
        release.validate();
        try (InstallLock ignored = InstallLock.acquire(root)) {
            recover(); State previous = current();
            if (previous != null && release.sequence() < previous.release.sequence()) throw new IOException("Автоматическое понижение версии запрещено");
            Files.createDirectories(root.resolve("game"));
            long size = 0;
            for (var file : release.files()) size = Math.addExact(size, file.size());
            // Full staging + rollback, runtime + download cache, one additional character, Minecraft assets reserve.
            long needed = Math.addExact(Math.multiplyExact(size, 4), Math.addExact(Math.multiplyExact(release.java().unpackedSize(), 2), 4L * 1024 * 1024 * 1024));
            if (Files.getFileStore(root).getUsableSpace() < needed) throw new IOException("Недостаточно места: требуется резерв " + (needed / 1024 / 1024) + " МБ");
            String tx = UUID.randomUUID().toString();
            Path staging = FilesEx.safe(root, "staging/" + tx);
            Files.createDirectories(staging.resolve("game"));
            try {
                downloadFiles(release, staging);
                verifyTemplate(staging.resolve("game"), release);
                String javaHome = prepareJava(release);
                progress.accept(new Progress("Подготовка Minecraft", "Minecraft 1.20.1 · Forge 47.4.10", 0, 0));
                Minecraft.Plan plan = null;
                if (previous != null && previous.release.forgeInstaller().sha256().equals(release.forgeInstaller().sha256())) {
                    boolean intact = true;
                    for (Minecraft.CheckedFile f : previous.plan.files()) if (!f.valid(root)) { intact = false; break; }
                    if (intact) plan = previous.plan;
                }
                if (plan == null) plan = new Minecraft(root, net, progress).prepare(release, javaHome);
                State next = new State(release, plan, javaHome);
                activate(staging, next, previous, tx);
                progress.accept(new Progress("Готово к запуску", release.title(), 1, 1));
            } finally { if (Files.exists(staging)) FilesEx.deleteTree(staging); }
        }
    }
    private void downloadFiles(Release release, Path staging) throws Exception {
        AtomicLong done = new AtomicLong(); long total = release.files().stream().mapToLong(Release.Artifact::size).sum();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Future<?>> jobs = new ArrayList<>();
        try {
            for (var f : release.files()) jobs.add(pool.submit(() -> {
                try {
                    Path installed = FilesEx.safe(root.resolve("game"), f.path());
                    Path target = FilesEx.safe(staging.resolve("game"), f.path());
                    Files.createDirectories(target.getParent());
                    AtomicLong fileDone = new AtomicLong();
                    java.util.function.LongConsumer transferred = n -> {
                        long before = fileDone.get(), after = Math.min(f.size(), before + n);
                        fileDone.set(after); long current = done.addAndGet(after - before);
                        progress.accept(new Progress("Загрузка игры", f.path(), current, total));
                    };
                    // Always stage publisher bytes for seeds; activation preserves an existing user file.
                    if (Net.valid(installed, f)) Files.copy(installed, target);
                    else Files.copy(net.download(f, root.resolve("cache/sha256"), transferred), target);
                    transferred.accept(f.size() - fileDone.get());
                } catch (Exception e) { throw new CompletionException(e); }
            }));
            for (Future<?> job : jobs) job.get();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause(); if (cause instanceof CompletionException) cause = cause.getCause();
            if (cause instanceof Exception ex) throw ex; throw e;
        } finally {
            jobs.forEach(j -> j.cancel(true)); pool.shutdownNow();
            Concurrency.join(pool);
        }
    }
    private String prepareJava(Release release) throws Exception {
        var java = release.java(); String directory = "runtimes/" + java.archive().sha256();
        Path target = FilesEx.safe(root, directory);
        Path executable = FilesEx.safe(target, java.home() + "/bin/javaw.exe");
        Path receipt = target.resolve("runtime-files.json");
        if (Files.isRegularFile(executable) && Files.exists(receipt)) {
            Minecraft.CheckedFile[] files = Json.read(receipt, Minecraft.CheckedFile[].class);
            if (files.length > 0 && Arrays.stream(files).allMatch(f -> { try { return f.valid(root); } catch (IOException e) { return false; } })) return directory + "/" + java.home();
        }
        Path archive = net.download(java.archive(), root.resolve("cache/sha256"), n -> { });
        Path stage = FilesEx.safe(root, "staging/java-" + UUID.randomUUID());
        try {
            FilesEx.unzip(archive, stage, java.unpackedSize(), 20000);
            if (!Files.isRegularFile(FilesEx.safe(stage, java.home() + "/bin/javaw.exe"))
                    || !Files.isRegularFile(FilesEx.safe(stage, java.home() + "/bin/java.exe"))) throw new IOException("Java runtime не содержит исполняемых файлов");
            String info = Files.readString(FilesEx.safe(stage, java.home() + "/release"));
            if (!info.contains("JAVA_VERSION=\"" + java.version() + "\"") || !info.contains("OS_ARCH=\"x86_64\""))
                throw new IOException("Версия или архитектура Java не соответствует релизу");
            List<Minecraft.CheckedFile> checks = new ArrayList<>();
            try (var walk = Files.walk(stage)) {
                for (Path path : walk.filter(Files::isRegularFile).toList()) checks.add(new Minecraft.CheckedFile(directory + "/" + stage.relativize(path).toString().replace('\\', '/'), FilesEx.hash(path), "SHA-256"));
            }
            Json.write(stage.resolve("runtime-files.json"), checks);
            if (Files.exists(target)) FilesEx.deleteTree(target);
            Json.move(stage, target);
        } finally { FilesEx.deleteTree(stage); }
        return directory + "/" + java.home();
    }
    static void verifyTemplate(Path game, Release release) throws IOException {
        Path template = game.resolve("projecty/projecty-world");
        Set<String> expected = new HashSet<>();
        for (String line : Files.readAllLines(template.resolve("project_y_template.sha256"))) {
            if (!line.matches("[a-f0-9]{64}  .+")) throw new IOException("Повреждён манифест шаблона");
            String name = line.substring(66);
            if (!Release.managed("projecty/projecty-world/" + name) || name.equals("project_y_template.sha256") || !expected.add(name.toLowerCase(Locale.ROOT))
                    || !FilesEx.hash(FilesEx.safe(template, name)).equals(line.substring(0, 64))) throw new IOException("Повреждён файл шаблона: " + name);
        }
        Set<String> actual = new HashSet<>();
        for (var f : release.files()) if (f.path().startsWith("projecty/projecty-world/") && !f.path().endsWith("/project_y_template.sha256")) actual.add(f.path().substring(24).toLowerCase(Locale.ROOT));
        if (!actual.equals(expected)) throw new IOException("Состав карты не совпадает с манифестом шаблона");
        Nbt.verifyCleanTemplate(template.resolve("level.dat"));
    }
    void activate(Path staging, State next, State previous, String tx) throws IOException {
        progress.accept(new Progress("Установка обновления", "Сохранения персонажей остаются на месте", 0, 0));
        List<Change> changes = new ArrayList<>(); Set<String> nextFiles = new HashSet<>();
        for (var f : next.release.files()) {
            nextFiles.add(f.path().toLowerCase(Locale.ROOT));
            Path target = FilesEx.safe(root.resolve("game"), f.path());
            if ("seed".equals(f.policy()) && Files.exists(target)) continue;
            if (Net.valid(target, f)) continue;
            changes.add(new Change("game/" + f.path(), Files.exists(target), true));
        }
        if (previous != null) for (var f : previous.release.files()) {
            if (!nextFiles.contains(f.path().toLowerCase(Locale.ROOT)) && !"seed".equals(f.policy())
                    && Files.exists(FilesEx.safe(root.resolve("game"), f.path()))) changes.add(new Change("game/" + f.path(), true, false));
        }
        Json.write(staging.resolve("launcher-state/current.json"), next);
        changes.add(new Change("launcher-state/current.json", Files.exists(root.resolve("launcher-state/current.json")), true));
        Journal journal = new Journal(tx, changes);
        Json.write(root.resolve("launcher-state/transaction.json"), journal);
        try {
            int step = 0; checkpoint.accept(step++);
            for (Change change : changes) {
                Path target = FilesEx.safe(root, change.path), backup = FilesEx.safe(root, "rollback/" + tx + "/" + change.path);
                if (change.old) Json.move(target, backup);
                checkpoint.accept(step++);
                if (change.replacement) Json.move(FilesEx.safe(staging, change.path), target);
                checkpoint.accept(step++);
            }
            // A durable commit marker distinguishes a completed transaction from an interrupted one.
            Json.write(root.resolve("rollback/" + tx + "/committed.json"), Map.of("release", next.release.id()));
            checkpoint.accept(step);
            Files.delete(root.resolve("launcher-state/transaction.json"));
        } catch (IOException e) { recover(); throw e; }
    }
    public void recover() throws IOException {
        Path journalPath = FilesEx.safe(root, "launcher-state/transaction.json");
        if (!Files.exists(journalPath)) return;
        Journal journal = Json.read(journalPath, Journal.class);
        if (!journal.transaction.matches("[a-f0-9-]{36}")) throw new IOException("Повреждён журнал установки");
        if (!Files.exists(FilesEx.safe(root, "rollback/" + journal.transaction + "/committed.json"))) {
            List<Change> reverse = new ArrayList<>(journal.changes); Collections.reverse(reverse);
            for (Change change : reverse) {
                if (!change.path.equals("launcher-state/current.json") && !(change.path.startsWith("game/") && Release.managed(change.path.substring(5))))
                    throw new IOException("Некорректный путь в журнале");
                Path target = FilesEx.safe(root, change.path), backup = FilesEx.safe(root, "rollback/" + journal.transaction + "/" + change.path);
                if (Files.exists(backup)) { Files.deleteIfExists(target); Json.move(backup, target); }
                else if (!change.old) Files.deleteIfExists(target);
            }
        }
        Files.delete(journalPath);
    }
}
