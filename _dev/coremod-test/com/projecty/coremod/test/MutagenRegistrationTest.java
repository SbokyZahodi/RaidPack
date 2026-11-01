package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/** Checks the compiled mod entry point without loading Minecraft or starting Forge. */
public final class MutagenRegistrationTest {
    private static final String ROOT = "com/example/examplemod/";
    private static final String BUS = "(Lnet/minecraftforge/eventbus/api/IEventBus;)V";
    private static final String DEFERRED = "net/minecraftforge/registries/DeferredRegister";

    public static void main(String[] args) throws Exception {
        Path classes = Path.of(args[0]);
        ClassNode entry = read(classes, ROOT + "ExampleMod");
        MethodNode constructor = entry.methods.stream().filter(method -> method.name.equals("<init>"))
                .findFirst().orElseThrow();
        int items = call(constructor, ROOT + "content/MutagenContent", "register", "()V");
        int effects = call(constructor, ROOT + "medical/RaidMutagenEffects", "register", BUS);
        require(items >= 0, "Mutagen items are never initialized by the mod constructor");
        require(effects >= 0, "RaidMutagenEffects is not attached to the mod event bus; login/logout will crash");
        int sharedItems = -1;
        for (int i = 0; i < constructor.instructions.size(); i++) {
            if (constructor.instructions.get(i) instanceof FieldInsnNode field
                    && field.getOpcode() == Opcodes.GETSTATIC && field.owner.equals(ROOT + "ExampleMod")
                    && field.name.equals("ITEMS")) {
                AbstractInsnNode next = field.getNext();
                while (next != null && !(next instanceof MethodInsnNode)) next = next.getNext();
                if (next instanceof MethodInsnNode method && method.owner.equals(DEFERRED)
                        && method.name.equals("register") && method.desc.equals(BUS)) sharedItems = i;
            }
        }
        require(sharedItems > items, "Mutagen item declarations must run before the shared item register is attached");
        require(sharedItems > effects, "Mutagen registrations must be wired during initial mod construction");
        MethodNode register = read(classes, ROOT + "medical/RaidMutagenEffects").methods.stream()
                .filter(method -> method.name.equals("register") && method.desc.equals(BUS)).findFirst().orElseThrow();
        require(call(register, DEFERRED, "register", BUS) >= 0,
                "Effect register() does not attach its DeferredRegister to the mod bus");
        System.out.println("Mutagen registration: compiled constructor wires items/effects before shared registration; no Minecraft or Forge client started.");
    }

    private static int call(MethodNode method, String owner, String name, String descriptor) {
        int found = -1;
        for (int i = 0; i < method.instructions.size(); i++) {
            if (method.instructions.get(i) instanceof MethodInsnNode call && call.owner.equals(owner)
                    && call.name.equals(name) && call.desc.equals(descriptor)) {
                require(found == -1, "Registration is called twice: " + owner + "." + name);
                found = i;
            }
        }
        return found;
    }

    private static ClassNode read(Path classes, String name) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(Files.readAllBytes(classes.resolve(name + ".class"))).accept(node, 0);
        return node;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
