package dev.projecty.launcher;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class CoreBridgeTest {
    @TempDir Path root;
    @Test void pipeContainsOnlyPublicSnapshotAndRejectsUnknownOperations() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        CoreBridge bridge = new CoreBridge(new Bootstrap(Map.of(), "", ""), new Settings(root.toString(), "alpha", 6144), new PrintStream(output, true, java.nio.charset.StandardCharsets.UTF_8));
        bridge.serve(new ByteArrayInputStream("{\"id\":\"test\",\"action\":\"spawn\"}\n".getBytes()));
        var lines = output.toString(java.nio.charset.StandardCharsets.UTF_8).lines().map(line -> JsonParser.parseString(line).getAsJsonObject()).toList();
        assertEquals("snapshot", lines.get(0).get("type").getAsString());
        assertFalse(lines.get(0).getAsJsonObject("data").get("configured").getAsBoolean());
        assertEquals("error", lines.get(1).get("type").getAsString());
        assertFalse(output.toString().contains("accessToken")); assertFalse(output.toString().contains("refreshToken"));
    }
}
