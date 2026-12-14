package com.raidpack;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IllegalFormatException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verifies every entry in the RaidPack language files against both
 * {@code I18n.get} ({@link String#format}) and Minecraft's
 * {@code TranslatableContents} parser so unescaped {@code %} characters or
 * unsupported format specifiers cannot produce "Format error:" at runtime.
 */
public final class LangFormatTest {
    private static final List<String> LANG_RESOURCES = List.of(
            "/assets/raidpack/lang/ru_ru.json",
            "/assets/raidpack/lang/en_us.json"
    );
    private static final Pattern POSITIONAL_S = Pattern.compile("%(\\d+)\\$s");

    private LangFormatTest() { }

    public static void main(String[] args) {
        int totalKeys = 0;
        List<String> failures = new ArrayList<>();
        for (String resource : LANG_RESOURCES) {
            JsonObject json = load(resource);
            for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
                totalKeys++;
                String key = entry.getKey();
                if (!entry.getValue().isJsonPrimitive() || !entry.getValue().getAsJsonPrimitive().isString()) {
                    failures.add(resource + " [" + key + "]: value is not a string");
                    continue;
                }
                String value = entry.getValue().getAsString();
                validate(resource, key, value, failures);
            }
        }
        if (!failures.isEmpty()) {
            StringBuilder sb = new StringBuilder("Found " + failures.size() + " lang format error(s):\n");
            for (int i = 0; i < Math.min(25, failures.size()); i++) {
                sb.append("  ").append(failures.get(i)).append('\n');
            }
            throw new AssertionError(sb.toString());
        }
        System.out.println("LangFormatTest OK: validated " + totalKeys + " entries across "
                + LANG_RESOURCES.size() + " language files.");
    }

    private static void validate(String resource, String key, String value, List<String> failures) {
        int sequentialArgs = 0;
        int maxIndexedArg = 0;
        int i = 0;
        int n = value.length();
        while (i < n) {
            if (value.charAt(i) != '%') {
                i++;
                continue;
            }
            if (i + 1 < n && value.charAt(i + 1) == '%') {
                i += 2;
                continue;
            }
            if (i + 1 < n && value.charAt(i + 1) == 's') {
                sequentialArgs++;
                i += 2;
                continue;
            }
            Matcher m = POSITIONAL_S.matcher(value);
            if (m.region(i, n).lookingAt()) {
                int idx = Integer.parseInt(m.group(1));
                if (idx <= 0) {
                    failures.add(resource + " [" + key + "]: invalid positional specifier " + m.group());
                    return;
                }
                maxIndexedArg = Math.max(maxIndexedArg, idx);
                i = m.end();
                continue;
            }
            String snippet = value.substring(Math.max(0, i - 6), Math.min(n, i + 6));
            failures.add(resource + " [" + key + "]: unescaped '%' or unsupported specifier near \"" + snippet + "\"");
            return;
        }
        int argCount = Math.max(sequentialArgs, maxIndexedArg);
        Object[] dummyArgs = new Object[argCount];
        Arrays.fill(dummyArgs, "0");
        try {
            String.format(Locale.ROOT, value, dummyArgs);
        } catch (IllegalFormatException e) {
            failures.add(resource + " [" + key + "]: String.format failed: " + e.getMessage());
        }
    }

    private static JsonObject load(String path) {
        try (var stream = LangFormatTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new AssertionError("Missing language resource: " + path);
            }
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + path, e);
        }
    }
}
