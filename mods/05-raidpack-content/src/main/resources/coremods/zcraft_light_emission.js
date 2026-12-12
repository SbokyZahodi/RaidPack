// Give ZCraft Decorations light fixtures real Forge light emission.
// No ZCraft classes are linked from Project Y; the target is optional.
function initializeCoreMod() {
    return {
        'project_y_zcraft_light_emission': {
            'target': { 'type': 'CLASS', 'name': 'com.zcraft.decorations.block.ModelBasedFacingBlock' },
            'transformer': zcraftLightHooks
        }
    };
}

function zcraftLightHooks(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var MethodNode = Java.type('org.objectweb.asm.tree.MethodNode');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var state = 'Lnet/minecraft/world/level/block/state/BlockState;';
    var lightDesc = '(' + state + 'Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)I';

    for (var i = 0; i < node.methods.size(); i++) {
        var method = node.methods.get(i);
        if (method.name === 'getLightEmission' && method.desc === lightDesc) {
            return node;
        }
    }

    var lightMethod = new MethodNode(O.ACC_PUBLIC, 'getLightEmission', lightDesc, null, null);
    lightMethod.instructions.add(new VarInsnNode(O.ALOAD, 1));
    lightMethod.instructions.add(new VarInsnNode(O.ALOAD, 2));
    lightMethod.instructions.add(new VarInsnNode(O.ALOAD, 3));
    lightMethod.instructions.add(new MethodInsnNode(O.INVOKESTATIC,
        'com/raidpack/compat/zcraft/ZcraftLight', 'lightEmission', lightDesc, false));
    lightMethod.instructions.add(new InsnNode(O.IRETURN));
    lightMethod.maxStack = 3;
    lightMethod.maxLocals = 4;
    node.methods.add(lightMethod);
    return node;
}
