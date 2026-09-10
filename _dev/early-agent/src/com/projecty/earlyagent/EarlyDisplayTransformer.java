package com.projecty.earlyagent;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Load-time patch for Forge's early loading window.
 *
 * <p>Every branch fails open: any unexpected bytecode (different Forge
 * version) or any error leaves the vanilla window untouched, so the game
 * always starts.</p>
 */
public final class EarlyDisplayTransformer implements ClassFileTransformer {
    public static final String RENDER_ELEMENT = "net/minecraftforge/fml/earlydisplay/RenderElement";
    public static final String SIMPLE_FONT = "Lnet/minecraftforge/fml/earlydisplay/SimpleFont;";
    public static final String RENDER_ELEMENT_TYPE = "Lnet/minecraftforge/fml/earlydisplay/RenderElement;";
    public static final String BRAND = "net/minecraftforge/fml/earlydisplay/ProjectYBrand";
    public static final String STARTUP_LOG_MESSAGES_DESC =
            "(Lnet/minecraftforge/fml/earlydisplay/SimpleBufferBuilder;"
            + "Lnet/minecraftforge/fml/earlydisplay/SimpleFont;"
            + "Lnet/minecraftforge/fml/earlydisplay/RenderElement$DisplayContext;)V";
    public static final String FACTORY_DESC =
            "(Lnet/minecraftforge/fml/earlydisplay/SimpleFont;)"
            + "Lnet/minecraftforge/fml/earlydisplay/RenderElement;";

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
            ProtectionDomain protectionDomain, byte[] classfileBuffer) {
        if (!RENDER_ELEMENT.equals(className)) {
            return null;
        }
        try {
            return transformRenderElement(classfileBuffer);
        } catch (Throwable error) {
            System.err.println("[project-y-early] RenderElement patch skipped: " + error);
            return null;
        }
    }

    /**
     * Pure function over class bytes.
     *
     * @return patched bytes, or {@code null} to keep vanilla
     */
    public static byte[] transformRenderElement(byte[] basic) {
        ClassNode node = new ClassNode();
        new ClassReader(basic).accept(node, 0);
        boolean widened = false;
        boolean anvil = false;
        boolean log = false;
        for (MethodNode method : node.methods) {
            if (method.name.equals("startupLogMessages") && method.desc.equals(STARTUP_LOG_MESSAGES_DESC)) {
                method.access =
                        (method.access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PUBLIC;
                widened = true;
            } else if (method.name.equals("anvil") && method.desc.equals(FACTORY_DESC)) {
                replaceFactoryBody(method, "empty");
                anvil = true;
            } else if (method.name.equals("logMessageOverlay") && method.desc.equals(FACTORY_DESC)) {
                replaceFactoryBody(method, "logWithBrand");
                log = true;
            }
        }
        if (!widened || !anvil || !log) {
            return null;
        }
        ClassWriter writer =
                new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
                    @Override
                    protected String getCommonSuperClass(String type1, String type2) {
                        return "java/lang/Object";
                    }
                };
        node.accept(writer);
        return writer.toByteArray();
    }

    private static void replaceFactoryBody(MethodNode method, String brandMethod) {
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        if (method.localVariables != null) {
            method.localVariables.clear();
        }
        if (method.visibleLocalVariableAnnotations != null) {
            method.visibleLocalVariableAnnotations.clear();
        }
        if (method.invisibleLocalVariableAnnotations != null) {
            method.invisibleLocalVariableAnnotations.clear();
        }
        method.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        method.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BRAND, brandMethod,
                FACTORY_DESC, false));
        method.instructions.add(new InsnNode(Opcodes.ARETURN));
    }
}
