package dev.projecty.launcher;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

final class Fixtures {
    static Release.Artifact artifact(String path, Path file, String url, String policy) throws Exception {
        return new Release.Artifact(path, Files.size(file), FilesEx.hash(file), List.of(url), policy);
    }
    static Release release(Path payload, long sequence) throws Exception {
        List<Release.Artifact> artifacts = new ArrayList<>();
        Map<String, byte[]> content = new LinkedHashMap<>();
        content.put("mods/projecty.jar", ("mod-" + sequence).getBytes());
        content.put("project-y-agent/project-y-early-agent.jar", new byte[]{1});
        content.put("config/user.toml", "default=true".getBytes());
        content.put("projecty/projecty-world/level.dat", level(false));
        content.put("projecty/projecty-world/project_y_zones.json", "{}".getBytes());
        content.put("projecty/projecty-world/region/r.0.0.mca", new byte[]{1, 2, (byte)sequence});
        for (var entry : content.entrySet()) {
            Path file = FilesEx.safe(payload, entry.getKey()); Files.createDirectories(file.getParent()); Files.write(file, entry.getValue());
            artifacts.add(artifact(entry.getKey(), file, "https://example.org/" + entry.getKey(), entry.getKey().startsWith("config/") ? "seed" : "managed"));
        }
        StringBuilder manifest = new StringBuilder();
        for (var artifact : artifacts) if (artifact.path().startsWith("projecty/projecty-world/")) manifest.append(artifact.sha256()).append("  ").append(artifact.path().substring(24)).append('\n');
        Path template = payload.resolve("projecty/projecty-world/project_y_template.sha256"); Files.writeString(template, manifest);
        artifacts.add(artifact("projecty/projecty-world/project_y_template.sha256", template, "https://example.org/template", "managed"));
        Release.Artifact archive = artifact("runtime.zip", payload.resolve("mods/projecty.jar"), "https://example.org/java", "managed");
        return new Release(1, "alpha-" + sequence, sequence, "alpha", "Release " + sequence, "Notes", "1.20.1", "47.4.10", 1,
                new Release.MapInfo("projecty-map", "0.1." + sequence, FilesEx.hash(template)), new Release.JavaInfo("17.0.15", archive, "jdk-17", 4096), archive, artifacts);
    }
    static byte[] level(boolean player) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
            out.writeByte(10); out.writeUTF(""); out.writeByte(10); out.writeUTF("Data");
            if (player) { out.writeByte(10); out.writeUTF("Player"); out.writeByte(0); }
            out.writeByte(10); out.writeUTF("WorldGenSettings"); out.writeByte(4); out.writeUTF("seed"); out.writeLong(123);
            out.writeByte(10); out.writeUTF("dimensions"); out.writeByte(10); out.writeUTF("minecraft:overworld"); out.writeByte(0);
            out.writeByte(0); out.writeByte(0); out.writeByte(0); out.writeByte(0);
        }
        return bytes.toByteArray();
    }
    static Installer.State state(Release release) { return new Installer.State(release, new Minecraft.Plan("forge", "Main", List.of(), List.of(), "", "versions/v/natives", "5", List.of()), "runtimes/hash/jdk-17"); }
    static Feed.Envelope signed(Object value, KeyPair key) throws Exception {
        byte[] bytes = Json.GSON.toJson(value).getBytes(java.nio.charset.StandardCharsets.UTF_8); Signature sig = Signature.getInstance("Ed25519"); sig.initSign(key.getPrivate()); sig.update(bytes);
        return new Feed.Envelope(Base64.getEncoder().encodeToString(bytes), Base64.getEncoder().encodeToString(sig.sign()));
    }
}
