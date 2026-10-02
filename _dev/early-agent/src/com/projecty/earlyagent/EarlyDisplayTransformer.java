package com.projecty.earlyagent;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Load-time patch for Forge's early loading window.
 *
 * <p>Every branch fails open: any unexpected bytecode (different Forge
 * version) or any error leaves the vanilla window untouched, so the game
 * always starts.</p>
 *
 * <p>The patch deliberately references only classes from Forge's own
 * {@code fmlearlydisplay} module. At runtime {@code RenderElement} is loaded
 * by Forge's module classloader, which cannot see the agent jar on the
 * application classpath — an external brand helper there is a guaranteed
 * {@code NoClassDefFoundError}. So the brand is woven directly into
 * {@code startupLogMessages} (which already renders inside an open
 * {@code FONT} buffer begun by {@code renderText}: no extra
 * begin/draw/shader calls needed), and the anvil renderer is emptied.</p>
 */
public final class EarlyDisplayTransformer implements ClassFileTransformer {
    public static final String RENDER_ELEMENT = "net/minecraftforge/fml/earlydisplay/RenderElement";

    private static final String SIMPLE_FONT = "net/minecraftforge/fml/earlydisplay/SimpleFont";
    private static final String DISPLAY_TEXT = "net/minecraftforge/fml/earlydisplay/SimpleFont$DisplayText";
    private static final String SIMPLE_BUFFER_BUILDER =
            "net/minecraftforge/fml/earlydisplay/SimpleBufferBuilder";
    private static final String DISPLAY_CONTEXT =
            "net/minecraftforge/fml/earlydisplay/RenderElement$DisplayContext";
    private static final String COLOUR_SCHEME = "net/minecraftforge/fml/earlydisplay/ColourScheme";
    private static final String COLOUR = "net/minecraftforge/fml/earlydisplay/ColourScheme$Colour";

    public static final String STARTUP_LOG_MESSAGES_DESC =
            "(L" + SIMPLE_BUFFER_BUILDER + ";"
            + "L" + SIMPLE_FONT + ";"
            + "L" + DISPLAY_CONTEXT + ";)V";
    public static final String LAMBDA_ANVIL_DESC =
            "(L" + SIMPLE_FONT + ";"
            + "L" + SIMPLE_BUFFER_BUILDER + ";"
            + "L" + DISPLAY_CONTEXT + ";[II)V";

    public static final String BRAND_TITLE = "PROJECT Y";
    public static final String BRAND_SUB = "THE ZONE // EXTRACTION PROTOCOL";

    /** First free local slot: startupLogMessages uses 0-2 for args, 3-9 for its own state. */
    private static final int LOCAL_BRIGHT = 10;
    private static final int LOCAL_SCALE = 11;
    private static final int LOCAL_BASE_X = 12;
    private static final int LOCAL_BASE_Y = 13;
    private static final int LOCAL_DIM = 14;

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
        boolean branded = false;
        boolean anvil = false;
        for (MethodNode method : node.methods) {
            if (method.name.equals("startupLogMessages") && method.desc.equals(STARTUP_LOG_MESSAGES_DESC)) {
                appendBrand(method);
                branded = true;
            } else if (method.name.equals("lambda$anvil$6") && method.desc.equals(LAMBDA_ANVIL_DESC)) {
                emptyBody(method);
                anvil = true;
            }
        }
        if (!branded || !anvil) {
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

    /**
     * Appends the two-line brand to the log-message renderer. The buffer is
     * already begun as {@code FONT}/{@code POS_TEX_COLOR} by
     * {@code renderText}, so new glyph vertices simply ride along to its
     * {@code draw()} call.
     */
    private static void appendBrand(MethodNode method) {
        AbstractInsnNode ret = findReturn(method);
        InsnList brand = new InsnList();
        // int bright = ctx.colourScheme().foreground().packedint(RenderElement.globalAlpha);
        brand.add(new VarInsnNode(Opcodes.ALOAD, 2));
        brand.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, DISPLAY_CONTEXT, "colourScheme",
                "()L" + COLOUR_SCHEME + ";", false));
        brand.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, COLOUR_SCHEME, "foreground",
                "()L" + COLOUR + ";", false));
        brand.add(new FieldInsnNode(Opcodes.GETSTATIC, RENDER_ELEMENT, "globalAlpha", "I"));
        brand.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, COLOUR, "packedint", "(I)I", false));
        brand.add(new VarInsnNode(Opcodes.ISTORE, LOCAL_BRIGHT));
        // int scale = ctx.scale();
        brand.add(new VarInsnNode(Opcodes.ALOAD, 2));
        brand.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, DISPLAY_CONTEXT, "scale", "()I", false));
        brand.add(new VarInsnNode(Opcodes.ISTORE, LOCAL_SCALE));
        // int baseX = 10 * scale;
        brand.add(new IntInsnNode(Opcodes.BIPUSH, 10));
        brand.add(new VarInsnNode(Opcodes.ILOAD, LOCAL_SCALE));
        brand.add(new InsnNode(Opcodes.IMUL));
        brand.add(new VarInsnNode(Opcodes.ISTORE, LOCAL_BASE_X));
        // int baseY = 10 * scale + font.lineSpacing();
        brand.add(new IntInsnNode(Opcodes.BIPUSH, 10));
        brand.add(new VarInsnNode(Opcodes.ILOAD, LOCAL_SCALE));
        brand.add(new InsnNode(Opcodes.IMUL));
        brand.add(new VarInsnNode(Opcodes.ALOAD, 1));
        brand.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, SIMPLE_FONT, "lineSpacing", "()I", false));
        brand.add(new InsnNode(Opcodes.IADD));
        brand.add(new VarInsnNode(Opcodes.ISTORE, LOCAL_BASE_Y));
        // Title line.
        emitBrandLine(brand, BRAND_TITLE, LOCAL_BRIGHT, false);
        // int dim = ((bright >>> 24) / 2 << 24) | (bright & 0xFFFFFF);
        brand.add(new VarInsnNode(Opcodes.ILOAD, LOCAL_BRIGHT));
        brand.add(new IntInsnNode(Opcodes.BIPUSH, 24));
        brand.add(new InsnNode(Opcodes.IUSHR));
        brand.add(new InsnNode(Opcodes.ICONST_2));
        brand.add(new InsnNode(Opcodes.IDIV));
        brand.add(new IntInsnNode(Opcodes.BIPUSH, 24));
        brand.add(new InsnNode(Opcodes.ISHL));
        brand.add(new VarInsnNode(Opcodes.ILOAD, LOCAL_BRIGHT));
        brand.add(new LdcInsnNode(0xFFFFFF));
        brand.add(new InsnNode(Opcodes.IAND));
        brand.add(new InsnNode(Opcodes.IOR));
        brand.add(new VarInsnNode(Opcodes.ISTORE, LOCAL_DIM));
        // Subtitle line, one font row below the title.
        emitBrandLine(brand, BRAND_SUB, LOCAL_DIM, true);
        method.instructions.insertBefore(ret, brand);
    }

    /**
     * Emits {@code font.generateVerticesForTexts(baseX, baseY[+lineSpacing],
     * bb, new DisplayText[] { new DisplayText(text, colourLocal) });}.
     */
    private static void emitBrandLine(InsnList brand, String text, int colourLocal,
            boolean secondRow) {
        brand.add(new VarInsnNode(Opcodes.ALOAD, 1));
        brand.add(new VarInsnNode(Opcodes.ILOAD, LOCAL_BASE_X));
        brand.add(new VarInsnNode(Opcodes.ILOAD, LOCAL_BASE_Y));
        if (secondRow) {
            brand.add(new VarInsnNode(Opcodes.ALOAD, 1));
            brand.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, SIMPLE_FONT, "lineSpacing", "()I",
                    false));
            brand.add(new InsnNode(Opcodes.IADD));
        }
        brand.add(new VarInsnNode(Opcodes.ALOAD, 0));
        brand.add(new InsnNode(Opcodes.ICONST_1));
        brand.add(new TypeInsnNode(Opcodes.ANEWARRAY, DISPLAY_TEXT));
        brand.add(new InsnNode(Opcodes.DUP));
        brand.add(new InsnNode(Opcodes.ICONST_0));
        brand.add(new TypeInsnNode(Opcodes.NEW, DISPLAY_TEXT));
        brand.add(new InsnNode(Opcodes.DUP));
        brand.add(new LdcInsnNode(text));
        brand.add(new VarInsnNode(Opcodes.ILOAD, colourLocal));
        brand.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, DISPLAY_TEXT, "<init>",
                "(Ljava/lang/String;I)V", false));
        brand.add(new InsnNode(Opcodes.AASTORE));
        brand.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, SIMPLE_FONT, "generateVerticesForTexts",
                "(IIL" + SIMPLE_BUFFER_BUILDER + ";[L" + DISPLAY_TEXT + ";)L" + SIMPLE_BUFFER_BUILDER
                        + ";",
                false));
        brand.add(new InsnNode(Opcodes.POP));
    }

    private static AbstractInsnNode findReturn(MethodNode method) {
        for (AbstractInsnNode insn = method.instructions.getLast(); insn != null;
                insn = insn.getPrevious()) {
            if (insn.getOpcode() == Opcodes.RETURN) {
                return insn;
            }
        }
        throw new IllegalStateException("no RETURN in " + method.name + method.desc);
    }

    private static void emptyBody(MethodNode method) {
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
        method.instructions.add(new InsnNode(Opcodes.RETURN));
    }
}
