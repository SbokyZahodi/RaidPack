package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Verifies zcraft_shape_perf.js against installed ZCraft ModelShapeCache bytecode. */
public final class ZcraftShapePerfHookTest {
    private static final String TARGET = "com/zcraft/decorations/model/ModelShapeCache";
    private static final String BRIDGE = "com/example/examplemod/compat/zcraft/ZcraftShapePerf";

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        Invocable script = (Invocable) engine;

        ClassNode node = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry(TARGET + ".class")).readAllBytes()).accept(node, 0);
        }

        script.invokeFunction("optimizeModelShapeCache", node);
        byte[] firstPass = write(node);
        script.invokeFunction("optimizeModelShapeCache", node);
        byte[] secondPass = write(node);
        require(Arrays.equals(firstPass, secondPass), "zcraft_shape_perf must be idempotent");

        ClassNode bridge = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[2]).resolve(BRIDGE + ".class"))).accept(bridge, 0);

        boolean foundShapeHook = false;
        boolean foundScheduleCompute = false;
        int lockFreeCalls = 0;

        for (MethodNode method : node.methods) {
            if (method.instructions.size() > 0) {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            }
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (!(insn instanceof MethodInsnNode call)) {
                    continue;
                }
                if (call.owner.equals("java/util/Map") && call.name.equals("computeIfAbsent")) {
                    require(method.name.equals("scheduleLocalShapeSetBuild"),
                            "Unexpected Map.computeIfAbsent remaining in " + method.name);
                    foundScheduleCompute = true;
                }
                if (call.owner.equals(BRIDGE)) {
                    require(bridge.methods.stream().anyMatch(m -> m.name.equals(call.name)
                                    && m.desc.equals(call.desc) && (m.access & Opcodes.ACC_STATIC) != 0),
                            "Bridge method mismatch: " + call.name + call.desc);
                    if (method.name.equals("shapeFromBoxes") && call.name.equals("unionOptimizedBoxes")) {
                        foundShapeHook = true;
                    }
                    if (call.name.equals("getOrComputeLockFree")) {
                        lockFreeCalls++;
                    }
                }
            }
        }

        require(foundShapeHook, "Expected unionOptimizedBoxes hook in shapeFromBoxes");
        require(foundScheduleCompute, "scheduleLocalShapeSetBuild task dedup must stay computeIfAbsent");
        require(lockFreeCalls >= 8, "Expected all cache computeIfAbsent calls rewritten, got " + lockFreeCalls);
        System.out.println("ZCraft shape perf coremod: binary union, lock-free cache lookups ("
                + lockFreeCalls + "), idempotence and frames passed.");
    }

    private static byte[] write(ClassNode node) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
