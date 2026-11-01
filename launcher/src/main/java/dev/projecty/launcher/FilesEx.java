package dev.projecty.launcher;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

public final class FilesEx {
    private FilesEx() { }
    public static String hash(Path path) throws IOException { return hash(path, "SHA-256"); }
    public static String hash(Path path, String algorithm) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            try (InputStream in = Files.newInputStream(path)) {
                byte[] buffer = new byte[131072]; int n;
                while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    public static Path safe(Path root, String name) throws IOException {
        if (name == null || name.isBlank() || name.startsWith("/") || name.contains("\\") || name.contains(":"))
            throw new IOException("Недопустимый относительный путь");
        for (String part : name.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.endsWith(".") || part.endsWith(" ")
                    || part.matches("(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\\..*)?")
                    || part.chars().anyMatch(c -> c < 32 || "<>\"|?*".indexOf(c) >= 0))
                throw new IOException("Недопустимый компонент пути: " + part);
        }
        Path base = root.toAbsolutePath().normalize(), target = base.resolve(name).normalize();
        if (!target.startsWith(base)) throw new IOException("Путь вне установки");
        for (Path p = target; p != null; p = p.getParent()) {
            if (Files.exists(p, LinkOption.NOFOLLOW_LINKS) && (Files.isSymbolicLink(p)
                    || Files.readAttributes(p, java.nio.file.attribute.BasicFileAttributes.class,
                    LinkOption.NOFOLLOW_LINKS).isOther())) throw new IOException("Ссылка или reparse point: " + p);
            if (System.getProperty("os.name").startsWith("Windows") && Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
                int attributes = com.sun.jna.platform.win32.Kernel32.INSTANCE.GetFileAttributes(p.toString());
                if (attributes != -1 && (attributes & 0x400) != 0) throw new IOException("Windows reparse point: " + p);
            }
        }
        return target;
    }
    public static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        if (Files.isSymbolicLink(root)) throw new IOException("Нельзя удалить ссылку");
        try (var walk = Files.walk(root)) {
            for (Path file : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
        }
    }
    /** Archives are used only for pinned Java/natives. Content and map use individual hashed files. */
    public static void unzip(Path archive, Path target, long maxBytes, int maxFiles) throws IOException {
        Set<String> names = new HashSet<>(); long total = 0; int count = 0;
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry entry; byte[] buffer = new byte[131072];
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory()) name = name.substring(0, name.length() - 1);
                Path out = safe(target, name);
                if (++count > maxFiles || !names.add(name.toLowerCase(Locale.ROOT))) throw new IOException("Архив: лимит/дубликат");
                if (entry.isDirectory()) { Files.createDirectories(out); continue; }
                Files.createDirectories(out.getParent());
                try (OutputStream sink = Files.newOutputStream(out, StandardOpenOption.CREATE_NEW)) {
                    int n; while ((n = zip.read(buffer)) != -1) {
                        total = Math.addExact(total, n);
                        if (total > maxBytes) throw new IOException("Архив превышает распакованный размер");
                        sink.write(buffer, 0, n);
                    }
                }
            }
        }
    }
}
