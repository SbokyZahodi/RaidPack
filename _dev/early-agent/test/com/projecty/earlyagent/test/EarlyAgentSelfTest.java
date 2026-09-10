package com.projecty.earlyagent.test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicInterpreter;
import org.objectweb.asm.tree.analysis.BasicValue;

import com.projecty.earlyagent.EarlyDisplayTransformer;

/**
 * Offline verification of the early-window patch against the real Forge
 * library bytes (no game launch needed).
 *
 * <p>Checks: the transform applies, the result verifies, the anvil factory
 * delegates to the brand helper, and every early-display member referenced by
 * the helper exists in the real jar with an exactly matching descriptor
 * (linkage audit).</p>
 */
public final class EarlyAgentSelfTest {
    private static final String RENDER_ELEMENT =
            "net/minecraftforge/fml/earlydisplay/RenderElement";
    private static final String BRAND = "net/minecraftforge/fml/earlydisplay/ProjectYBrand";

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
        assertFactoryDelegates(patchedNode, "anvil", "empty");
        assertFactoryDelegates(patchedNode, "logMessageOverlay", "logWithBrand");
        assertWidened(patchedNode, "startupLogMessages");
        assertAnalyzes(patchedNode, "anvil");
        assertAnalyzes(patchedNode, "logMessageOverlay");
        assertAnalyzes(patchedNode, "startupLogMessages");

        byte[] brandBytes = readOwnClassBytes(BRAND + ".class");
        assertTrue(brandBytes != null, "ProjectYBrand.class on test classpath");
        auditHelperLinkage(classes, brandBytes);

        System.out.println("[early-agent-test] OK: anvil removed, brand inscription wired, "
                + "linkage sound");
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

    private static byte[] readOwnClassBytes(String resource) throws Exception {
        String path = "/" + resource;
        try (InputStream in = EarlyAgentSelfTest.class.getResourceAsStream(path)) {
            if (in == null) {
                return null;
            }
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            in.transferTo(buffer);
            return buffer.toByteArray();
        }
    }

    private static ClassNode readNode(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static void assertFactoryDelegates(ClassNode node, String factory, String brandMethod) {
        MethodNode method = findMethod(node, factory);
        assertTrue(method != null, "method " + factory + " exists");
        List<AbstractInsnNode> code = new ArrayList<>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null;
                insn = insn.getNext()) {
            if (insn.getOpcode() >= 0) {
                code.add(insn);
            }
        }
        assertTrue(code.size() == 3, factory + " body is a 3-instruction delegate");
        assertTrue(code.get(0).getOpcode() == Opcodes.ALOAD, factory + " loads its argument");
        assertTrue(code.get(1) instanceof MethodInsnNode call
                && call.getOpcode() == Opcodes.INVOKESTATIC
                && call.owner.equals(BRAND)
                && call.name.equals(brandMethod)
                && call.desc.equals(EarlyDisplayTransformer.FACTORY_DESC),
                factory + " delegates to ProjectYBrand." + brandMethod);
        assertTrue(code.get(2).getOpcode() == Opcodes.ARETURN, factory + " returns the element");
    }

    private static void assertWidened(ClassNode node, String method) {
        MethodNode found = null;
        for (MethodNode candidate : node.methods) {
            if (candidate.name.equals(method)
                    && candidate.desc.equals(EarlyDisplayTransformer.STARTUP_LOG_MESSAGES_DESC)) {
                found = candidate;
            }
        }
        assertTrue(found != null, "method " + method + " exists");
        assertTrue((found.access & Opcodes.ACC_PUBLIC) != 0
                && (found.access & Opcodes.ACC_PRIVATE) == 0,
                method + " is widened to public");
    }

    private static void assertAnalyzes(ClassNode node, String methodName) {
        MethodNode target = null;
        for (MethodNode method : node.methods) {
            if (method.name.equals(methodName)) {
                target = method;
            }
        }
        assertTrue(target != null, "method " + methodName + " exists");
        try {
            new Analyzer<>(new BasicInterpreter()).analyze(node.name, target);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "SELF-TEST FAILED: " + methodName + " does not analyze: " + error.getMessage());
        }
    }

    private static void auditHelperLinkage(Map<String, byte[]> realClasses, byte[] brandBytes) {
        Map<String, ClassNode> nodes = new HashMap<>();
        for (Map.Entry<String, byte[]> entry : realClasses.entrySet()) {
            nodes.put(entry.getKey(), readNode(entry.getValue()));
        }
        ClassNode brand = readNode(brandBytes);
        List<String> problems = new ArrayList<>();
        for (MethodNode method : brand.methods) {
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null;
                    insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call) {
                    if (call.owner.startsWith("net/minecraftforge/fml/earlydisplay/")
                            && !call.owner.equals(BRAND)) {
                        if (!methodExists(nodes, call.owner + ".class", call.name, call.desc)) {
                            problems.add("missing method " + call.owner + "." + call.name
                                    + call.desc);
                        }
                    }
                } else if (insn instanceof FieldInsnNode field) {
                    if (field.owner.startsWith("net/minecraftforge/fml/earlydisplay/")
                            && !field.owner.equals(BRAND)) {
                        if (!fieldExists(nodes, field.owner + ".class", field.name, field.desc)) {
                            problems.add("missing field " + field.owner + "." + field.name
                                    + " " + field.desc);
                        }
                    }
                } else if (insn instanceof TypeInsnNode type) {
                    if (type.desc.startsWith("Lnet/minecraftforge/fml/earlydisplay/")
                            && !type.desc.equals("L" + BRAND + ";")) {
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

    private static MethodNode findMethod(ClassNode node, String name) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name)
                    && method.desc.equals(EarlyDisplayTransformer.FACTORY_DESC)) {
                return method;
            }
        }
        return null;
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException("SELF-TEST FAILED: " + message);
        }
    }
}
