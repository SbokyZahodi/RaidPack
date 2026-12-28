package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;

/** Verifies framed_collapsible_solid.js against installed FramedBlocks collapsible block bytecode. */
public final class FramedCollapsibleSolidHookTest {
    private static final List<String> TARGETS = List.of(
            "xfacthd/framedblocks/common/block/cube/FramedCollapsibleBlock",
            "xfacthd/framedblocks/common/block/cube/FramedCollapsibleCopycatBlock");
    private static final String PROPS_OWNER = "net/minecraft/world/level/block/state/BlockBehaviour$Properties";
    private static final String PROPS_DESC = "()Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;";
    private static final String DYNAMIC_SHAPE_SRG = "m_60988_";
    private static final String FORCE_SOLID_ON_SRG = "m_280606_";

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        Invocable script = (Invocable) engine;

        try (var jar = new ZipFile(args[0])) {
            for (String target : TARGETS) {
                verifyTarget(jar, script, target);
            }
        }
        System.out.println("FramedBlocks collapsible forceSolidOn coremod: " + TARGETS.size()
                + " classes, idempotence and frames passed.");
    }

    private static void verifyTarget(ZipFile jar, Invocable script, String target) throws Exception {
        var entry = jar.getEntry(target + ".class");
        require(entry != null, "Missing class in FramedBlocks jar: " + target);
        ClassNode node = new ClassNode();
        new ClassReader(jar.getInputStream(entry).readAllBytes()).accept(node, 0);

        script.invokeFunction("forceCollapsibleSolid", node, DYNAMIC_SHAPE_SRG, FORCE_SOLID_ON_SRG);
        byte[] firstPass = write(node);
        script.invokeFunction("forceCollapsibleSolid", node, DYNAMIC_SHAPE_SRG, FORCE_SOLID_ON_SRG);
        byte[] secondPass = write(node);
        require(Arrays.equals(firstPass, secondPass), "framed_collapsible_solid must be idempotent for " + target);

        int patchedCalls = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions.size() > 0) {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            }
            if (!method.name.equals("<init>")) continue;
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call
                        && call.getOpcode() == Opcodes.INVOKEVIRTUAL
                        && call.owner.equals(PROPS_OWNER)
                        && call.name.equals(DYNAMIC_SHAPE_SRG)
                        && call.desc.equals(PROPS_DESC)) {
                    AbstractInsnNode next = call.getNext();
                    while (next != null && next.getOpcode() < 0) {
                        next = next.getNext();
                    }
                    require(next instanceof MethodInsnNode nextCall
                                    && nextCall.getOpcode() == Opcodes.INVOKEVIRTUAL
                                    && nextCall.owner.equals(PROPS_OWNER)
                                    && nextCall.name.equals(FORCE_SOLID_ON_SRG)
                                    && nextCall.desc.equals(PROPS_DESC),
                            "Expected forceSolidOn (" + FORCE_SOLID_ON_SRG + ") right after dynamicShape ("
                                    + DYNAMIC_SHAPE_SRG + ") in " + target + ".<init>");
                    patchedCalls++;
                }
            }
        }
        require(patchedCalls == 1, "Expected exactly 1 patched dynamicShape() call in " + target + ", got " + patchedCalls);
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
