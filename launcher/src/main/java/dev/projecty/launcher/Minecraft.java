package dev.projecty.launcher;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.jar.*;

/** Mojang metadata + official Forge installer processors, without launching a client or Prism. */
public final class Minecraft {
    public record CheckedFile(String path, String hash, String algorithm) {
        public boolean valid(Path root) throws IOException {
            Path file = FilesEx.safe(root, path);
            return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && FilesEx.hash(file, algorithm).equals(hash);
        }
    }
    public record Plan(String version, String mainClass, List<String> jvm, List<String> game, String classpath,
                       String natives, String assetsIndex, List<CheckedFile> files) { }
    private final Path root;
    private final Net net;
    private final Consumer<Installer.Progress> progress;
    private final Path processorJava;
    public Minecraft(Path root, Net net, Consumer<Installer.Progress> progress) { this(root, net, progress, null); }
    Minecraft(Path root, Net net, Consumer<Installer.Progress> progress, Path processorJava) { this.root = root; this.net = net; this.progress = progress; this.processorJava = processorJava; }
    public Plan prepare(Release release, String javaHome) throws Exception {
        String relative = "versions/" + release.id() + "-" + UUID.randomUUID();
        Path directory = FilesEx.safe(root, relative);
        Files.createDirectories(directory);
        try {
            JsonObject index = object(net.bytes("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json", 8 * 1024 * 1024));
            JsonObject version = null;
            for (JsonElement item : index.getAsJsonArray("versions")) if (item.getAsJsonObject().get("id").getAsString().equals("1.20.1")) version = item.getAsJsonObject();
            if (version == null) throw new IOException("Minecraft 1.20.1 отсутствует в официальном индексе");
            byte[] raw = net.bytes(version.get("url").getAsString(), 8 * 1024 * 1024);
            if (!digest(raw, "SHA-1").equals(version.get("sha1").getAsString())) throw new IOException("Повреждены метаданные Mojang");
            JsonObject vanilla = object(raw);
            if (!"1.20.1".equals(vanilla.get("id").getAsString())) throw new IOException("Подменена версия Minecraft");
            List<CheckedFile> checks = new ArrayList<>();
            Path client = directory.resolve("client.jar");
            download(vanilla.getAsJsonObject("downloads").getAsJsonObject("client"), client, checks);
            Path forgeJar = net.download(release.forgeInstaller(), root.resolve("cache/sha256"), n -> { });
            JsonObject forge, install;
            try (JarFile jar = new JarFile(forgeJar.toFile())) {
                forge = object(jar.getInputStream(jar.getJarEntry("version.json")).readAllBytes());
                install = object(jar.getInputStream(jar.getJarEntry("install_profile.json")).readAllBytes());
                for (JarEntry entry : Collections.list(jar.entries())) {
                    if (!entry.isDirectory() && entry.getName().startsWith("maven/")) {
                        Path target = FilesEx.safe(directory.resolve("libraries"), entry.getName().substring(6));
                        Files.createDirectories(target.getParent());
                        try (InputStream in = jar.getInputStream(entry)) { Files.copy(in, target); }
                    }
                }
            }
            if (!forge.get("inheritsFrom").getAsString().equals("1.20.1") || !forge.get("id").getAsString().contains("47.4.10"))
                throw new IOException("Forge installer не соответствует закреплённой версии");
            LinkedHashMap<String, JsonObject> libraries = new LinkedHashMap<>();
            for (JsonObject source : List.of(vanilla, forge)) for (JsonElement e : source.getAsJsonArray("libraries")) {
                JsonObject lib = e.getAsJsonObject(); String coordinate = lib.get("name").getAsString();
                String[] parts = coordinate.split(":");
                libraries.put(parts[0] + ":" + parts[1] + (parts.length > 3 ? ":" + parts[3] : ""), lib);
            }
            for (JsonElement lib : install.getAsJsonArray("libraries")) installLibrary(lib.getAsJsonObject(), directory, checks);
            List<String> classpath = new ArrayList<>();
            Path natives = directory.resolve("natives"); Files.createDirectories(natives);
            for (JsonObject lib : libraries.values()) {
                if (!allowed(lib)) continue;
                installLibrary(lib, directory, checks);
                JsonObject downloads = lib.getAsJsonObject("downloads");
                if (downloads != null && downloads.has("artifact")) {
                    String path = downloads.getAsJsonObject("artifact").get("path").getAsString();
                    classpath.add("${root}/" + relative + "/libraries/" + path);
                }
                if (lib.has("natives") && lib.getAsJsonObject("natives").has("windows")) {
                    String classifier = lib.getAsJsonObject("natives").get("windows").getAsString().replace("${arch}", "64");
                    JsonObject nativeFile = downloads.getAsJsonObject("classifiers").getAsJsonObject(classifier);
                    Path nativeJar = FilesEx.safe(directory.resolve("libraries"), nativeFile.get("path").getAsString());
                    download(nativeFile, nativeJar, checks);
                    extractNatives(nativeJar, natives);
                }
            }
            runProcessors(install, forgeJar, directory, client, javaHome);
            classpath.add("${root}/" + relative + "/client.jar");
            JsonObject assetsIndex = vanilla.getAsJsonObject("assetIndex");
            String assetId = assetsIndex.get("id").getAsString();
            Path assetJson = FilesEx.safe(root, "cache/assets/indexes/" + assetId + ".json");
            download(assetsIndex, assetJson, checks);
            JsonObject assets = object(Files.readAllBytes(assetJson)).getAsJsonObject("objects");
            prepareAssets(assets, checks);
            List<String> jvm = arguments(vanilla, "jvm"); jvm.addAll(arguments(forge, "jvm"));
            List<String> game = arguments(vanilla, "game"); game.addAll(arguments(forge, "game"));
            if (vanilla.has("logging")) {
                JsonObject log = vanilla.getAsJsonObject("logging").getAsJsonObject("client");
                Path logFile = directory.resolve("logging.xml"); download(log.getAsJsonObject("file"), logFile, checks);
                jvm.add(log.get("argument").getAsString().replace("${path}", "${root}/" + relative + "/logging.xml"));
            }
            // Receipt covers processor outputs and extracted natives, including files absent from downloads metadata.
            try (var walk = Files.walk(directory)) {
                for (Path path : walk.filter(Files::isRegularFile).toList()) checks.add(check(path, "SHA-256"));
            }
            return new Plan(forge.get("id").getAsString(), forge.get("mainClass").getAsString(), jvm, game,
                    String.join(File.pathSeparator, classpath), relative + "/natives", assetId, List.copyOf(checks));
        } catch (Exception e) { FilesEx.deleteTree(directory); throw e; }
    }
    private void prepareAssets(JsonObject assets, List<CheckedFile> checks) throws Exception {
        Set<String> unique = new HashSet<>(); List<Future<CheckedFile>> jobs = new ArrayList<>();
        long assetCount = assets.entrySet().stream().map(e -> e.getValue().getAsJsonObject().get("hash").getAsString()).distinct().count();
        AtomicInteger complete = new AtomicInteger(); ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            for (var item : assets.entrySet()) {
                JsonObject asset = item.getValue().getAsJsonObject(); String sha = asset.get("hash").getAsString();
                if (!sha.matches("[a-f0-9]{40}")) throw new IOException("Некорректный asset hash");
                if (!unique.add(sha)) continue;
                jobs.add(pool.submit(() -> {
                    Path target = FilesEx.safe(root, "cache/assets/objects/" + sha.substring(0, 2) + "/" + sha);
                    net.upstream("https://resources.download.minecraft.net/" + sha.substring(0, 2) + "/" + sha, target, sha, asset.get("size").getAsLong());
                    progress.accept(new Installer.Progress("Подготовка ресурсов", item.getKey(), complete.incrementAndGet(), assetCount));
                    return check(target, "SHA-1");
                }));
            }
            for (Future<CheckedFile> job : jobs) checks.add(job.get());
        } catch (ExecutionException e) { if (e.getCause() instanceof Exception cause) throw cause; throw e; }
        finally { jobs.forEach(j -> j.cancel(true)); pool.shutdownNow(); Concurrency.join(pool); }
    }
    private void installLibrary(JsonObject lib, Path dir, List<CheckedFile> checks) throws Exception {
        if (!allowed(lib)) return;
        JsonObject downloads = lib.getAsJsonObject("downloads");
        if (downloads == null || !downloads.has("artifact")) throw new IOException("У библиотеки нет закреплённого downloads.artifact: " + lib.get("name"));
        JsonObject artifact = downloads.getAsJsonObject("artifact");
        Path target = FilesEx.safe(dir.resolve("libraries"), artifact.get("path").getAsString());
        if (artifact.has("url") && !artifact.get("url").getAsString().isEmpty()) download(artifact, target, checks);
        else if (!Files.isRegularFile(target)) throw new IOException("Нет вложенной Forge-библиотеки: " + lib.get("name"));
        else if (artifact.has("sha1") && !FilesEx.hash(target, "SHA-1").equals(artifact.get("sha1").getAsString())) throw new IOException("Повреждена вложенная Forge-библиотека");
    }
    private void download(JsonObject item, Path target, List<CheckedFile> checks) throws Exception {
        String sha1 = item.get("sha1").getAsString(); long size = item.get("size").getAsLong();
        if (!Files.isRegularFile(target) || Files.size(target) != size || !FilesEx.hash(target, "SHA-1").equals(sha1)) {
            Path cached = FilesEx.safe(root, "cache/upstream/" + sha1);
            net.upstream(item.get("url").getAsString(), cached, sha1, size);
            Files.createDirectories(target.toAbsolutePath().getParent()); Files.copy(cached, target, StandardCopyOption.REPLACE_EXISTING);
        }
        checks.add(check(target, "SHA-1"));
    }
    private CheckedFile check(Path file, String algorithm) throws IOException {
        return new CheckedFile(root.relativize(file).toString().replace('\\', '/'), FilesEx.hash(file, algorithm), algorithm);
    }
    static boolean allowed(JsonObject value) {
        if (!value.has("rules")) return true;
        boolean result = false;
        for (JsonElement e : value.getAsJsonArray("rules")) {
            JsonObject rule = e.getAsJsonObject(); boolean matches = true;
            if (rule.has("os")) {
                JsonObject os = rule.getAsJsonObject("os");
                if (os.has("name")) matches &= "windows".equals(os.get("name").getAsString());
                if (os.has("arch")) matches &= "amd64".matches(os.get("arch").getAsString());
                if (os.has("version")) matches &= System.getProperty("os.version").matches(os.get("version").getAsString());
            }
            if (rule.has("features")) for (var feature : rule.getAsJsonObject("features").entrySet()) matches &= !feature.getValue().getAsBoolean();
            if (matches) result = "allow".equals(rule.get("action").getAsString());
        }
        return result;
    }
    static List<String> arguments(JsonObject version, String category) {
        List<String> args = new ArrayList<>();
        if (!version.has("arguments") || !version.getAsJsonObject("arguments").has(category)) return args;
        for (JsonElement item : version.getAsJsonObject("arguments").getAsJsonArray(category)) {
            if (item.isJsonPrimitive()) args.add(item.getAsString());
            else if (allowed(item.getAsJsonObject())) {
                JsonElement value = item.getAsJsonObject().get("value");
                if (value.isJsonArray()) for (JsonElement part : value.getAsJsonArray()) args.add(part.getAsString());
                else args.add(value.getAsString());
            }
        }
        return args;
    }
    private static void extractNatives(Path jarPath, Path target) throws IOException {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            for (JarEntry entry : Collections.list(jar.entries())) {
                if (entry.isDirectory() || !entry.getName().endsWith(".dll") || entry.getSize() > 64L * 1024 * 1024) continue;
                Path out = FilesEx.safe(target, entry.getName()); Files.createDirectories(out.getParent());
                try (InputStream in = jar.getInputStream(entry)) { Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING); }
            }
        }
    }
    private void runProcessors(JsonObject profile, Path installer, Path directory, Path client, String javaHome) throws Exception {
        Map<String, String> data = new HashMap<>();
        data.put("SIDE", "client"); data.put("ROOT", "."); data.put("LIBRARY_DIR", "libraries");
        data.put("MINECRAFT_JAR", "client.jar"); data.put("MINECRAFT_VERSION", "1.20.1"); data.put("INSTALLER", directory.relativize(installer).toString());
        try (JarFile jar = new JarFile(installer.toFile())) {
            for (var entry : profile.getAsJsonObject("data").entrySet()) {
                String value = entry.getValue().getAsJsonObject().get("client").getAsString();
                if (value.startsWith("/")) {
                    Path out = FilesEx.safe(directory.resolve("installer-data"), value.substring(1)); Files.createDirectories(out.getParent());
                    JarEntry embedded = jar.getJarEntry(value.substring(1));
                    if (embedded == null) throw new IOException("Нет ресурса Forge installer");
                    try (InputStream in = jar.getInputStream(embedded)) { Files.copy(in, out); }
                    value = directory.relativize(out).toString();
                }
                data.put(entry.getKey(), value);
            }
        }
        int number = 0;
        for (JsonElement e : profile.getAsJsonArray("processors")) {
            JsonObject processor = e.getAsJsonObject();
            if (processor.has("sides") && !processor.getAsJsonArray("sides").contains(new JsonPrimitive("client"))) continue;
            List<String> classpath = new ArrayList<>();
            Path mainJar = coordinate(directory, processor.get("jar").getAsString()); classpath.add(directory.relativize(mainJar).toString());
            for (JsonElement dep : processor.getAsJsonArray("classpath")) classpath.add(directory.relativize(coordinate(directory, dep.getAsString())).toString());
            String main;
            try (JarFile jar = new JarFile(mainJar.toFile())) { main = jar.getManifest().getMainAttributes().getValue("Main-Class"); }
            if (main == null) throw new IOException("Нет Main-Class Forge processor");
            List<String> args = new ArrayList<>(List.of("-cp", String.join(File.pathSeparator, classpath), main));
            for (JsonElement arg : processor.getAsJsonArray("args")) args.add(expand(arg.getAsString(), data, directory));
            Path argfile = directory.resolve("processor.args"); Launch.writeArguments(argfile, args);
            Path log = directory.resolve("processor-" + (++number) + ".log");
            Process process = new ProcessBuilder((processorJava == null ? FilesEx.safe(root, javaHome + "/bin/java.exe") : processorJava).toString(), "@processor.args")
                    .directory(directory.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            try {
                if (!process.waitFor(10, TimeUnit.MINUTES)) { process.destroyForcibly().waitFor(); throw new IOException("Forge processor: таймаут"); }
                if (process.exitValue() != 0) throw new IOException("Forge processor завершился с ошибкой " + process.exitValue() + ": " + log.getFileName());
            } catch (InterruptedException ex) { process.destroyForcibly().waitFor(); throw ex; }
            finally { Files.deleteIfExists(argfile); }
            if (processor.has("outputs")) for (var output : processor.getAsJsonObject("outputs").entrySet()) {
                Path file = directory.resolve(expand(output.getKey(), data, directory)).toAbsolutePath().normalize();
                String expected = expand(output.getValue().getAsString(), data, directory);
                if (!file.startsWith(directory) || !Files.isRegularFile(file) || !FilesEx.hash(file, "SHA-1").equals(expected)) throw new IOException("Не проверен результат Forge processor");
            }
        }
    }
    static String expand(String value, Map<String, String> data, Path directory) throws IOException {
        for (int iteration = 0; iteration < 12 && value.contains("{"); iteration++) {
            String before = value;
            for (var entry : data.entrySet()) value = value.replace("{" + entry.getKey() + "}", entry.getValue());
            if (value.equals(before)) break;
        }
        if (value.contains("{")) throw new IOException("Неизвестная переменная Forge processor");
        if (value.startsWith("[") && value.endsWith("]")) return directory.relativize(coordinate(directory, value.substring(1, value.length() - 1))).toString();
        if (value.startsWith("'") && value.endsWith("'")) return value.substring(1, value.length() - 1);
        return value;
    }
    static Path coordinate(Path directory, String coordinate) throws IOException {
        String[] type = coordinate.split("@", 2), p = type[0].split(":");
        if (p.length < 3 || p.length > 4) throw new IOException("Некорректная Maven coordinate");
        return FilesEx.safe(directory.resolve("libraries"), p[0].replace('.', '/') + "/" + p[1] + "/" + p[2] + "/" + p[1] + "-" + p[2]
                + (p.length == 4 ? "-" + p[3] : "") + "." + (type.length == 2 ? type[1] : "jar"));
    }
    static JsonObject object(byte[] bytes) { return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject(); }
    private static String digest(byte[] bytes, String algorithm) throws Exception { return HexFormat.of().formatHex(java.security.MessageDigest.getInstance(algorithm).digest(bytes)); }
}
