package dev.projecty.launcher;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.*;

/** Offline release tooling. No upload, Git push or mutable author-world operations. */
public final class Publisher {
    public record Source(String path, String source, String sha256, long size, String policy, String delivery,
                         String license, String attribution, List<String> urls) { }
    public record Lock(int schema, String profile, List<Source> files) { }
    public record Inventory(String path, long size, String sha256, String status) { }
    private Publisher() { }
    public static void keygen(Path privateFile, Path publicFile) throws Exception {
        if (Files.exists(privateFile) || Files.exists(publicFile)) throw new IOException("Ключ уже существует; перезапись запрещена");
        KeyPair keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Secrets.write(privateFile, Base64.getEncoder().encode(keys.getPrivate().getEncoded()));
        Files.writeString(publicFile, Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()), StandardOpenOption.CREATE_NEW);
    }
    public static void sign(Path source, Path keyFile, Path destination) throws Exception {
        if (Files.exists(destination)) throw new IOException("Подписанный документ уже существует: используйте новую версию");
        byte[] payload = Files.readAllBytes(source);
        Signature signature = Signature.getInstance("Ed25519");
        signature.initSign(KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(Files.readString(keyFile).trim()))));
        signature.update(payload);
        Json.write(destination, new Feed.Envelope(Base64.getEncoder().encodeToString(payload), Base64.getEncoder().encodeToString(signature.sign())));
    }
    public static List<Inventory> inventory(Path game) throws IOException {
        List<Inventory> files = new ArrayList<>();
        for (String dir : List.of("mods", "config", "defaultconfigs", "resourcepacks", "shaderpacks", "tacz", "project-y-agent")) {
            Path folder = FilesEx.safe(game, dir); if (!Files.isDirectory(folder)) continue;
            try (var walk = Files.walk(folder)) {
                for (Path file : walk.filter(Files::isRegularFile).sorted().toList()) {
                    String name = game.relativize(file).toString().replace('\\', '/');
                    if (name.endsWith(".disabled") || name.endsWith(".bak") || name.endsWith(".log")) continue;
                    FilesEx.safe(game, name);
                    files.add(new Inventory(name, Files.size(file), FilesEx.hash(file), "review-source-license-and-player-scope"));
                }
            }
        }
        return files;
    }
    public static void template(Path accepted, Path output) throws Exception {
        accepted = accepted.toAbsolutePath().normalize(); output = output.toAbsolutePath().normalize();
        if (output.startsWith(accepted) || accepted.startsWith(output)) throw new IOException("Экспорт должен находиться вне исходного шаблона");
        if (!accepted.getFileName().toString().equals("projecty-world") || Files.exists(output)) throw new IOException("Нужны защищённый projecty-world и новый каталог экспорта");
        Path manifest = FilesEx.safe(accepted, "project_y_template.sha256");
        String originalHash = FilesEx.hash(manifest);
        List<String> lines = Files.readAllLines(manifest); Set<String> names = new TreeSet<>();
        for (String line : lines) {
            if (!line.matches("[a-f0-9]{64}  .+")) throw new IOException("Некорректный исходный шаблон");
            String name = line.substring(66);
            if (!Release.managed("projecty/projecty-world/" + name) || name.equals("project_y_template.sha256") || !names.add(name)
                    || !FilesEx.hash(FilesEx.safe(accepted, name)).equals(line.substring(0, 64))) throw new IOException("Не прошёл проверку файл исходного шаблона: " + name);
        }
        Path target = output.resolve("projecty/projecty-world");
        try {
            Files.createDirectories(target);
            for (String name : names) {
                Path from = FilesEx.safe(accepted, name), to = FilesEx.safe(target, name); Files.createDirectories(to.getParent());
                if (name.equals("level.dat")) Nbt.cleanCopy(from, to); else Files.copy(from, to);
            }
            // The original template is read twice to detect concurrent changes; it is never changed here.
            if (!FilesEx.hash(manifest).equals(originalHash)) throw new IOException("Исходный шаблон изменился во время экспорта");
            for (String line : lines) if (!FilesEx.hash(FilesEx.safe(accepted, line.substring(66))).equals(line.substring(0, 64))) throw new IOException("Исходник изменён параллельно");
            StringBuilder next = new StringBuilder();
            for (String name : names) next.append(FilesEx.hash(FilesEx.safe(target, name))).append("  ").append(name).append('\n');
            Files.writeString(target.resolve("project_y_template.sha256"), next, StandardOpenOption.CREATE_NEW);
            Nbt.verifyCleanTemplate(target.resolve("level.dat"));
        } catch (Exception e) { if (Files.exists(output)) FilesEx.deleteTree(output); throw e; }
    }
    public static void pack(Path payload, Path lockFile, Path draft, Path out, String baseUrl) throws Exception {
        payload = payload.toAbsolutePath().normalize(); out = out.toAbsolutePath().normalize();
        if (out.startsWith(payload) || payload.startsWith(out)) throw new IOException("Выход релиза должен находиться вне payload");
        new Net().uri(baseUrl);
        Lock lock = Json.read(lockFile, Lock.class); Release description = Json.read(draft, Release.class);
        if (lock.schema != 1 || !"player".equals(lock.profile) || lock.files == null || lock.files.isEmpty()) throw new IOException("Требуется player lock");
        if (Files.exists(out)) throw new IOException("Каталог выпуска уже существует. Версии неизменяемы");
        List<Release.Artifact> artifacts = new ArrayList<>();
        // Validate all bytes/rights before creating an output directory.
        for (Source source : lock.files) {
            if (!Set.of("owned", "mirror", "direct").contains(source.delivery) || source.license == null || source.license.isBlank()
                    || source.attribution == null || source.attribution.isBlank()) throw new IOException("Не рассмотрены права: " + source.path);
            Path file = FilesEx.safe(payload, source.source);
            if (!Files.isRegularFile(file) || Files.size(file) != source.size || !FilesEx.hash(file).equals(source.sha256)) throw new IOException("Lock не соответствует файлу: " + source.path);
            List<String> urls;
            if (source.delivery.equals("direct")) {
                if (source.urls == null || source.urls.isEmpty()) throw new IOException("Нет прямой ссылки автора: " + source.path);
                for (String url : source.urls) new Net().uri(url);
                urls = source.urls;
            } else urls = List.of(baseUrl.replaceAll("/+$", "") + "/objects/" + source.sha256);
            artifacts.add(new Release.Artifact(source.path, source.size, source.sha256, urls, source.policy));
        }
        Release release = new Release(description.schema(), description.id(), description.sequence(), description.channel(), description.title(), description.notes(),
                description.minecraft(), description.forge(), description.saveSchema(), description.map(), description.java(), description.forgeInstaller(), artifacts);
        release.validate();
        Files.createDirectories(out);
        try {
            Path check = out.resolve("template-check/game");
            for (int i = 0; i < lock.files.size(); i++) {
                Source source = lock.files.get(i); Path file = FilesEx.safe(payload, source.source);
                if (!source.delivery.equals("direct")) {
                    Path object = out.resolve("objects/" + source.sha256); Files.createDirectories(object.getParent());
                    if (!Files.exists(object)) Files.copy(file, object);
                }
                if (source.path.startsWith("projecty/projecty-world/")) {
                    Path target = FilesEx.safe(check, source.path); Files.createDirectories(target.getParent()); Files.copy(file, target);
                }
            }
            Installer.verifyTemplate(check, release);
            Nbt.verifyCleanTemplate(check.resolve("projecty/projecty-world/level.dat"));
            FilesEx.deleteTree(out.resolve("template-check"));
            Json.write(out.resolve("release.json"), release);
        } catch (Exception e) { FilesEx.deleteTree(out); throw e; }
    }
    public static void channel(Path releasePath, String releaseUrl, int validDays, Path out) throws Exception {
        Release release = Json.read(releasePath, Release.class); release.validate(); new Net().uri(releaseUrl);
        if (validDays < 1 || validDays > 30 || Files.exists(out)) throw new IOException("Срок 1–30 дней, файл не должен существовать");
        Json.write(out, new Release.Channel(1, release.channel(), release.sequence(), releaseUrl, FilesEx.hash(releasePath), Instant.now().plusSeconds(validDays * 86400L).toString()));
    }
}
