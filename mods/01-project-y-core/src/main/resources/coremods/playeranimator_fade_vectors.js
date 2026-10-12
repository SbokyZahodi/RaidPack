// Fuse Vec3f.scale(alpha).add(previous.scale(1-alpha)) into one result.
// Preserve the exact float operations and all fade/animation control flow.
function initializeCoreMod() {
    return { 'project_y_playeranimator_fade_vectors': {
        'target': { 'type': 'CLASS', 'name': 'dev.kosmx.playerAnim.api.layered.modifier.AbstractFadeModifier' },
        'transformer': optimizeFade
    } };
}

function optimizeFade(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var TypeInsnNode = Java.type('org.objectweb.asm.tree.TypeInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var vec = 'dev/kosmx/playerAnim/core/util/Vec3f';
    var desc = '(Ljava/lang/String;Ldev/kosmx/playerAnim/api/TransformType;FL' + vec + ';)L' + vec + ';';
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.name !== 'get3DTransform' || method.desc !== desc) continue;
        var code = [];
        for (var i = method.instructions.getFirst(); i !== null; i = i.getNext()) if (i.getOpcode() >= 0) code.push(i);
        if (code.length < 10) return node;
        var tail = code.slice(code.length - 10);
        var expected = [O.ALOAD, O.FLOAD, O.INVOKEVIRTUAL, O.ALOAD, O.FCONST_1,
            O.FLOAD, O.FSUB, O.INVOKEVIRTUAL, O.INVOKEVIRTUAL, O.ARETURN];
        for (var j = 0; j < expected.length; j++) if (tail[j].getOpcode() !== expected[j]) return node;
        if (tail[0]['var'] !== 5 || tail[1]['var'] !== 6 || tail[3]['var'] !== 7 || tail[5]['var'] !== 6) return node;
        for (var s = 0; s < 2; s++) {
            var scale = tail[s === 0 ? 2 : 7];
            if (scale.owner !== vec || scale.name !== 'scale' || scale.desc !== '(F)L' + vec + ';') return node;
        }
        if (tail[8].owner !== vec || tail[8].name !== 'add' || tail[8].desc !== '(L' + vec + ';)L' + vec + ';') return node;
        // Reject intervening labels/frames: an unfamiliar version keeps its own implementation.
        for (var k = 0; k < tail.length - 1; k++) if (tail[k].getNext() !== tail[k + 1]) return node;
        var fused = new InsnList();
        fused.add(new TypeInsnNode(O.NEW, vec)); fused.add(new InsnNode(O.DUP));
        var getters = ['getX', 'getY', 'getZ'];
        for (var axis = 0; axis < 3; axis++) {
            for (var operand = 0; operand < 2; operand++) {
                fused.add(new VarInsnNode(O.ALOAD, operand === 0 ? 5 : 7));
                fused.add(new MethodInsnNode(O.INVOKEVIRTUAL, vec, getters[axis], '()Ljava/lang/Number;', false));
                fused.add(new TypeInsnNode(O.CHECKCAST, 'java/lang/Float'));
                fused.add(new MethodInsnNode(O.INVOKEVIRTUAL, 'java/lang/Float', 'floatValue', '()F', false));
                if (operand === 1) fused.add(new InsnNode(O.FCONST_1));
                fused.add(new VarInsnNode(O.FLOAD, 6));
                if (operand === 1) fused.add(new InsnNode(O.FSUB));
                fused.add(new InsnNode(O.FMUL));
            }
            fused.add(new InsnNode(O.FADD));
        }
        fused.add(new MethodInsnNode(O.INVOKESPECIAL, vec, '<init>', '(FFF)V', false));
        fused.add(new InsnNode(O.ARETURN));
        method.instructions.insertBefore(tail[0], fused);
        for (var r = 0; r < tail.length; r++) method.instructions.remove(tail[r]);
        method.maxStack = Math.max(method.maxStack, 9);
        return node;
    }
    return node;
}
