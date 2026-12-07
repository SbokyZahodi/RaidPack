package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;

/** Verifies TaCZ gun/attachment buffer scope wrapping on installed bytecode; never loads game classes. */
public final class TaczItemBuffersHookTest {
    private static final String BRIDGE = "com/example/examplemod/compat/tacz/OculusGunBuffers";

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        Map<String, String> requiredHooks = new HashMap<>();
        try (var zip = new ZipFile(args[0])) {
            for (String[] target : new String[][]{
                    {"com/tacz/guns/client/model/BedrockGunModel", "render",
                            "(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemStack;"
                                    + "Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;II)V",
                            "project_y_tacz_gun_model_buffers"},
                    {"com/tacz/guns/client/renderer/item/AttachmentItemRenderer", "m_108829_",
                            "(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;"
                                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
                            "project_y_tacz_attachment_item_buffers"}}) {
                ClassNode node = new ClassNode();
                new ClassReader(zip.getInputStream(zip.getEntry(target[0] + ".class"))).accept(node, 0);
                Map<String, byte[]> untouched = new HashMap<>();
                for (MethodNode method : node.methods) {
                    if (!method.name.equals(target[1]) || !method.desc.equals(target[2])) {
                        untouched.put(method.name + method.desc, bytes(method));
                    }
                }
                engine.put("targetClass", node);
                String transform = "initializeCoreMod()." + target[3] + ".transformer(targetClass)";
                engine.eval(transform);
                int transformedMethods = 0;
                for (MethodNode method : node.methods) {
                    byte[] before = untouched.get(method.name + method.desc);
                    if (before != null) {
                        require(Arrays.equals(before, bytes(method)),
                                "Other methods must stay untouched: " + method.name);
                    }
                    if (!method.instructions.iterator().hasNext()) continue;
                    new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
                    if (method.name.equals(target[1]) && method.desc.equals(target[2])) {
                        transformedMethods++;
                        verifyWrappedMethod(method, requiredHooks);
                    }
                }
                require(transformedMethods == 1, "Expected one wrapped target method in " + target[0]);

                ClassWriter writer = new ClassWriter(0);
                node.accept(writer);
                byte[] first = writer.toByteArray();
                engine.eval(transform);
                writer = new ClassWriter(0);
                node.accept(writer);
                require(Arrays.equals(first, writer.toByteArray()), "Transform must be idempotent for " + target[0]);
            }
        }
        ClassNode bridge = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[2]).resolve(BRIDGE + ".class"))).accept(bridge, 0);
        for (var hook : requiredHooks.entrySet()) {
            require(bridge.methods.stream().anyMatch(m -> m.name.equals(hook.getKey())
                            && m.desc.equals(hook.getValue()) && (m.access & Opcodes.ACC_STATIC) != 0),
                    "Hook must resolve to compiled static method: " + hook.getKey() + hook.getValue());
        }
        System.out.println("TaCZ item buffer coremod: installed-bytecode wrapping, frames, exception exit and idempotence verified.");
    }

    private static void verifyWrappedMethod(MethodNode method, Map<String, String> requiredHooks) {
        AbstractInsnNode first = method.instructions.getFirst();
        if (!(first instanceof MethodInsnNode enter)
                || !enter.owner.equals(BRIDGE)
                || !enter.name.equals("enterItemScope")
                || !enter.desc.equals("()V")) {
            throw new AssertionError("Method must enter item buffer scope first: " + method.name);
        }
        requiredHooks.put(enter.name, enter.desc);

        int returns = 0;
        int exits = 0;
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn.getOpcode() == Opcodes.RETURN) {
                returns++;
                AbstractInsnNode prev = insn.getPrevious();
                if (!(prev instanceof MethodInsnNode exit)
                        || !exit.owner.equals(BRIDGE)
                        || !exit.name.equals("exitItemScope")
                        || !exit.desc.equals("()V")) {
                    throw new AssertionError("Every RETURN must exit item buffer scope: " + method.name);
                }
                exits++;
                requiredHooks.put(exit.name, exit.desc);
            }
        }
        require(returns > 0 && exits == returns, "All returns must be guarded");
        require(!method.tryCatchBlocks.isEmpty(), "Catch-all finally handler missing");
        TryCatchBlockNode catchAll = method.tryCatchBlocks.get(method.tryCatchBlocks.size() - 1);
        require(catchAll.type == null, "Catch-all try/catch block must handle Throwable");
        AbstractInsnNode frame = catchAll.handler.getNext();
        require(frame instanceof FrameNode f && f.type == Opcodes.F_FULL, "Catch handler needs F_FULL frame");
        AbstractInsnNode catchExit = frame.getNext();
        require(catchExit instanceof MethodInsnNode exit
                        && exit.owner.equals(BRIDGE)
                        && exit.name.equals("exitItemScope")
                        && exit.desc.equals("()V"),
                "Catch handler must exit item buffer scope before rethrowing");
        require(catchExit.getNext() != null && catchExit.getNext().getOpcode() == Opcodes.ATHROW,
                "Catch handler must rethrow");
    }

    private static byte[] bytes(MethodNode method) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "MethodSnapshot", null, "java/lang/Object", null);
        method.accept(writer);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
