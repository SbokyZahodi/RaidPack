package com.projecty.coremod.test;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;

/** Executes the production screen-to-motion clock adapter, with no Minecraft or GL bootstrap. */
public final class PdaSceneTimingTest {
    private static final String SCENE = "com/example/examplemod/client/PdaDeviceScene";
    private static final String MOTION = "com/example/examplemod/client/PdaDeviceMotion";
    private static final String PROBE = "com/projecty/coremod/test/PdaSceneClockProbe";

    // Screen.render's float is a frame DURATION, while the motion needs
    // Timer.partialTick. At a steady FPS the former stays almost constant.
    public static final class Clock {
        public static final Clock INSTANCE = new Clock();
        public float partial, frameDelta;
        public boolean paused;
        public static Clock getInstance() { return INSTANCE; }
        public float getFrameTime() { return partial; }
        public float getDeltaFrameTime() { return frameDelta; }
        public boolean isPaused() { return paused; }
    }

    public static void main(String[] args) throws Exception {
        Path classes = Path.of(args[0]);
        ClassNode scene = new ClassNode();
        new ClassReader(Files.readAllBytes(classes.resolve(SCENE + ".class"))).accept(scene, 0);
        var adapter = scene.methods.stream().filter(m -> m.name.equals("sample") && m.desc.startsWith("()"))
                .findFirst().orElseThrow(() -> new AssertionError("PDA must resolve its own interpolation time"));
        scene.methods.clear();
        adapter.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;
        scene.methods.add(adapter);
        scene.fields.clear();
        scene.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "MOTION", "L" + MOTION + ";", null, null));
        scene.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "lastPartial", "F", null, null));
        ClassWriter writer = new ClassWriter(0);
        scene.accept(new ClassRemapper(writer, new SimpleRemapper(Map.of(SCENE, PROBE,
                "net/minecraft/client/Minecraft", Type.getInternalName(Clock.class)))));
        byte[] bytes = writer.toByteArray();
        try (var loader = new URLClassLoader(new URL[]{classes.toUri().toURL()}, PdaSceneTimingTest.class.getClassLoader()) {
            Class<?> defineProbe() { return defineClass(PROBE.replace('/', '.'), bytes, 0, bytes.length); }
        }) {
            Class<?> probe = loader.defineProbe();
            Class<?> motionType = loader.loadClass(MOTION.replace('/', '.'));
            var sample = probe.getMethod("sample");
            var tick = motionType.getMethod("tick");
            var expectedSample = motionType.getMethod("sample", float.class);
            for (int fps : new int[]{30, 60, 144, 240}) {
                Object motion = motionType.getConstructor().newInstance();
                motionType.getMethod("show").invoke(motion);
                for (int i = 0; i < 4; i++) tick.invoke(motion);
                probe.getField("MOTION").set(null, motion);
                Clock.INSTANCE.paused = false;
                Clock.INSTANCE.frameDelta = 20F / fps;
                int priorTick = 0;
                Object priorPose = null;
                for (int frame = 0; frame < fps / 4; frame++) {
                    double time = frame * 20.0 / fps;
                    int whole = (int) time;
                    while (priorTick < whole) { tick.invoke(motion); priorTick++; }
                    Clock.INSTANCE.partial = (float) (time - whole);
                    Object actual = sample.invoke(null);
                    require(actual.equals(expectedSample.invoke(motion, Clock.INSTANCE.partial)),
                            "Production scene used frame duration instead of interpolation at " + fps + " FPS");
                    require(!actual.equals(priorPose), "Duplicate draw pose between rendered frames at " + fps + " FPS");
                    require(actual.equals(sample.invoke(null)), "Repeated render must not advance motion");
                    priorPose = actual;
                }
                Object frozen = sample.invoke(null);
                Clock.INSTANCE.paused = true;
                Clock.INSTANCE.partial = .987F;
                require(frozen.equals(sample.invoke(null)), "Paused scene must retain its rendered fraction");
                Clock.INSTANCE.paused = false;
            }
        }
        System.out.println("PDA clock: production adapter at 30/60/144/240 FPS, tick wraps, repeated passes and pause passed; no game or GL started.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
