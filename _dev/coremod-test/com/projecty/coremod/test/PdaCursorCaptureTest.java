package com.projecty.coremod.test;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

/** Exercises the real capture adapter with a native-mode fixture; never calls GLFW. */
public final class PdaCursorCaptureTest {
    private static final int NORMAL = 0x34001, HIDDEN = 0x34002, DISABLED = 0x34003;
    public static final class NativeModes {
        static final Map<Long, Integer> modes = new HashMap<>();
        static int writes;
        public static int glfwGetInputMode(long window, int mode) {
            require(mode == 0x33001, "Only native cursor mode may be queried");
            return modes.getOrDefault(window, NORMAL);
        }
        public static void glfwSetInputMode(long window, int mode, int value) {
            require(mode == 0x33001, "Capture must not change keyboard/raw-mouse/gameplay options");
            modes.put(window, value);
            writes++;
        }
    }
    private static final class Loader extends ClassLoader {
        Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
    }

    public static void main(String[] args) throws Exception {
        String owner = "com/example/examplemod/client/PdaCursorCapture";
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(Files.readAllBytes(Path.of(args[0], owner + ".class"))).accept(
                new ClassRemapper(writer, new SimpleRemapper(Map.of(
                        owner, "com/projecty/coremod/test/PdaCursorCaptureProbe",
                        "org/lwjgl/glfw/GLFW", Type.getInternalName(NativeModes.class)))), 0);
        Class<?> probe = new Loader().define(writer.toByteArray());
        var constructor = probe.getDeclaredConstructor();
        constructor.setAccessible(true);
        Object capture = constructor.newInstance();
        Method acquire = probe.getDeclaredMethod("acquire", long.class);
        Method active = probe.getDeclaredMethod("active");
        Method close = probe.getDeclaredMethod("close");
        for (Method method : new Method[]{acquire, active, close}) method.setAccessible(true);
        require((boolean) acquire.invoke(capture, 1L), "Opening must establish a fresh input baseline");
        require((boolean) active.invoke(capture) && NativeModes.modes.get(1L) == DISABLED, "Native cursor captured");
        int writes = NativeModes.writes;
        for (int frame = 0; frame < 100; frame++) {
            require(!(boolean) acquire.invoke(capture, 1L), "Repeated render/tick must keep the relative baseline");
        }
        require(NativeModes.writes == writes, "No repeated cursor-mode changes per frame");
        close.invoke(capture);
        require(!(boolean) active.invoke(capture) && NativeModes.modes.get(1L) == NORMAL,
                "Close, another GUI and focus loss must restore the ordinary native cursor");
        writes = NativeModes.writes;
        close.invoke(capture);
        require(NativeModes.writes == writes, "Removal after focus loss must be idempotent");
        NativeModes.modes.put(2L, HIDDEN);
        acquire.invoke(capture, 2L);
        close.invoke(capture);
        require(NativeModes.modes.get(2L) == HIDDEN, "Preserve a pre-existing custom cursor mode");
        acquire.invoke(capture, 1L);
        acquire.invoke(capture, 2L);
        require(NativeModes.modes.get(1L) == NORMAL && NativeModes.modes.get(2L) == DISABLED,
                "Window replacement must release the old window before capturing the new one");
        NativeModes.modes.put(2L, NORMAL);
        require((boolean) acquire.invoke(capture, 2L), "External mode reset while PDA owns input needs rebasing");
        NativeModes.modes.put(2L, HIDDEN);
        close.invoke(capture);
        require(NativeModes.modes.get(2L) == HIDDEN, "Do not overwrite a cursor mode already restored by another owner");
        require(!(boolean) acquire.invoke(capture, 0L) && !(boolean) active.invoke(capture), "No capture for an absent window");
        System.out.println("PDA cursor capture: production adapter, native mode restoration, repeated frames, focus/reopen, window replacement and other-owner cleanup passed; no GLFW/game started.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
