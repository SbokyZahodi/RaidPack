// DH 3.3.3 reads only a BlockState before creating its persistent LOD data.
// Substitute each frame's actual camo here, while its chunk/NBT is available.
function initializeCoreMod() {
    return { 'project_y_dh_framed_material': {
        'target': { 'type': 'CLASS', 'name': 'com.seibel.distanthorizons.common.wrappers.chunk.ChunkWrapper_forge' },
        'transformer': framedLodMaterial
    } };
}

function framedLodMaterial(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var FieldInsnNode = Java.type('org.objectweb.asm.tree.FieldInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var chunk = 'net/minecraft/world/level/chunk/ChunkAccess';
    var state = 'Lnet/minecraft/world/level/block/state/BlockState;';
    var wrapper = 'Lcom/seibel/distanthorizons/core/wrapperInterfaces/block/IBlockStateWrapper;';
    var mutable = 'Lcom/seibel/distanthorizons/core/wrapperInterfaces/misc/IMutableBlockPosWrapper;';
    var bridge = 'com/example/examplemod/compat/distanthorizons/FramedLodMaterial';
    var covered = 0;
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.name !== 'getBlockState' || (method.desc !== '(III)' + wrapper
                && method.desc !== '(III' + mutable + wrapper + ')' + wrapper)) continue;
        var already = false;
        for (var check = method.instructions.getFirst(); check !== null; check = check.getNext()) {
            if (check.getOpcode() === O.INVOKESTATIC && check.owner === bridge && check.name === 'resolve') already = true;
        }
        if (already) { covered++; continue; }
        var calls = 0;
        for (var i = method.instructions.getFirst(); i !== null; i = i.getNext()) {
            if (i.getOpcode() !== O.INVOKEVIRTUAL || i.owner !== chunk
                    || (i.name !== 'getBlockState' && i.name !== 'm_8055_')
                    || i.desc !== '(Lnet/minecraft/core/BlockPos;)' + state) continue;
            var code = new InsnList();
            code.add(new VarInsnNode(O.ALOAD, 0));
            code.add(new FieldInsnNode(O.GETFIELD, node.name, 'chunk', 'L' + chunk + ';'));
            code.add(new VarInsnNode(O.ILOAD, 1));
            code.add(new VarInsnNode(O.ILOAD, 2));
            code.add(new VarInsnNode(O.ILOAD, 3));
            code.add(new MethodInsnNode(O.INVOKESTATIC, bridge, 'resolve',
                    '(' + state + 'L' + chunk + ';III)' + state, false));
            method.instructions.insert(i, code);
            method.maxStack = Math.max(method.maxStack, 5);
            calls++;
        }
        if (calls !== 1) throw new Error('Unexpected DH chunk input: ' + method.name + method.desc);
        covered++;
    }
    if (covered !== 2) throw new Error('Expected both DH 3.3.3 block-state input methods');
    return node;
}
