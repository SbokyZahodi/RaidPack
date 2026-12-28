// Adjust ZCraft ceiling fixture shapes when mounted beneath raised ceilings (such as top slabs).
// No ZCraft classes are linked from Project Y; the target is optional.
function initializeCoreMod() {
    return {
        'project_y_zcraft_ceiling_mount': {
            'target': { 'type': 'CLASS', 'name': 'com.zcraft.decorations.block.ModelBasedFacingBlock' },
            'transformer': zcraftCeilingMountHooks
        }
    };
}

function zcraftCeilingMountHooks(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');

    var bridge = 'com/raidpack/compat/zcraft/ZcraftCeilingMount';
    var shape = 'Lnet/minecraft/world/phys/shapes/VoxelShape;';
    var state = 'Lnet/minecraft/world/level/block/state/BlockState;';
    var getter = 'Lnet/minecraft/world/level/BlockGetter;';
    var pos = 'Lnet/minecraft/core/BlockPos;';
    var ctx = 'Lnet/minecraft/world/phys/shapes/CollisionContext;';

    var desc4 = '(' + state + getter + pos + ctx + ')' + shape;
    var desc3 = '(' + state + getter + pos + ')' + shape;
    var adjustDesc = '(' + shape + state + getter + pos + ')' + shape;

    var targets = {
        'm_5940_': desc4, // getShape
        'm_5939_': desc4, // getCollisionShape
        'm_5909_': desc4, // getVisualShape
        'm_6079_': desc3, // getOcclusionShape
        'm_7947_': desc3  // getBlockSupportShape
    };

    for (var i = 0; i < node.methods.size(); i++) {
        var method = node.methods.get(i);
        var expectedDesc = targets[method.name];
        if (!expectedDesc || method.desc !== expectedDesc) {
            continue;
        }
        var alreadyPatched = false;
        for (var scan = method.instructions.getFirst(); scan !== null; scan = scan.getNext()) {
            if (scan.getOpcode() === O.INVOKESTATIC
                    && scan.owner === bridge
                    && scan.name === 'adjustShape'
                    && scan.desc === adjustDesc) {
                alreadyPatched = true;
                break;
            }
        }
        if (alreadyPatched) {
            continue;
        }
        var returns = [];
        for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
            if (insn.getOpcode() === O.ARETURN) {
                returns.push(insn);
            }
        }
        for (var r = 0; r < returns.length; r++) {
            var ret = returns[r];
            method.instructions.insertBefore(ret, new VarInsnNode(O.ALOAD, 1));
            method.instructions.insertBefore(ret, new VarInsnNode(O.ALOAD, 2));
            method.instructions.insertBefore(ret, new VarInsnNode(O.ALOAD, 3));
            method.instructions.insertBefore(ret, new MethodInsnNode(
                O.INVOKESTATIC, bridge, 'adjustShape', adjustDesc, false));
        }
        if (method.maxStack < 4) {
            method.maxStack = 4;
        }
    }
    return node;
}
