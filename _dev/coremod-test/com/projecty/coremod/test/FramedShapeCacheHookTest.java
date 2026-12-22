package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;

/** Verifies framed_shape_cache.js against installed FramedBlocks FramedCollapsibleBlock bytecode. */
public final class FramedShapeCacheHookTest {
    private static final String TARGET = "xfacthd/framedblocks/common/block/cube/FramedCollapsibleBlock";
    private static final long EXPECTED_SIZE = 16384L;

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        Invocable script = (Invocable) engine;

        ClassNode node = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry(TARGET + ".class")).readAllBytes()).accept(node, 0);
        }

        script.invokeFunction("expandShapeCache", node);
        byte[] firstPass = write(node);
        script.invokeFunction("expandShapeCache", node);
        byte[] secondPass = write(node);
        require(Arrays.equals(firstPass, secondPass), "framed_shape_cache must be idempotent");

        boolean foundExpanded = false;
        for (MethodNode method : node.methods) {
            if (method.instructions.size() > 0) {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            }
            if (!method.name.equals("<clinit>")) continue;
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call
                        && call.getOpcode() == Opcodes.INVOKEVIRTUAL
                        && call.owner.equals("com/google/common/cache/CacheBuilder")
                        && call.name.equals("maximumSize")
                        && call.desc.equals("(J)Lcom/google/common/cache/CacheBuilder;")) {
                    AbstractInsnNode prev = call.getPrevious();
                    while (prev != null && prev.getOpcode() < 0) {
                        prev = prev.getPrevious();
                    }
                    require(prev instanceof LdcInsnNode ldc && ldc.cst instanceof Long val && val == EXPECTED_SIZE,
                            "Expected maximumSize(" + EXPECTED_SIZE + "L) in FramedCollapsibleBlock.<clinit>, got " + prev);
                    foundExpanded = true;
                }
            }
        }
        require(foundExpanded, "Expected CacheBuilder.maximumSize call in FramedCollapsibleBlock.<clinit>");
        System.out.println("FramedBlocks shape cache coremod: 1024 -> " + EXPECTED_SIZE + ", idempotence and frames passed.");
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
