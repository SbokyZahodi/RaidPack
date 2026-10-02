package com.projecty.earlyagent.test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicInterpreter;

import com.projecty.earlyagent.EarlyDisplayTransformer;

/**
 * Offline verification of the early-window patch against the real Forge
 * library bytes (no game launch needed).
 *
 * <p>Checks: the transform applies, the result verifies, the anvil renderer
 * is emptied, the brand lines are woven into {@code startupLogMessages},
 * nothing references the (module-invisible) agent helper anymore, and every
 * early-display member touched by the patched methods exists in the real jar
 * with an exactly matching descriptor (linkage audit).</p>
 */
public final class EarlyAgentSelfTest {
    private static final String RENDER_ELEMENT =
            "net/minecraftforge/fml/earlydisplay/RenderElement";
    private static final String EARLYDISPLAY = "net/minecraftforge/fml/earlydisplay/";

    private EarlyAgentSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        Path jar = locateEarlyDisplayJar();
        System.out.println("[early-agent-test] library: " + jar);
        Map<String, byte[]> classes = readAllClasses(jar);
        byte[] original = classes.get(RENDER_ELEMENT + ".class");
        assertTrue(original != null, "RenderElement.class present in " + jar);

        byte[] patched = EarlyDisplayTransformer.transformRenderElement(original);
        assertTrue(patched != null, "transform applies to this Forge version");

        // Whole-class verification would need fmlloader/LWJGL on the classpath,
        // so verify exactly the methods the patch touches. BasicInterpreter
        // checks frame/type correctness without loading any classes.
        ClassNode patchedNode = readNode(patched);
        MethodNode logMessages = findMethod(patchedNode, "startupLogMessages",
                EarlyDisplayTransformer.STARTUP_LOG_MESSAGES_DESC);
        assertTrue(logMessages != null, "method startupLogMessages exists");
        assertBrandWoven(logMessages);
        assertAnalyzes(patchedNode, logMessages);

        MethodNode anvil = findMethod(patchedNode, "lambda$anvil$6",
                EarlyDisplayTransformer.LAMBDA_ANVIL_DESC);
        assertTrue(anvil != null, "method lambda$anvil$6 exists");
        assertEmptied(anvil);
        assertAnalyzes(patchedNode, anvil);

        assertNoHelperReference(patchedNode);
        auditPatchedLinkage(classes, patchedNode, Set.of(logMessages, anvil));

        System.out.println("[early-agent-test] OK: anvil removed, brand woven in, "
                + "linkage sound");
    }

    private static void assertBrandWoven(MethodNode method) {
        Set<String> strings = new HashSet<>();
        int textCalls = 0;
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null;
                insn = insn.getNext()) {
            if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof String text) {
                strings.add(text);
            } else if (insn instanceof MethodInsnNode call
                    && call.name.equals("generateVerticesForTexts")) {
                textCalls++;
                assertTrue(call.owner.equals(EARLYDISPLAY + "SimpleFont")
                        && call.desc.equals("(IILnet/minecraftforge/fml/earlydisplay/"
                                + "SimpleBufferBuilder;[Lnet/minecraftforge/fml/earlydisplay/"
                                + "SimpleFont$DisplayText;)Lnet/minecraftforge/fml/earlydisplay/"
                                + "SimpleBufferBuilder;"),
                        "brand text call keeps the vanilla signature");
            }
        }
        assertTrue(strings.contains(EarlyDisplayTransformer.BRAND_TITLE),
                "brand title woven into startupLogMessages");
        assertTrue(strings.contains(EarlyDisplayTransformer.BRAND_SUB),
                "brand subtitle woven into startupLogMessages");
        assertTrue(textCalls >= 3,
                "log lines plus two brand lines render (calls: " + textCalls + ")");
    }

    private static void assertEmptied(MethodNode method) {
        List<AbstractInsnNode> code = new ArrayList<>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null;
                insn = insn.getNext()) {
            if (insn.getOpcode() >= 0) {
                code.add(insn);
            }
        }
        assertTrue(code.size() == 1 && code.get(0).getOpcode() == Opcodes.RETURN,
                "lambda$anvil$6 renders nothing");
    }

    private static void assertNoHelperReference(ClassNode node) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null;
                    insn = insn.getNext()) {
                String owner = null;
                if (insn instanceof MethodInsnNode call) {
                    owner = call.owner;
                } else if (insn instanceof FieldInsnNode field) {
                    owner = field.owner;
                } else if (insn instanceof TypeInsnNode type && type.desc.startsWith("L")) {
                    owner = type.desc.substring(1, type.desc.length() - 1);
                }
                assertTrue(owner == null || !owner.equals(EARLYDISPLAY + "ProjectYBrand"),
                        "no reference to the module-invisible helper in " + method.name);
            }
        }
    }

    /**
     * Every early-display member touched by the patched methods must exist in
     * the real jar with an exactly matching descriptor. Anything else (JDK,
     * other Forge modules) keeps its vanilla linkage, which this Forge
     * version already guarantees.
     */
    private static void auditPatchedLinkage(Map<String, byte[]> realClasses, ClassNode patched,
            Set<MethodNode> patchedMethods) {
        Map<String, ClassNode> nodes = new HashMap<>();
        for (Map.Entry<String, byte[]> entry : realClasses.entrySet()) {
            nodes.put(entry.getKey(), readNode(entry.getValue()));
        }
        List<String> problems = new ArrayList<>();
        for (MethodNode method : patched.methods) {
            if (!patchedMethods.contains(method)) {
                continue;
            }
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null;
                    insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call) {
                    if (call.owner.startsWith(EARLYDISPLAY)) {
                        if (!methodExists(nodes, call.owner + ".class", call.name, call.desc)) {
                            problems.add("missing method " + call.owner + "." + call.name
                                    + call.desc);
                        }
                    }
                } else if (insn instanceof FieldInsnNode field) {
                    if (field.owner.startsWith(EARLYDISPLAY)) {
                        if (!fieldExists(nodes, field.owner + ".class", field.name, field.desc)) {
                            problems.add("missing field " + field.owner + "." + field.name
                                    + " " + field.desc);
                        }
                    }
                } else if (insn instanceof TypeInsnNode type) {
                    if (type.desc.startsWith("L" + EARLYDISPLAY)) {
                        String key = type.desc.substring(1, type.desc.length() - 1) + ".class";
                        if (!nodes.containsKey(key)) {
                            problems.add("missing type " + type.desc);
                        }
                    }
                }
            }
        }
        assertTrue(problems.isEmpty(), "helper linkage sound, problems: " + problems);
    }

    private static Path locateEarlyDisplayJar() throws Exception {
        String appData = System.getenv("APPDATA");
        List<Path> candidates = new ArrayList<>();
        if (appData != null) {
            candidates.add(Paths.get(appData, "PrismLauncher", "libraries",
                    "net", "minecraftforge", "fmlearlydisplay", "1.20.1-47.4.10",
                    "fmlearlydisplay-1.20.1-47.4.10.jar"));
        }
        String userHome = System.getProperty("user.home");
        Path gradleCache = Paths.get(userHome, ".gradle", "caches", "forge_gradle",
                "maven_downloader", "net", "minecraftforge", "fmlearlydisplay");
        if (Files.isDirectory(gradleCache)) {
            try (var stream = Files.walk(gradleCache, 4)) {
                stream.filter(p -> p.getFileName().toString().endsWith(".jar")
                        && !p.getFileName().toString().contains("sources"))
                        .sorted()
                        .forEach(candidates::add);
            }
        }
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException(
                "fmlearlydisplay jar not found; checked " + candidates);
    }

    private static Map<String, byte[]> readAllClasses(Path jar) throws Exception {
        Map<String, byte[]> result = new HashMap<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.getName().endsWith(".class")) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        result.put(entry.getName(), in.readAllBytes());
                    }
                }
            }
        }
        return result;
    }

    private static ClassNode readNode(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static void assertAnalyzes(ClassNode node, MethodNode target) {
        try {
            new Analyzer<>(new BasicInterpreter()).analyze(node.name, target);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "SELF-TEST FAILED: " + target.name + " does not analyze: " + error.getMessage());
        }
    }

    private static MethodNode findMethod(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) {
                return method;
            }
        }
        return null;
    }

    private static boolean methodExists(Map<String, ClassNode> nodes, String key, String name,
            String desc) {
        ClassNode node = nodes.get(key);
        if (node == null) {
            return false;
        }
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) {
                return true;
            }
        }
        return false;
    }

    private static boolean fieldExists(Map<String, ClassNode> nodes, String key, String name,
            String desc) {
        ClassNode node = nodes.get(key);
        if (node == null) {
            return false;
        }
        for (var field : node.fields) {
            if (field.name.equals(name) && field.desc.equals(desc)) {
                return true;
            }
        }
        return false;
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException("SELF-TEST FAILED: " + message);
        }
    }
}
