// TaCZ's render-thread cube compiler allocates one normal per face and one
// position per vertex. Keep its math/vertex calls intact, using per-cube scratch
// vectors. No shared static state and no change to Oculus's vertex format.
function initializeCoreMod() {
    return {
        'project_y_tacz_box_vectors': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.model.bedrock.BedrockCubeBox' },
            'transformer': optimizeCube
        },
        'project_y_tacz_face_vectors': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.model.bedrock.BedrockCubePerFace' },
            'transformer': optimizeCube
        }
    };
}

function optimizeCube(node) {
    var Opcodes = Java.type('org.objectweb.asm.Opcodes');
    var FieldNode = Java.type('org.objectweb.asm.tree.FieldNode');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var TypeInsnNode = Java.type('org.objectweb.asm.tree.TypeInsnNode');
    var FieldInsnNode = Java.type('org.objectweb.asm.tree.FieldInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var specs = [
        { owner: 'org/joml/Vector3f', name: 'projecty$normal', ctor: '(Lorg/joml/Vector3fc;)V', set: '(Lorg/joml/Vector3fc;)Lorg/joml/Vector3f;' },
        { owner: 'org/joml/Vector4f', name: 'projecty$position', ctor: '(FFFF)V', set: '(FFFF)Lorg/joml/Vector4f;' }
    ];
    for (var f = 0; f < node.fields.size(); f++) {
        if (node.fields.get(f).name === specs[0].name) return node;
    }
    var compile = null;
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.name === 'compile' && method.desc === '(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V') compile = method;
    }
    if (compile === null) return node;

    // Preflight both complete NEW/DUP/constructor patterns before changing
    // anything. Unknown TaCZ versions retain their original compiler.
    var matches = [];
    for (var s = 0; s < specs.length; s++) {
        var spec = specs[s];
        var allocation = null, constructor = null, countNew = 0, countCtor = 0;
        for (var insn = compile.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
            if (insn.getOpcode() === Opcodes.NEW && insn.desc === spec.owner) { allocation = insn; countNew++; }
            if (insn.getOpcode() === Opcodes.INVOKESPECIAL && insn.owner === spec.owner && insn.name === '<init>') {
                constructor = insn; countCtor++;
            }
        }
        if (countNew !== 1 || countCtor !== 1 || constructor.desc !== spec.ctor
                || allocation.getNext().getOpcode() !== Opcodes.DUP) return node;
        var reachable = false;
        for (var cursor = allocation.getNext(); cursor !== null; cursor = cursor.getNext()) {
            if (cursor === constructor) { reachable = true; break; }
            if (cursor.getOpcode() === Opcodes.NEW || cursor.getOpcode() === Opcodes.GOTO) break;
        }
        if (!reachable) return node;
        matches.push({ allocation: allocation, duplicate: allocation.getNext(), constructor: constructor });
    }
    for (var i = 0; i < specs.length; i++) {
        var vector = specs[i], match = matches[i];
        var descriptor = 'L' + vector.owner + ';';
        node.fields.add(new FieldNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC, vector.name, descriptor, null, null));
        for (var c = 0; c < node.methods.size(); c++) {
            var ctor = node.methods.get(c);
            if (ctor.name !== '<init>') continue;
            for (var ret = ctor.instructions.getFirst(); ret !== null; ret = ret.getNext()) {
                if (ret.getOpcode() !== Opcodes.RETURN) continue;
                var init = new InsnList();
                init.add(new VarInsnNode(Opcodes.ALOAD, 0));
                init.add(new TypeInsnNode(Opcodes.NEW, vector.owner));
                init.add(new InsnNode(Opcodes.DUP));
                init.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, vector.owner, '<init>', '()V', false));
                init.add(new FieldInsnNode(Opcodes.PUTFIELD, node.name, vector.name, descriptor));
                ctor.instructions.insertBefore(ret, init);
                ctor.maxStack = Math.max(ctor.maxStack, 3);
            }
        }
        var load = new InsnList();
        load.add(new VarInsnNode(Opcodes.ALOAD, 0));
        load.add(new FieldInsnNode(Opcodes.GETFIELD, node.name, vector.name, descriptor));
        compile.instructions.insertBefore(match.allocation, load);
        compile.instructions.remove(match.allocation);
        compile.instructions.remove(match.duplicate);
        compile.instructions.set(match.constructor, new MethodInsnNode(Opcodes.INVOKEVIRTUAL, vector.owner, 'set', vector.set, false));
    }
    print('[Project Y] Reusing TaCZ cube vectors: ' + node.name);
    return node;
}
