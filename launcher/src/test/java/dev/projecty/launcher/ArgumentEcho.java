package dev.projecty.launcher;

/** Tiny non-game subprocess for testing the real Java 17 Windows argument parser. */
public final class ArgumentEcho {
    public static void main(String[] args) {
        for (String arg : args) System.out.println(java.util.Base64.getEncoder().encodeToString(arg.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
}
