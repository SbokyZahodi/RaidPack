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
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Verifies ambient_sound_offset.js against installed AmbientSounds bytecode. */
public final class AmbientSoundOffsetHookTest {
    private static final String TARGET = "team/creative/ambientsounds/sound/AmbientSound$SoundStream$1";

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        Invocable script = (Invocable) engine;

        ClassNode node = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry(TARGET + ".class")).readAllBytes()).accept(node, 0);
        }

        script.invokeFunction("disableBrokenRandomSeek", node);
        byte[] firstPass = write(node);
        script.invokeFunction("disableBrokenRandomSeek", node);
        byte[] secondPass = write(node);
        require(Arrays.equals(firstPass, secondPass), "ambient_sound_offset must be idempotent");

        boolean checked = false;
        for (MethodNode method : node.methods) {
            if (method.instructions.size() > 0) {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            }
            if (!method.name.equals("m_120169_")) {
                continue;
            }
            checked = true;
            boolean foundAlwaysFalse = false;
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof FieldInsnNode field && field.name.equals("playSoundWithOffset")) {
                    throw new AssertionError("playSoundWithOffset guard was not bypassed");
                }
                if (insn.getOpcode() == Opcodes.ICONST_0
                        && insn.getNext() instanceof JumpInsnNode jump
                        && jump.getOpcode() == Opcodes.IFEQ) {
                    foundAlwaysFalse = true;
                }
            }
            require(foundAlwaysFalse, "Expected ICONST_0; IFEQ short-circuit in m_120169_");
        }
        require(checked, "Expected m_120169_ in AmbientSound$SoundStream$1");
        System.out.println("AmbientSounds offset coremod: bypass, idempotence and frames passed.");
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
