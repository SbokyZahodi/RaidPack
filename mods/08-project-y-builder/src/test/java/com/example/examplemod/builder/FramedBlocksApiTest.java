package com.example.examplemod.builder;

import org.objectweb.asm.*;
import java.util.*;
import java.util.zip.ZipFile;

/** Inspects installed bytecode without loading Forge, Minecraft or mod classes. */
public final class FramedBlocksApiTest {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) { System.out.println("FramedBlocks optional jar absent; API check skipped"); return; }
        try (var zip = new ZipFile(args[0])) {
            checkMethods(zip, "xfacthd/framedblocks/api/block/FramedBlockEntity", Set.of(
                    "setCamo(Lxfacthd/framedblocks/api/camo/CamoContainer;Z)V",
                    "getCamo()Lxfacthd/framedblocks/api/camo/CamoContainer;"));
            checkMethods(zip, "xfacthd/framedblocks/common/data/camo/BlockCamoContainer$Factory", Set.of(
                    "<init>()V", "fromItem(Lnet/minecraft/world/item/ItemStack;)Lxfacthd/framedblocks/api/camo/CamoContainer;"));
            checkMethods(zip, "xfacthd/framedblocks/api/camo/CamoContainer", Set.of("getState()Lnet/minecraft/world/level/block/state/BlockState;"));
            Set<String> fields = new HashSet<>();
            read(zip, "xfacthd/framedblocks/api/block/FramedProperties").accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                    if ((access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC)) == (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC)) fields.add(name);
                    return null;
                }
            }, ClassReader.SKIP_CODE);
            check(fields.containsAll(Set.of("SOLID","GLOWING","PROPAGATES_SKYLIGHT")), "Derived properties missing");
            for (String shape : List.of("framed_cube","framed_slope","framed_corner_slope","framed_half_slope","framed_slab","framed_panel","framed_prism","framed_corner_pillar"))
                check(zip.getEntry("assets/framedblocks/blockstates/" + shape + ".json") != null, "Missing shape " + shape);
        }
        System.out.println("Installed FramedBlocks: shape assets, camo API and derived-property fields passed");
    }
    private static ClassReader read(ZipFile zip, String name) throws Exception {
        var entry = zip.getEntry(name + ".class"); check(entry != null, "Missing API class " + name);
        try (var stream = zip.getInputStream(entry)) { return new ClassReader(stream); }
    }
    private static void checkMethods(ZipFile zip, String name, Set<String> required) throws Exception {
        Set<String> found = new HashSet<>();
        read(zip, name).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int access, String method, String descriptor, String signature, String[] exceptions) {
                if ((access & Opcodes.ACC_PUBLIC) != 0) found.add(method + descriptor);
                return null;
            }
        }, ClassReader.SKIP_CODE);
        check(found.containsAll(required), "Incompatible API: " + name + " missing " + required.stream().filter(m -> !found.contains(m)).toList());
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
