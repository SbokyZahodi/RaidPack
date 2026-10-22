package com.projecty.coremod.test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

/** Checks real EventBus wrapper names using signature-only classes; no game classes are loaded. */
public final class EventSubscriberNamesTest {
    private record Handler(String owner, String method, String event) { }
    private static final String SUBSCRIBE = "Lnet/minecraftforge/eventbus/api/SubscribeEvent;";

    private static final class Signatures extends ClassLoader {
        final Map<String, List<Handler>> types = new LinkedHashMap<>();

        Signatures() { super(null); }

        void addType(String name) {
            if (types.putIfAbsent(name, new ArrayList<>()) != null) return;
            int inner = name.lastIndexOf('$');
            if (inner >= 0) addType(name.substring(0, inner));
        }

        void add(Handler handler) {
            addType(handler.owner);
            addType(handler.event);
            types.get(handler.owner).add(handler);
        }

        @Override protected Class<?> findClass(String binaryName) throws ClassNotFoundException {
            String name = binaryName.replace('.', '/');
            List<Handler> methods = types.get(name);
            if (methods == null) throw new ClassNotFoundException(binaryName);
            ClassWriter writer = new ClassWriter(0);
            writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
            // Class.getSimpleName() uses InnerClasses, exactly as it does for
            // the production nested subscribers and nested Forge event types.
            for (String type : types.keySet()) {
                int inner = type.lastIndexOf('$');
                if (inner >= 0 && (type.equals(name) || type.substring(0, inner).equals(name))) {
                    writer.visitInnerClass(type, type.substring(0, inner), type.substring(inner + 1),
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC);
                }
            }
            for (Handler handler : methods) {
                var method = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, handler.method,
                        "(L" + handler.event + ";)V", null, null);
                method.visitCode();
                method.visitInsn(Opcodes.RETURN);
                method.visitMaxs(0, 1);
                method.visitEnd();
            }
            writer.visitEnd();
            byte[] bytes = writer.toByteArray();
            return defineClass(binaryName, bytes, 0, bytes.length);
        }

        Method method(Handler handler) throws Exception {
            return loadClass(handler.owner.replace('/', '.')).getDeclaredMethod(handler.method,
                    loadClass(handler.event.replace('/', '.')));
        }
    }

    public static void main(String[] args) throws Exception {
        List<Handler> handlers = new ArrayList<>();
        try (var files = Files.walk(Path.of(args[0]))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                ClassNode node = new ClassNode();
                new ClassReader(Files.readAllBytes(file)).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
                for (var method : node.methods) {
                    if (method.visibleAnnotations == null || method.visibleAnnotations.stream()
                            .noneMatch(annotation -> annotation.desc.equals(SUBSCRIBE))) continue;
                    Type[] parameters = Type.getArgumentTypes(method.desc);
                    if (parameters.length != 1 || parameters[0].getSort() != Type.OBJECT) {
                        throw new AssertionError("Invalid subscriber signature: " + node.name + "." + method.name);
                    }
                    handlers.add(new Handler(node.name, method.name, parameters[0].getInternalName()));
                }
            }
        }
        require(handlers.size() > 100, "Expected all Project Y subscribers, not only the PDA fixtures");
        Signatures signatures = new Signatures();
        handlers.forEach(signatures::add);
        // Reproduce the original nested-class collision against the ACTUAL
        // library naming function before checking the production signatures.
        Handler oldPda = new Handler("regression/PdaClient$ForgeEvents", "onKeyInput",
                "net/minecraftforge/client/event/InputEvent$Key");
        Handler oldInventory = new Handler("regression/InventoryClient$ForgeEvents", "onKeyInput", oldPda.event);
        signatures.add(oldPda);
        signatures.add(oldInventory);
        List<Path> libraries;
        try (var files = Files.walk(Path.of(args[1]))) {
            libraries = files.filter(p -> p.getFileName().toString().matches("eventbus-[\\d.]+\\.jar")).sorted().toList();
        }
        require(!libraries.isEmpty(), "No installed Forge EventBus libraries found");
        for (Path library : libraries) {
            try (var loader = new URLClassLoader(new java.net.URL[]{library.toUri().toURL()},
                    EventSubscriberNamesTest.class.getClassLoader())) {
                Class<?> factoryType = loader.loadClass("net.minecraftforge.eventbus.IEventListenerFactory");
                Object factory = Proxy.newProxyInstance(loader, new Class<?>[]{factoryType}, (proxy, method, values) -> {
                    if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, values);
                    throw new AssertionError("Only EventBus's real naming function should run");
                });
                Method getName = factoryType.getMethod("getUniqueName", Method.class);
                String legacyName = (String) getName.invoke(factory, signatures.method(oldPda));
                require(legacyName.equals(getName.invoke(factory, signatures.method(oldInventory))),
                        "The installed library did not reproduce the reported collision");
                Map<String, Handler> names = new HashMap<>();
                List<String> collisions = new ArrayList<>();
                for (Handler handler : handlers) {
                    String name = (String) getName.invoke(factory, signatures.method(handler));
                    Handler previous = names.putIfAbsent(name, handler);
                    if (previous != null) collisions.add(previous + " vs " + handler + " -> " + name);
                }
                require(collisions.isEmpty(), library.getFileName() + " wrapper collisions:\n" + String.join("\n", collisions));
                System.out.println(library.getFileName() + ": reproduced legacy collision; " + handlers.size()
                        + " production subscriber names are unique; no Minecraft/GLFW started.");
            }
        }
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
