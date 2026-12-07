package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Exercises the shipped transforms on installed TaCZ; never loads game classes. */
public final class TaczFieldCrosshairTest {
    private static final String BRIDGE = "com/example/examplemod/compat/tacz/TaczFieldHudCompat";

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        Map<String, String> hooks = new HashMap<>();
        try (var zip = new ZipFile(args[0])) {
            for (String[] target : new String[][]{
                    {"com/tacz/guns/client/renderer/item/GunItemRendererWrapper", "cacheMuzzlePosition",
                            "project_y_tacz_capture_barrel", "capture"},
                    {"com/tacz/guns/client/event/RenderCrosshairEvent", "renderCrosshair",
                            "project_y_tacz_draw_field_crosshair", "renderCrosshair"},
                    {"com/tacz/guns/client/model/functional/BeamRenderer", "renderLaserBeam",
                            "project_y_tacz_guard_laser", "hideLaser"}}) {
                ClassNode node = new ClassNode();
                new ClassReader(zip.getInputStream(zip.getEntry(target[0] + ".class"))).accept(node, 0);
                Map<String, byte[]> untouched = new HashMap<>();
                for (MethodNode method : node.methods) {
                    if (!method.name.equals(target[1])) untouched.put(method.name + method.desc, bytes(method));
                }
                engine.put("targetClass", node);
                String transform = "initializeCoreMod()." + target[2] + ".transformer(targetClass)";
                engine.eval(transform);
                int calls = 0;
                for (MethodNode method : node.methods) {
                    byte[] before = untouched.get(method.name + method.desc);
                    if (before != null) require(Arrays.equals(before, bytes(method)),
                            "Native ADS/reload/animation gates, hit markers and other rendering must remain intact: " + method.name);
                    for (AbstractInsnNode instruction : method.instructions) {
                        if (instruction instanceof MethodInsnNode call && call.owner.equals(BRIDGE)) {
                            require(method.name.equals(target[1]) && call.name.equals(target[3]), "Hook target");
                            if (call.name.equals("hideLaser")) {
                                require(method.instructions.indexOf(call) == 1
                                                && call.getPrevious() instanceof VarInsnNode load
                                                && load.getOpcode() == Opcodes.ALOAD && load.var == 2,
                                        "Laser guard receives the display context before any drawing");
                                require(call.getNext() instanceof JumpInsnNode branch
                                                && branch.getOpcode() == Opcodes.IFEQ
                                                && branch.getNext().getOpcode() == Opcodes.RETURN
                                                && branch.getNext().getNext() == branch.label
                                                && branch.label.getNext() instanceof FrameNode,
                                        "Suppressed laser exits before either native rendering path");
                            } else {
                                require(method.instructions.indexOf(call) == 2, "Hook precedes original instructions");
                                require(call.desc.equals(method.desc), "Static hook descriptor");
                            }
                            hooks.put(call.name, call.desc);
                            calls++;
                        }
                    }
                    if (!method.instructions.iterator().hasNext()) continue;
                    new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
                    if (method.name.equals("renderCrosshair")) {
                        require(method.instructions.size() == 4, "Native crosshair is replaced, never doubled");
                    }
                }
                require(calls == 1, "Exactly one hook per class");
                ClassWriter writer = new ClassWriter(0);
                node.accept(writer);
                byte[] first = writer.toByteArray();
                engine.eval(transform);
                writer = new ClassWriter(0);
                node.accept(writer);
                require(Arrays.equals(first, writer.toByteArray()), "Transform must be idempotent");
            }
        }
        ClassNode bridge = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[2]).resolve(BRIDGE + ".class"))).accept(bridge, 0);
        for (var hook : hooks.entrySet()) {
            require(bridge.methods.stream().anyMatch(m -> m.name.equals(hook.getKey())
                    && m.desc.equals(hook.getValue()) && (m.access & Opcodes.ACC_STATIC) != 0),
                    "Hook must resolve to a compiled static bridge: " + hook.getKey());
        }
        System.out.println("TaCZ crosshair and laser: installed-bytecode hooks verified; native gates and hit markers remain intact.");
    }

    private static byte[] bytes(MethodNode method) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "MethodSnapshot", null, "java/lang/Object", null);
        method.accept(writer);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
