package com.example.examplemod.ai.compat.tacznpcs;

import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/** Lossless recovery of names saved before the UTF-8 template reader fix. */
public final class NpcNameEncoding {
    private static final Charset WINDOWS_1251 = Charset.forName("windows-1251");
    private NpcNameEncoding() {}

    public static String repair(String name) {
        if (!name.contains("Р") && !name.contains("С")) return name;
        try {
            // Strict codecs reject normal Russian names and any lossy conversion.
            var bytes = WINDOWS_1251.newEncoder().encode(CharBuffer.wrap(name));
            String repaired = StandardCharsets.UTF_8.newDecoder().decode(bytes).toString();
            return repaired.codePoints().anyMatch(c -> Character.UnicodeBlock.of(c)
                    == Character.UnicodeBlock.CYRILLIC) ? repaired : name;
        } catch (CharacterCodingException ignored) {
            return name;
        }
    }
}
