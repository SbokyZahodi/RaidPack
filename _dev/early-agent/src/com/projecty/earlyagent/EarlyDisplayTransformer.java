package com.projecty.earlyagent;

import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.Map;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Installs the Project Y early screen inside Forge's module; unexpected versions stay vanilla. */
public final class EarlyDisplayTransformer implements ClassFileTransformer {
    public static final String RENDER_ELEMENT = "net/minecraftforge/fml/earlydisplay/RenderElement";
    public static final String DISPLAY_WINDOW = "net/minecraftforge/fml/earlydisplay/DisplayWindow";
    public static final String EARLY_FRAMEBUFFER = "net/minecraftforge/fml/earlydisplay/EarlyFramebuffer";
    public static final String LOADING_OVERLAY = "net/minecraftforge/client/loading/ForgeLoadingOverlay";
    private static final String CONTEXT_OWNER = RENDER_ELEMENT + "$DisplayContext";
    private static final int GL_NEAREST = 9728;
    private static final int GL_LINEAR = 9729;
    private static final String TEMPLATE = "com/projecty/earlyagent/ProjectYEarlyScreen";
    private static final String FONT = "Lnet/minecraftforge/fml/earlydisplay/SimpleFont;";
    private static final String BUFFER = "Lnet/minecraftforge/fml/earlydisplay/SimpleBufferBuilder;";
    private static final String CONTEXT = "L" + RENDER_ELEMENT + "$DisplayContext;";
    public static final String STARTUP_LOG_MESSAGES_DESC = "(" + BUFFER + FONT + CONTEXT + ")V";
    public static final String STARTUP_PROGRESS_DESC = "(" + FONT + BUFFER + CONTEXT + "I)V";
    public static final String LAMBDA_ANVIL_DESC = "(" + FONT + BUFFER + CONTEXT + "[II)V";
    public static final String BRAND_TITLE = "PROJECT Y";
    public static final String BRAND_SUB = "EXTRACTION / SURVIVAL";

    // Require all signatures before changing anything. These stock overlays otherwise
    // bleed through the new screen during the resource-loading fade into Minecraft.
    private static final Map<String, String> OVERLAYS = Map.of(
            "startupLogMessages", STARTUP_LOG_MESSAGES_DESC,
            "memoryInfo", STARTUP_PROGRESS_DESC,
            "lambda$anvil$6", LAMBDA_ANVIL_DESC,
            "lambda$squir$5", "(" + BUFFER + CONTEXT + "[II)V",
            "lambda$forgeVersionOverlay$4", "(" + FONT + "Ljava/lang/String;" + BUFFER + FONT + CONTEXT + ")V",
            "lambda$mojang$2", "(II" + BUFFER + CONTEXT + "I)V");

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
            ProtectionDomain protectionDomain, byte[] classfileBuffer) {
        if (!RENDER_ELEMENT.equals(className) && !DISPLAY_WINDOW.equals(className)
                && !EARLY_FRAMEBUFFER.equals(className) && !LOADING_OVERLAY.equals(className)) return null;
        try {
            return switch (className) {
                case RENDER_ELEMENT -> transformRenderElement(classfileBuffer);
                case DISPLAY_WINDOW -> transformDisplayWindow(classfileBuffer);
                case EARLY_FRAMEBUFFER -> transformFramebuffer(classfileBuffer);
                case LOADING_OVERLAY -> transformLoadingOverlay(classfileBuffer);
                default -> null;
            };
        } catch (Throwable error) {
            System.err.println("[project-y-early] " + className + " patch skipped: " + error);
            return null;
        }
    }

    /** Reads template bytecode as data: its Forge references must never load in the agent loader. */
    public static byte[] transformRenderElement(byte[] basic) {
        ClassNode node = readNode(basic);
        if (!node.name.equals(RENDER_ELEMENT)
                || node.methods.stream().anyMatch(m -> m.name.startsWith("projectY"))) return null;
        MethodNode progress = findMethod(node, "startupProgressBars", STARTUP_PROGRESS_DESC);
        if (progress == null || OVERLAYS.entrySet().stream()
                .anyMatch(e -> findMethod(node, e.getKey(), e.getValue()) == null)) return null;
        ClassNode template = readTemplate();
        if (template == null) return null;
        // Fields have default JVM values; no static initializer is copied or needed.
        for (var field : template.fields) {
            if (field.name.startsWith("projectY")) {
                field.access = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC;
                node.fields.add(field);
            }
        }
        // Helpers become private static members of RenderElement. Forge's JPMS loader
        // cannot resolve an external renderer from the javaagent's application classpath.
        for (MethodNode method : template.methods) {
            if (!method.name.startsWith("projectY") || method.name.equals("projectYClose")) continue;
            method.access = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC;
            for (AbstractInsnNode instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals(TEMPLATE)) {
                    call.owner = RENDER_ELEMENT;
                } else if (instruction instanceof FieldInsnNode field && field.owner.equals(TEMPLATE)) {
                    field.owner = RENDER_ELEMENT;
                }
            }
            node.methods.add(method);
        }
        OVERLAYS.forEach((name, descriptor) -> emptyBody(findMethod(node, name, descriptor)));
        emptyBody(progress);
        progress.instructions.insertBefore(progress.instructions.getLast(), new VarInsnNode(Opcodes.ALOAD, 0));
        progress.instructions.insertBefore(progress.instructions.getLast(), new VarInsnNode(Opcodes.ALOAD, 1));
        progress.instructions.insertBefore(progress.instructions.getLast(), new VarInsnNode(Opcodes.ALOAD, 2));
        progress.instructions.insertBefore(progress.instructions.getLast(), new VarInsnNode(Opcodes.ILOAD, 3));
        progress.instructions.insertBefore(progress.instructions.getLast(), new MethodInsnNode(
                Opcodes.INVOKESTATIC, RENDER_ELEMENT, "projectYRender", STARTUP_PROGRESS_DESC, false));
        return writeNode(node, true);
    }

    /** Reflective cleanup remains harmless even if the RenderElement patch was skipped. */
    public static byte[] transformDisplayWindow(byte[] basic) {
        ClassNode node = readNode(basic);
        if (!node.name.equals(DISPLAY_WINDOW) || findMethod(node, "projectYClose", "()V") != null) return null;
        MethodNode close = findMethod(node, "close", "()V");
        MethodNode init = findMethod(node, "initRender", "(Ljava/lang/String;Ljava/lang/String;)V");
        if (close == null || init == null || node.fields.stream().noneMatch(f -> f.name.equals("fbScale") && f.desc.equals("I"))
                || node.fields.stream().noneMatch(f -> f.name.equals("fbWidth") && f.desc.equals("I"))
                || node.fields.stream().noneMatch(f -> f.name.equals("fbHeight") && f.desc.equals("I"))) return null;
        ClassNode template = readTemplate();
        if (template == null) return null;
        MethodNode cleanup = findMethod(template, "projectYClose", "()V");
        MethodNode quality = findMethod(template, "projectYFramebufferScale", "(II)I");
        if (cleanup == null || quality == null) return null;
        node.methods.add(cleanup);
        node.methods.add(quality);
        close.instructions.insert(new MethodInsnNode(Opcodes.INVOKESTATIC, DISPLAY_WINDOW,
                "projectYClose", "()V", false));
        // This controls texture resolution only. Presentation patches separately remove
        // Forge's extra multiplication by scale when calculating the screen rectangle.
        InsnList resolution = new InsnList();
        resolution.add(new VarInsnNode(Opcodes.ALOAD, 0));
        resolution.add(new VarInsnNode(Opcodes.ALOAD, 0));
        resolution.add(new FieldInsnNode(Opcodes.GETFIELD, DISPLAY_WINDOW, "fbWidth", "I"));
        resolution.add(new VarInsnNode(Opcodes.ALOAD, 0));
        resolution.add(new FieldInsnNode(Opcodes.GETFIELD, DISPLAY_WINDOW, "fbHeight", "I"));
        resolution.add(new MethodInsnNode(Opcodes.INVOKESTATIC, DISPLAY_WINDOW,
                "projectYFramebufferScale", "(II)I", false));
        resolution.add(new FieldInsnNode(Opcodes.PUTFIELD, DISPLAY_WINDOW, "fbScale", "I"));
        init.instructions.insert(resolution);
        // The prefix call has zero stack effect. Preserve Forge's original frames;
        // recomputing the whole DisplayWindow without all dependencies would lose types.
        return writeNode(node, false);
    }

    /** Smooth the early window's texture sampling and framebuffer blit. */
    public static byte[] transformFramebuffer(byte[] basic) {
        ClassNode node = readNode(basic);
        if (!node.name.equals(EARLY_FRAMEBUFFER)) return null;
        MethodNode constructor = findMethod(node, "<init>", "(" + CONTEXT + ")V");
        MethodNode draw = findMethod(node, "draw", "(II)V");
        if (constructor == null || draw == null || !replacePresentationScale(draw)
                || replaceNearestFilters(constructor) != 2 || replaceNearestFilters(draw) != 1) return null;
        return writeNode(node, false);
    }

    /** Forge resets nearest sampling during the resource-loading handoff; patch that too. */
    public static byte[] transformLoadingOverlay(byte[] basic) {
        ClassNode node = readNode(basic);
        if (!node.name.equals(LOADING_OVERLAY)) return null;
        // The runtime method name is SRG-mapped; the GUI render descriptor is stable.
        MethodNode render = node.methods.stream()
                .filter(m -> m.desc.equals("(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
                .findFirst().orElse(null);
        if (render == null || !replacePresentationScale(render) || replaceNearestFilters(render) != 2) return null;
        return writeNode(node, false);
    }

    private static int replaceNearestFilters(MethodNode method) {
        int replaced = 0;
        for (AbstractInsnNode instruction : method.instructions) {
            if (!(instruction instanceof MethodInsnNode call) || !call.owner.startsWith("org/lwjgl/opengl/")
                    || !((call.name.equals("glTexParameterIi") || call.name.equals("glTexParameteri"))
                            && call.desc.equals("(III)V")
                        || call.name.equals("glBlitFramebuffer") && call.desc.equals("(IIIIIIIIII)V"))) continue;
            AbstractInsnNode value = realPrevious(call);
            if (value instanceof IntInsnNode number && number.operand == GL_NEAREST
                    || value instanceof LdcInsnNode constant && Integer.valueOf(GL_NEAREST).equals(constant.cst)) {
                method.instructions.set(value, new LdcInsnNode(GL_LINEAR));
                replaced++;
            }
        }
        return replaced;
    }

    private static boolean replacePresentationScale(MethodNode method) {
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(CONTEXT_OWNER)
                    && call.name.equals("scale") && call.desc.equals("()I")) {
                AbstractInsnNode next = realNext(call);
                // Source rectangle still needs context.scale(); only the floating-point
                // destination scale expression uses this specific scale()->I2F sequence.
                if (next == null || next.getOpcode() != Opcodes.I2F) continue;
                if (!(realNext(next) instanceof VarInsnNode variable) || variable.getOpcode() != Opcodes.FLOAD) continue;
                InsnNode discard = new InsnNode(Opcodes.POP);
                method.instructions.set(call, discard);
                method.instructions.insert(discard, new InsnNode(Opcodes.ICONST_1));
                return true;
            }
        }
        return false;
    }

    private static AbstractInsnNode realPrevious(AbstractInsnNode instruction) {
        do { instruction = instruction.getPrevious(); } while (instruction != null && instruction.getOpcode() < 0);
        return instruction;
    }

    private static AbstractInsnNode realNext(AbstractInsnNode instruction) {
        do { instruction = instruction.getNext(); } while (instruction != null && instruction.getOpcode() < 0);
        return instruction;
    }

    private static ClassNode readTemplate() {
        try (InputStream input = EarlyDisplayTransformer.class.getResourceAsStream("/" + TEMPLATE + ".class")) {
            if (input == null) return null;
            return readNode(input.readAllBytes());
        } catch (Exception error) {
            throw new IllegalStateException("Cannot read early screen template", error);
        }
    }

    private static byte[] writeNode(ClassNode node, boolean frames) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS
                | (frames ? ClassWriter.COMPUTE_FRAMES : 0)) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                return "java/lang/Object";
            }
        };
        node.accept(writer);
        return writer.toByteArray();
    }

    private static ClassNode readNode(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode findMethod(ClassNode node, String name, String descriptor) {
        return node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(descriptor))
                .findFirst().orElse(null);
    }

    private static void emptyBody(MethodNode method) {
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        if (method.localVariables != null) method.localVariables.clear();
        if (method.visibleLocalVariableAnnotations != null) method.visibleLocalVariableAnnotations.clear();
        if (method.invisibleLocalVariableAnnotations != null) method.invisibleLocalVariableAnnotations.clear();
        method.instructions.add(new InsnNode(Opcodes.RETURN));
    }
}
