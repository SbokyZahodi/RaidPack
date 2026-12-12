package com.raidpack.world;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;

/** Offline map snapshot storage; deliberately independent of Minecraft classes. */
public final class ProjectYCharacterTemplate {
    public static final String WORLD_ID = "projecty-world";
    public static final String DIRECTORY = "projecty";
    public static final String MANIFEST = "project_y_template.sha256";
    private static final Set<String> ROOT_FILES = Set.of(
            "level.dat", "project_y_zones.json", "project_y_raid_life.json");
    private static final Set<String> ROOT_DIRECTORIES = Set.of(
            "region", "poi", "entities", "customnpcs", "datapacks", "serverconfig");
    private static final Set<String> DIMENSION_DIRECTORIES = Set.of("region", "poi");
    private static final Set<String> GENERATED_DATA = Set.of(
            "project_y_regions.dat", "project_y_zone_annotations.dat", "project_y_hideout.dat",
            "JMPlayerSettings.dat", "capabilities.dat", "WorldUUID.dat");

    private ProjectYCharacterTemplate() {
    }

    public static Path source(Path gameDirectory) {
        return gameDirectory.resolve(DIRECTORY).resolve(WORLD_ID);
    }

    public static boolean isSnapshotFile(Path relative) {
        if (relative.getNameCount() == 0) {
            return false;
        }
        String first = relative.getName(0).toString();
        if (relative.getNameCount() == 1) {
            // New characters may ship the renamed sidecar; legacy snapshots
            // keep the old name listed in ROOT_FILES.
            return ROOT_FILES.contains(first) || "raidpack_zones.json".equals(first);
        }
        if (ROOT_DIRECTORIES.contains(first)) {
            return true;
        }
        if ("data".equals(first)) {
            return !GENERATED_DATA.contains(relative.getFileName().toString());
        }
        return ("DIM-1".equals(first) || "DIM1".equals(first))
                && relative.getNameCount() >= 3
                && DIMENSION_DIRECTORIES.contains(relative.getName(1).toString());
    }

    /** Returns only validated relative payload paths, never player or lock files. */
    public static Map<String, String> readManifest(Path source) throws IOException {
        if (Files.isSymbolicLink(source) || !Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(source.resolve(MANIFEST), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Защищённый шаблон projecty-world не установлен. Выполните prepare-character-template.ps1 при закрытой игре.");
        }
        Map<String, String> entries = new TreeMap<>();
        for (String line : Files.readAllLines(source.resolve(MANIFEST), StandardCharsets.UTF_8)) {
            if (line.length() < 67 || !line.substring(0, 64).matches("[0-9a-f]{64}")
                    || !line.substring(64, 66).equals("  ")) {
                throw new IOException("Повреждён список файлов шаблона projecty-world");
            }
            String name = line.substring(66);
            Path relative = Path.of(name);
            if (relative.isAbsolute() || name.contains("\\") || name.contains(":")
                    || relative.startsWith("..") || !relative.normalize().equals(relative)
                    || !isSnapshotFile(relative) || entries.put(name, line.substring(0, 64)) != null) {
                throw new IOException("Недопустимый путь в шаблоне projecty-world: " + name);
            }
        }
        boolean hasZones = entries.containsKey("raidpack_zones.json")
                || entries.containsKey("project_y_zones.json");
        if (!entries.containsKey("level.dat") || !hasZones
                || entries.keySet().stream().noneMatch(name -> name.startsWith("region/") && name.endsWith(".mca"))) {
            throw new IOException("Шаблон projecty-world неполон: нужны level.dat, зоны и файлы region");
        }
        return entries;
    }

    /** Verify bytes while copying; a damaged snapshot never becomes a playable save. */
    public static void copyVerified(Path source, Path target, Map<String, String> manifest) throws IOException {
        for (Map.Entry<String, String> entry : manifest.entrySet()) {
            Path relative = Path.of(entry.getKey());
            Path file = source.resolve(relative);
            requireRegularFile(source, relative);
            Path destination = target.resolve(relative);
            Files.createDirectories(destination.getParent());
            Files.copy(file, destination);
            if (!sha256(destination).equals(entry.getValue())) {
                throw new IOException("Нарушена целостность шаблона projecty-world: " + entry.getKey());
            }
        }
    }

    /** Publishes a complete save without replacing any existing character. */
    public static void publish(Path staging, Path target) throws IOException {
        Files.move(staging, target);
    }

    /** Install once, using a locked source and a verified staging directory. */
    public static void install(Path source, Path target) throws IOException {
        source = source.toAbsolutePath().normalize();
        target = target.toAbsolutePath().normalize();
        if (target.startsWith(source) || source.startsWith(target) || Files.exists(target)) {
            throw new IOException("Шаблон уже существует или путь назначения пересекается с исходным миром");
        }
        if (!Files.isRegularFile(source.resolve("level.dat"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Не найден исходный мир: " + source);
        }
        Files.createDirectories(target.getParent());
        Path staging = target.getParent().resolve(".projecty-world-import-" + UUID.randomUUID());
        try (FileChannel channel = FileChannel.open(source.resolve("session.lock"), StandardOpenOption.WRITE);
             FileLock lock = channel.tryLock()) {
            if (lock == null) {
                throw new IOException("Исходный мир открыт. Закройте Minecraft перед подготовкой шаблона.");
            }
            Files.createDirectory(staging);
            Map<String, String> entries = payloadHashes(source);
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                Path file = staging.resolve(entry.getKey());
                Files.createDirectories(file.getParent());
                Files.copy(source.resolve(entry.getKey()), file);
                if (!sha256(file).equals(entry.getValue())) {
                    throw new IOException("Исходный мир изменился при копировании: " + entry.getKey());
                }
            }
            if (!payloadHashes(source).equals(entries)) {
                throw new IOException("Исходный мир изменился во время подготовки шаблона");
            }
            StringBuilder manifest = new StringBuilder();
            entries.forEach((name, hash) -> manifest.append(hash).append("  ").append(name).append('\n'));
            Files.writeString(staging.resolve(MANIFEST), manifest, StandardCharsets.UTF_8);
            readManifest(staging);
            publish(staging, target);
        } finally {
            deleteTree(staging);
        }
    }

    private static Map<String, String> payloadHashes(Path source) throws IOException {
        Map<String, String> entries = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path file : walk.toList()) {
                if (Files.isSymbolicLink(file)) {
                    throw new IOException("Символьные ссылки в исходном мире запрещены: " + file);
                }
                Path relative = source.relativize(file);
                if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && isSnapshotFile(relative)) {
                    entries.put(relative.toString().replace('\\', '/'), sha256(file));
                }
            }
        }
        return entries;
    }

    private static void requireRegularFile(Path source, Path relative) throws IOException {
        Path current = source;
        for (Path part : relative) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) {
                throw new IOException("Символьная ссылка в шаблоне: " + relative);
            }
        }
        if (!Files.isRegularFile(current, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Отсутствует файл шаблона projecty-world: " + relative);
        }
    }

    private static String sha256(Path file) throws IOException {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
        try (var input = Files.newInputStream(file)) {
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                digest.update(buffer, 0, count);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    public static void deleteTree(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        }
    }

    /** Source-file launcher used by the preparation tool, without starting Minecraft. */
    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            throw new IllegalArgumentException("Usage: ProjectYCharacterTemplate.java <source-world> <protected-template>");
        }
        install(Path.of(args[0]), Path.of(args[1]));
        System.out.println("Protected character template installed: " + args[1]);
    }
}
