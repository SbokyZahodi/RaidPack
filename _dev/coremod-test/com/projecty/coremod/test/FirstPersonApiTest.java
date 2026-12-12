package com.projecty.coremod.test;

import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/** Audits the First-person Model and TaCZ API surface used by the bridge, without Minecraft. */
public final class FirstPersonApiTest {
    public static void main(String[] args) throws Exception {
        try (var fpm = new ZipFile(args[0]); var tacz = new ZipFile(args[1])) {
            ClassNode core = read(fpm, "dev/tr7zw/firstperson/FirstPersonModelCore.class");
            require(hasField(core, "instance", "Ldev/tr7zw/firstperson/FirstPersonModelCore;",
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC),
                    "FirstPersonModelCore.instance");
            require(hasMethod(core, "getLogicHandler", "()Ldev/tr7zw/firstperson/LogicHandler;", Opcodes.ACC_PUBLIC),
                    "FirstPersonModelCore.getLogicHandler()");
            ClassNode logic = read(fpm, "dev/tr7zw/firstperson/LogicHandler.class");
            require(hasMethod(logic, "addAutoVanillaHandsItem", "(Lnet/minecraft/world/item/Item;)V", Opcodes.ACC_PUBLIC),
                    "LogicHandler.addAutoVanillaHandsItem(Item)");
            require(hasField(core, "isRenderingPlayer", "Z", Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC),
                    "FirstPersonModelCore.isRenderingPlayer");
            ClassNode partBase = read(fpm, "dev/tr7zw/firstperson/versionless/mixinbase/ModelPartBase.class");
            require(hasMethod(partBase, "setHidden", "()V", Opcodes.ACC_PUBLIC), "ModelPartBase.setHidden()");
            require(hasMethod(partBase, "showAgain", "()V", Opcodes.ACC_PUBLIC), "ModelPartBase.showAgain()");
            require(hasMethod(partBase, "isHidden", "()Z", Opcodes.ACC_PUBLIC), "ModelPartBase.isHidden()");
            ClassNode modelPartMixin = read(fpm, "dev/tr7zw/firstperson/mixins/ModelPartMixin.class");
            require(modelPartMixin.interfaces.contains("dev/tr7zw/firstperson/versionless/mixinbase/ModelPartBase"),
                    "ModelPartMixin must give body model parts the hide/show API");
            ClassNode api = read(fpm, "dev/tr7zw/firstperson/api/FirstPersonAPI.class");
            require(hasMethod(api, "registerPlayerHandler", "(Ljava/lang/Object;)V",
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC),
                    "FirstPersonAPI.registerPlayerHandler(Object)");
            ClassNode activation = read(fpm, "dev/tr7zw/firstperson/api/ActivationHandler.class");
            require(hasMethod(activation, "preventFirstperson", "()Z", Opcodes.ACC_PUBLIC),
                    "ActivationHandler.preventFirstperson()");
            ClassNode gun = read(tacz, "com/tacz/guns/api/item/IGun.class");
            require(hasMethod(gun, "getIGunOrNull", "(Lnet/minecraft/world/item/ItemStack;)Lcom/tacz/guns/api/item/IGun;",
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC),
                    "IGun.getIGunOrNull(ItemStack)");
        }
        System.out.println("First-person Model bridge API passed: FPM auto-vanilla-hands surface, body-arm hide API, body render flag and TaCZ IGun lookup present in installed jars (no Minecraft started).");
    }

    private static ClassNode read(ZipFile jar, String path) throws Exception {
        var entry = jar.getEntry(path);
        if (entry == null) {
            throw new AssertionError("Missing class in installed jar: " + path);
        }
        ClassNode node = new ClassNode();
        new ClassReader(jar.getInputStream(entry).readAllBytes()).accept(node, 0);
        return node;
    }

    private static boolean hasMethod(ClassNode node, String name, String descriptor, int access) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(descriptor) && (method.access & access) == access) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasField(ClassNode node, String name, String descriptor, int access) {
        for (FieldNode field : node.fields) {
            if (field.name.equals(name) && field.desc.equals(descriptor) && (field.access & access) == access) {
                return true;
            }
        }
        return false;
    }

    private static void require(boolean condition, String member) {
        if (!condition) {
            throw new AssertionError("Missing API member: " + member);
        }
    }
}
