package com.projecty.coremod.test;

import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Tests the installed NPC jar's reader instructions without loading Minecraft. */
public final class TaczNpcUtf8Test {
    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        ClassNode node = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry("mod/cdv/tnpc/data/TemplateDataManager.class")))
                    .accept(node, 0);
        }
        require(readers(node, "(Ljava/io/File;)V") == 3, "Installed jar's reader shape changed");
        var script = (Invocable) engine;
        script.invokeFunction("useUtf8Readers", node);
        require(readers(node, "(Ljava/io/File;)V") == 0, "Default-charset readers remain");
        require(readers(node, "(Ljava/io/File;Ljava/nio/charset/Charset;)V") == 3, "UTF-8 readers missing");
        for (MethodNode method : node.methods) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        script.invokeFunction("useUtf8Readers", node);
        require(readers(node, "(Ljava/io/File;Ljava/nio/charset/Charset;)V") == 3, "Transform is not idempotent");

        // Execute the transformed real constructor sequence in a JVM-only fixture.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "NpcUtf8ReaderProbe", null, "java/lang/Object", null);
        var out = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "open",
                "(Ljava/io/File;)Ljava/io/Reader;", null, null);
        out.visitCode();
        var method = node.methods.stream().filter(m -> m.name.equals("loadTemplates")).findFirst().orElseThrow();
        AbstractInsnNode start = null;
        for (var insn : method.instructions) {
            if (insn instanceof TypeInsnNode t && t.getOpcode() == Opcodes.NEW && t.desc.equals("java/io/FileReader")) {
                start = insn;
                break;
            }
        }
        require(start != null, "Reader allocation missing");
        for (var insn = start; insn != null; insn = insn.getNext()) {
            if (insn instanceof VarInsnNode) out.visitVarInsn(Opcodes.ALOAD, 0);
            else if (insn instanceof MethodInsnNode m && m.owner.equals("java/nio/file/Path")) continue;
            else insn.clone(new HashMap<>()).accept(out);
            if (insn instanceof MethodInsnNode m && m.owner.equals("java/io/FileReader")) break;
        }
        out.visitInsn(Opcodes.ARETURN);
        out.visitMaxs(0, 0);
        out.visitEnd();
        writer.visitEnd();
        var probe = new ClassLoader() {
            Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
        }.define(writer.toByteArray());
        Path file = Files.createTempFile("project-y-npc-utf8-", ".json");
        String name = "Рейдовый боец // Ветеран рейда";
        try {
            Files.writeString(file, name, StandardCharsets.UTF_8);
            require(Charset.defaultCharset().equals(Charset.forName("windows-1251")), "Probe must run under CP1251");
            try (var reader = (Reader) probe.getMethod("open", java.io.File.class).invoke(null, file.toFile())) {
                var text = new StringBuilder();
                for (int ch; (ch = reader.read()) != -1;) text.append((char) ch);
                require(text.toString().equals(name), "UTF-8 NPC name corrupted under CP1251");
            }
        } finally { Files.deleteIfExists(file); }
        System.out.println("TaCZ NPC UTF-8 passed: installed bytecode, verifier, idempotence and CP1251 reader probe; no game.");
    }

    private static int readers(ClassNode node, String desc) {
        int count = 0;
        for (var method : node.methods) for (var insn : method.instructions)
            if (insn instanceof MethodInsnNode m && m.owner.equals("java/io/FileReader")
                    && m.name.equals("<init>") && m.desc.equals(desc)) count++;
        return count;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
