package dev.projecty.launcher;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class LaunchTest {
    @TempDir Path root;
    @Test void planResolvesForgePathsAndRetainsRealIdentityWithoutExecuting() throws Exception {
        Release release = Fixtures.release(root.resolve("payload"), 1);
        Minecraft.Plan plan = new Minecraft.Plan("1.20.1-forge-47.4.10", "cpw.mods.bootstraplauncher.BootstrapLauncher",
                List.of("-cp", "${classpath}", "-Djava.library.path=${natives_directory}", "-p", "${library_directory}/bootstrap.jar"),
                List.of("--username", "${auth_player_name}", "--uuid", "${auth_uuid}", "--accessToken", "${auth_access_token}", "--gameDir", "${game_directory}"),
                "${root}/versions/v/lib.jar", "versions/v/natives", "5", List.of());
        Installer.State state = new Installer.State(release, plan, "runtimes/java/jdk");
        Auth.Account account = new Auth.Account("Player", "a".repeat(32), "sensitive-token", "123", Long.MAX_VALUE);
        Path data = root.resolve("Папка с пробелами"); List<String> args = Launch.arguments(data, state, account, 6144, "client");
        assertTrue(args.contains("a".repeat(32))); assertTrue(args.contains("sensitive-token")); assertTrue(args.contains("-Xmx6144M"));
        assertTrue(args.contains("../versions/v/lib.jar"));
        assertEquals(data.resolve("versions/v/lib.jar").normalize(), data.resolve("game").resolve("../versions/v/lib.jar").normalize());
        assertTrue(args.contains("-javaagent:project-y-agent/project-y-early-agent.jar"));
        assertTrue(args.stream().noneMatch(s -> s.contains("Папка с пробелами")));
        assertFalse(args.stream().anyMatch(s -> s.contains("${")));
        Path argfile = root.resolve("args"); Launch.writeArguments(argfile, List.of("a path", "C:\\Games\\Игра", "a\"b", "#not-a-comment"));
        String text = Files.readString(argfile, java.nio.charset.Charset.forName(System.getProperty("native.encoding", java.nio.charset.Charset.defaultCharset().name()))); assertTrue(text.contains("\"a path\"")); assertTrue(text.contains("a\\\"b"));
        assertThrows(IOException.class, () -> Launch.writeArguments(argfile, List.of("evil\nargument")));
    }
    @Test void windowsRulesAndDisabledFeaturesAreApplied() {
        assertTrue(Minecraft.allowed(JsonParser.parseString("{\"rules\":[{\"action\":\"allow\",\"os\":{\"name\":\"windows\"}}]}").getAsJsonObject()));
        assertFalse(Minecraft.allowed(JsonParser.parseString("{\"rules\":[{\"action\":\"allow\",\"os\":{\"name\":\"linux\"}}]}").getAsJsonObject()));
        assertFalse(Minecraft.allowed(JsonParser.parseString("{\"rules\":[{\"action\":\"allow\",\"features\":{\"is_demo_user\":true}}]}").getAsJsonObject()));
    }
    @Test void forgeProcessorCoordinatesAndNestedDataAreResolved() throws Exception {
        Path dir = root.toAbsolutePath();
        String out = Minecraft.expand("{MAPPINGS}", Map.of("MAPPINGS", "[de.oceanlabs.mcp:mcp_config:1.20.1:mappings@txt]"), dir);
        assertTrue(out.endsWith("mcp_config-1.20.1-mappings.txt"));
        assertEquals("hash", Minecraft.expand("{SHA}", Map.of("SHA", "'hash'"), dir));
        assertThrows(IOException.class, () -> Minecraft.expand("{UNKNOWN}", Map.of(), dir));
    }
    @Test void actualJavaArgumentParserPreservesUnicodeSpacesAndQuotes() throws Exception {
        Path file = root.resolve("аргументы с пробелами.args");
        List<String> samples = List.of("F:\\Папка игры\\персонаж", "quoted \"word\"", "trailing\\", "#literal");
        List<String> args = new ArrayList<>(List.of("-cp", Path.of(ArgumentEcho.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString(), ArgumentEcho.class.getName())); args.addAll(samples);
        Launch.writeArguments(file, args);
        Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(), "@" + file).redirectErrorStream(true).start();
        List<String> lines = process.inputReader(java.nio.charset.StandardCharsets.UTF_8).lines().toList(); assertEquals(0, process.waitFor(), lines.toString());
        assertEquals(samples, lines.stream().map(s -> new String(Base64.getDecoder().decode(s), java.nio.charset.StandardCharsets.UTF_8)).toList());
    }
}
