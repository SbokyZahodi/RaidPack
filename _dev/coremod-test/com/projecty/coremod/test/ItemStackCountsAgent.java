package com.projecty.coremod.test;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Applies the shipped coremod to real Minecraft classes in offline regressions. */
public final class ItemStackCountsAgent {
    public static void premain(String arguments, Instrumentation instrumentation) throws Exception {
        String[] paths = arguments.split("\\|", 2);
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(paths[0])));
        Invocable script = (Invocable) engine;
        // Production uses SRG names; offline execution below uses official names.
        try (var jar = new ZipFile(paths[1])) {
            for (String name : new String[]{"net/minecraft/world/item/ItemStack", "net/minecraft/network/FriendlyByteBuf"}) {
                transform(script, name, jar.getInputStream(jar.getEntry(name + ".class")).readAllBytes());
            }
        }
        instrumentation.addTransformer(new ClassFileTransformer() {
            @Override public byte[] transform(ClassLoader loader, String name, Class<?> type,
                    java.security.ProtectionDomain domain, byte[] bytes) {
                if (!name.equals("net/minecraft/world/item/ItemStack")
                        && !name.equals("net/minecraft/network/FriendlyByteBuf")) return null;
                try {
                    return ItemStackCountsAgent.transform(script, name, bytes);
                } catch (Exception exception) {
                    throw new AssertionError("Stack count coremod failed for " + name, exception);
                }
            }
        });
    }

    private static byte[] transform(Invocable script, String name, byte[] bytes) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        String function = name.endsWith("ItemStack") ? "widenSavedStackCounts" : "widenSyncedStackCounts";
        script.invokeFunction(function, node);
        int widenedCalls = 0;
        for (MethodNode method : node.methods) {
            boolean changed = false;
            for (var instruction : method.instructions) {
                if (!(instruction instanceof MethodInsnNode call)) continue;
                boolean widened = name.endsWith("ItemStack")
                        ? (method.name.equals("<init>") && method.desc.equals("(Lnet/minecraft/nbt/CompoundTag;)V")
                            && call.desc.equals("(Ljava/lang/String;)I"))
                            || (method.desc.equals("(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;")
                            && call.desc.equals("(Ljava/lang/String;I)V"))
                        : (method.name.equals("readItem") || method.name.equals("m_130267_"))
                            && (call.name.equals("readVarInt") || call.name.equals("m_130242_"))
                            || method.name.equals("writeItemStack")
                            && (call.name.equals("writeVarInt") || call.name.equals("m_130130_"));
                if (widened) { widenedCalls++; changed = true; }
            }
            if (changed) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        }
        if (widenedCalls != 2) throw new AssertionError("Expected both count conversions in " + name + ": " + widenedCalls);
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        byte[] patched = writer.toByteArray();
        script.invokeFunction(function, node);
        ClassWriter twice = new ClassWriter(0);
        node.accept(twice);
        if (!java.util.Arrays.equals(patched, twice.toByteArray())) throw new AssertionError("Coremod is not idempotent");
        return patched;
    }
}
