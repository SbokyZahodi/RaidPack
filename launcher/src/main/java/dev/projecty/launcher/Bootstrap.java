package dev.projecty.launcher;

import java.io.IOException;
import java.nio.file.*;
import java.util.Map;

/** Publisher configuration ships alongside the signed application; never fetched from a channel. */
public record Bootstrap(Map<String, String> channels, String publicKey, String microsoftClientId, String launcherChannel) {
    public Bootstrap(Map<String, String> channels, String publicKey, String microsoftClientId) { this(channels, publicKey, microsoftClientId, ""); }
    public Bootstrap { if (launcherChannel == null) launcherChannel = ""; }
    public static Bootstrap load() throws IOException {
        Path config = Path.of(System.getProperty("projecty.bootstrap", "bootstrap.json")).toAbsolutePath();
        if (!Files.exists(config)) return new Bootstrap(Map.of(), "", "");
        Bootstrap value = Json.read(config, Bootstrap.class);
        if (value == null || value.channels == null || value.publicKey == null || value.microsoftClientId == null)
            throw new IOException("Неполная конфигурация издателя");
        return value;
    }
}
