package dev.projecty.launcher;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

public record Release(int schema, String id, long sequence, String channel, String title, String notes,
                      String minecraft, String forge, int saveSchema, MapInfo map,
                      JavaInfo java, Artifact forgeInstaller, List<Artifact> files) {
    public record Artifact(String path, long size, String sha256, List<String> urls, String policy) { }
    public record MapInfo(String id, String version, String templateSha256) { }
    public record JavaInfo(String version, Artifact archive, String home, long unpackedSize) { }
    public record Channel(int schema, String channel, long sequence, String releaseUrl, String releaseSha256, String expires) { }
    public void validate() throws IOException {
        if (schema != 1 || id == null || !id.matches("[a-z0-9][a-z0-9._-]{0,95}") || sequence < 1
                || !Set.of("alpha", "stable").contains(channel) || !"1.20.1".equals(minecraft) || !"47.4.10".equals(forge)
                || saveSchema != 1 || map == null || map.id == null || !map.id.matches("[a-z0-9_-]+")
                || map.version == null || !map.version.matches("[0-9]+\\.[0-9]+\\.[0-9]+")
                || map.templateSha256 == null || !map.templateSha256.matches("[a-f0-9]{64}")
                || java == null || java.version == null || !java.version.startsWith("17.") || java.unpackedSize < 1
                || files == null || files.isEmpty() || files.size() > 150000) throw new IOException("Неподдерживаемый релиз");
        FilesEx.safe(Path.of("runtime"), java.home);
        validateArtifact(java.archive);
        validateArtifact(forgeInstaller);
        Set<String> names = new HashSet<>();
        for (Artifact f : files) {
            validateArtifact(f);
            if (!managed(f.path) || !names.add(f.path.toLowerCase(Locale.ROOT))) throw new IOException("Путь вне поставки/дубликат: " + f.path);
            if (!Set.of("managed", "seed").contains(f.policy) || (f.policy.equals("seed") && !f.path.startsWith("config/")))
                throw new IOException("Недопустимая политика файла");
        }
        String prefix = "projecty/projecty-world/";
        if (files.stream().noneMatch(f -> f.path.startsWith("mods/") && f.path.endsWith(".jar"))
                || files.stream().noneMatch(f -> f.path.equals("project-y-agent/project-y-early-agent.jar"))
                || files.stream().noneMatch(f -> f.path.equals(prefix + "level.dat"))
                || files.stream().noneMatch(f -> f.path.equals(prefix + "project_y_zones.json"))
                || files.stream().noneMatch(f -> f.path.equals(prefix + "project_y_template.sha256") && f.sha256.equals(map.templateSha256))
                || files.stream().noneMatch(f -> f.path.startsWith(prefix + "region/") && f.path.endsWith(".mca")))
            throw new IOException("Релиз не содержит полного шаблона карты");
    }
    public static void validateArtifact(Artifact f) throws IOException {
        if (f == null || f.size < 0 || f.size > 16L * 1024 * 1024 * 1024 || f.sha256 == null
                || !f.sha256.matches("[a-f0-9]{64}") || f.urls == null || f.urls.isEmpty() || f.urls.size() > 8)
            throw new IOException("Некорректный артефакт");
        FilesEx.safe(Path.of("validation"), f.path);
    }
    public static boolean managed(String path) {
        if (path == null) return false;
        String first = path.split("/", 2)[0];
        if (Set.of("mods", "config", "defaultconfigs", "resourcepacks", "shaderpacks", "tacz", "project-y-agent").contains(first)) return path.contains("/");
        if (!path.startsWith("projecty/projecty-world/")) return false;
        String name = path.substring("projecty/projecty-world/".length());
        if (name.matches(".*(?i)(\\.bak|_old|session\\.lock)$")) return false;
        if (Set.of("level.dat", "project_y_zones.json", "project_y_raid_life.json", "project_y_template.sha256").contains(name)) return true;
        if (name.startsWith("data/") && Set.of("project_y_regions.dat", "project_y_zone_annotations.dat", "project_y_hideout.dat",
                "JMPlayerSettings.dat", "capabilities.dat", "WorldUUID.dat").contains(name.substring(5))) return false;
        return name.matches("(region|poi|entities|customnpcs|datapacks|serverconfig|data)/.+") || name.matches("DIM(-1|1)/(region|poi)/.+");
    }
}
