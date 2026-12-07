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
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;

/** Verifies tacz_render_perf.js against installed TaCZ bytecode, frames, idempotence and bridge linkage. */
public final class TaczRenderPerfHookTest {
    private static final String BRIDGE = "com/example/examplemod/compat/tacz/TaczRenderPerf";

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        Map<String, String> requiredBridge = new HashMap<>();

        try (var zip = new ZipFile(args[0])) {
            verifyClass(zip, engine, "com/tacz/guns/client/model/bedrock/BedrockPart",
                    "project_y_tacz_bone_transforms",
                    Map.of("translateAndRotateAndScale(Lcom/mojang/blaze3d/vertex/PoseStack;)V", "transformPart"),
                    requiredBridge);

            verifyClass(zip, engine, "com/tacz/guns/util/RenderDistance",
                    "project_y_tacz_shadow_lod",
                    Map.of("inRenderHighPolyModelDistance(Lcom/mojang/blaze3d/vertex/PoseStack;)Z", "isShadowPass"),
                    requiredBridge);

            verifyClass(zip, engine, "com/tacz/guns/client/model/BedrockAttachmentModel",
                    "project_y_tacz_scope_culling",
                    Map.of(
                            "renderOcularAndDivision(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;IIZ)V", "__CHECK_OCULAR__",
                            "renderTempPart(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;IILjava/util/List;)V", "__CHECK_TEMPPART__"),
                    requiredBridge);
        }

        ClassNode bridge = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[2]).resolve(BRIDGE + ".class"))).accept(bridge, 0);
        for (var entry : requiredBridge.entrySet()) {
            require(bridge.methods.stream().anyMatch(m -> m.name.equals(entry.getKey())
                            && m.desc.equals(entry.getValue()) && (m.access & Opcodes.ACC_STATIC) != 0),
                    "Missing static bridge method: " + entry.getKey() + entry.getValue());
        }
        System.out.println("TaCZ render perf coremod: bone transforms, shadow LOD, scope culling, frames and idempotence passed; no game/GL.");
    }

    private static void verifyClass(ZipFile zip, javax.script.ScriptEngine engine, String internalName,
                                    String transformerKey, Map<String, String> targetMethods,
                                    Map<String, String> requiredBridge) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(zip.getInputStream(zip.getEntry(internalName + ".class"))).accept(node, 0);

        Map<String, byte[]> untouched = new HashMap<>();
        for (MethodNode m : node.methods) {
            if (!targetMethods.containsKey(m.name + m.desc)) {
                untouched.put(m.name + m.desc, bytes(m));
            }
        }

        engine.put("targetClass", node);
        String call = "initializeCoreMod()." + transformerKey + ".transformer(targetClass)";
        engine.eval(call);

        int found = 0;
        for (MethodNode m : node.methods) {
            byte[] prev = untouched.get(m.name + m.desc);
            if (prev != null) {
                require(Arrays.equals(prev, bytes(m)), "Untouched method modified: " + internalName + "." + m.name);
            }
            if (m.instructions.size() > 0) {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, m);
            }
            String expectedHook = targetMethods.get(m.name + m.desc);
            if (expectedHook != null) {
                found++;
                if (expectedHook.equals("__CHECK_OCULAR__")) {
                    int fcmpls = 0;
                    for (AbstractInsnNode insn : m.instructions) if (insn.getOpcode() == Opcodes.FCMPL) fcmpls++;
                    require(fcmpls >= 2, "Expected two 0-radius guards in renderOcularAndDivision, found " + fcmpls);
                } else if (expectedHook.equals("__CHECK_TEMPPART__")) {
                    boolean hasFp = false;
                    for (AbstractInsnNode insn : m.instructions) {
                        if (insn instanceof MethodInsnNode c && c.name.equals("m_269069_")) hasFp = true;
                    }
                    require(hasFp, "Expected firstPerson() batching guard in renderTempPart");
                } else if (!expectedHook.isEmpty()) {
                    MethodInsnNode callInsn = findBridgeCall(m, expectedHook);
                    require(callInsn != null, "Expected bridge call " + expectedHook + " in " + internalName + "." + m.name);
                    requiredBridge.put(callInsn.name, callInsn.desc);
                }
            }
        }
        require(found == targetMethods.size(), "Expected " + targetMethods.size() + " target methods in " + internalName + ", found " + found);

        ClassWriter w1 = new ClassWriter(0);
        node.accept(w1);
        byte[] first = w1.toByteArray();

        engine.eval(call);
        ClassWriter w2 = new ClassWriter(0);
        node.accept(w2);
        require(Arrays.equals(first, w2.toByteArray()), "Transform not idempotent for " + internalName);
    }

    private static MethodInsnNode findBridgeCall(MethodNode m, String name) {
        for (AbstractInsnNode insn : m.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(BRIDGE) && call.name.equals(name)) {
                return call;
            }
        }
        return null;
    }

    private static byte[] bytes(MethodNode method) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "Snapshot", null, "java/lang/Object", null);
        method.accept(writer);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
