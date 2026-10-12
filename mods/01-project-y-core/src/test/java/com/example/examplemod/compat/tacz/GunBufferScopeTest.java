package com.example.examplemod.compat.tacz;

/** No Minecraft/GL: exercise both nested batching and a failed gun renderer. */
public final class GunBufferScopeTest {
    private static final class Buffers { String source = "world"; int begins = 2; }
    public static void main(String[] args) throws Exception {
        var buffers = new Buffers();
        var source = Buffers.class.getDeclaredField("source");
        var depth = Buffers.class.getDeclaredField("begins");
        source.setAccessible(true); depth.setAccessible(true);
        try (var outer = new GunBufferScope(buffers, source, depth, "gun")) {
            require(buffers.begins == 0 && buffers.source.equals("gun"));
            try (var inner = new GunBufferScope(buffers, source, depth, "attachment")) {
                require(buffers.begins == 0 && buffers.source.equals("attachment"));
            }
            require(buffers.begins == 0 && buffers.source.equals("gun"));
        }
        require(buffers.begins == 2 && buffers.source.equals("world"));
        try {
            try (var scope = new GunBufferScope(buffers, source, depth, "gun")) {
                throw new IllegalStateException("simulated render failure");
            }
        } catch (IllegalStateException expected) { }
        require(buffers.begins == 2 && buffers.source.equals("world"));
        try {
            new GunBufferScope(buffers, source, depth, new Object());
            throw new AssertionError("Incompatible source accepted");
        } catch (IllegalArgumentException expected) { }
        require(buffers.begins == 2 && buffers.source.equals("world"));
        System.out.println("Gun buffer scope passed: nested source and batching restored on success, render failure and failed swap (no Minecraft started).");
    }
    private static void require(boolean condition) { if (!condition) throw new AssertionError("World buffers not restored"); }
}
