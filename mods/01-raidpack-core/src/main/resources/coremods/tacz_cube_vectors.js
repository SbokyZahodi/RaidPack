// TaCZ's render-thread cube compiler allocates one normal per face and one
// position per vertex. Reuse per-cube scratch vectors and compact the exact
// EMPTY_VERTEX face placeholders once at construction. Real faces keep their
// math, ordering and Oculus vertex format; no per-frame filtering is needed.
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
    compactEmptyFaces(node);
    print('[Project Y] Reusing TaCZ cube vectors: ' + node.name);
    return node;
}

function compactEmptyFaces(node) {
    if (node.name !== 'com/tacz/guns/client/model/bedrock/BedrockCubePerFace') return;
    var Opcodes = Java.type('org.objectweb.asm.Opcodes');
    var MethodNode = Java.type('org.objectweb.asm.tree.MethodNode');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var FieldInsnNode = Java.type('org.objectweb.asm.tree.FieldInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var TypeInsnNode = Java.type('org.objectweb.asm.tree.TypeInsnNode');
    var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
    var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
    var IincInsnNode = Java.type('org.objectweb.asm.tree.IincInsnNode');
    var FrameNode = Java.type('org.objectweb.asm.tree.FrameNode');
    var polygon = 'com/tacz/guns/client/model/bedrock/BedrockPolygon';
    var faces = '[L' + polygon + ';';
    var vertices = '[Lcom/tacz/guns/client/model/bedrock/BedrockVertex;';
    var helperName = 'projecty$visibleFaces';
    var helperDesc = '(' + faces + vertices + ')' + faces;

    // Only the known identity sentinel is safe to remove. Do not infer absent
    // faces from positions, normals, UV area, transparency or cube dimensions:
    // real flat scope/stencil geometry must retain its original semantics.
    var hasFaces = false, hasEmpty = false, sentinelUse = 0, constructors = [];
    for (var f = 0; f < node.fields.size(); f++) {
        var field = node.fields.get(f);
        if (field.name === 'polygons' && field.desc === faces && (field.access & Opcodes.ACC_STATIC) === 0) hasFaces = true;
        if (field.name === 'EMPTY_VERTEX' && field.desc === vertices
                && (field.access & (Opcodes.ACC_STATIC | Opcodes.ACC_FINAL)) === (Opcodes.ACC_STATIC | Opcodes.ACC_FINAL)) hasEmpty = true;
    }
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.name === helperName) return;
        if (method.name === 'getTexturedQuad') {
            for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
                if (insn.getOpcode() === Opcodes.GETSTATIC && insn.owner === node.name
                        && insn.name === 'EMPTY_VERTEX' && insn.desc === vertices) sentinelUse++;
            }
        }
        if (method.name !== '<init>') continue;
        var writes = 0, returns = 0;
        for (var cursor = method.instructions.getFirst(); cursor !== null; cursor = cursor.getNext()) {
            if (cursor.getOpcode() === Opcodes.PUTFIELD && cursor.owner === node.name
                    && cursor.name === 'polygons' && cursor.desc === faces) writes++;
            if (cursor.getOpcode() === Opcodes.RETURN) returns++;
        }
        if (writes !== 1 || returns !== 1) return;
        constructors.push(method);
    }
    if (!hasFaces || !hasEmpty || sentinelUse !== 1 || constructors.length === 0) return;

    // private static Polygon[] visibleFaces(Polygon[] input, Vertex[] empty):
    // stable in-place compaction, then one shortened copy only if necessary.
    // Polygon retains its input vertex-array identity in TaCZ 1.1.8.
    var helper = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
            helperName, helperDesc, null, null);
    var out = helper.instructions;
    var loop = new LabelNode(), next = new LabelNode(), finish = new LabelNode(), copy = new LabelNode();
    out.add(new InsnNode(Opcodes.ICONST_0)); out.add(new VarInsnNode(Opcodes.ISTORE, 2));
    out.add(new InsnNode(Opcodes.ICONST_0)); out.add(new VarInsnNode(Opcodes.ISTORE, 3));
    out.add(loop);
    out.add(new FrameNode(Opcodes.F_APPEND, 2, Java.to([Opcodes.INTEGER, Opcodes.INTEGER], 'java.lang.Object[]'), 0, null));
    out.add(new VarInsnNode(Opcodes.ILOAD, 3)); out.add(new VarInsnNode(Opcodes.ALOAD, 0));
    out.add(new InsnNode(Opcodes.ARRAYLENGTH)); out.add(new JumpInsnNode(Opcodes.IF_ICMPGE, finish));
    out.add(new VarInsnNode(Opcodes.ALOAD, 0)); out.add(new VarInsnNode(Opcodes.ILOAD, 3));
    out.add(new InsnNode(Opcodes.AALOAD)); out.add(new FieldInsnNode(Opcodes.GETFIELD, polygon, 'vertices', vertices));
    out.add(new VarInsnNode(Opcodes.ALOAD, 1)); out.add(new JumpInsnNode(Opcodes.IF_ACMPEQ, next));
    out.add(new VarInsnNode(Opcodes.ALOAD, 0)); out.add(new VarInsnNode(Opcodes.ILOAD, 2));
    out.add(new IincInsnNode(2, 1));
    out.add(new VarInsnNode(Opcodes.ALOAD, 0)); out.add(new VarInsnNode(Opcodes.ILOAD, 3));
    out.add(new InsnNode(Opcodes.AALOAD)); out.add(new InsnNode(Opcodes.AASTORE));
    out.add(next); out.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
    out.add(new IincInsnNode(3, 1)); out.add(new JumpInsnNode(Opcodes.GOTO, loop));
    out.add(finish); out.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
    out.add(new VarInsnNode(Opcodes.ILOAD, 2)); out.add(new VarInsnNode(Opcodes.ALOAD, 0));
    out.add(new InsnNode(Opcodes.ARRAYLENGTH)); out.add(new JumpInsnNode(Opcodes.IF_ICMPNE, copy));
    out.add(new VarInsnNode(Opcodes.ALOAD, 0)); out.add(new InsnNode(Opcodes.ARETURN));
    out.add(copy); out.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
    out.add(new VarInsnNode(Opcodes.ALOAD, 0)); out.add(new VarInsnNode(Opcodes.ILOAD, 2));
    out.add(new MethodInsnNode(Opcodes.INVOKESTATIC, 'java/util/Arrays', 'copyOf',
            '([Ljava/lang/Object;I)[Ljava/lang/Object;', false));
    out.add(new TypeInsnNode(Opcodes.CHECKCAST, faces)); out.add(new InsnNode(Opcodes.ARETURN));
    helper.maxLocals = 4; helper.maxStack = 4;
    node.methods.add(helper);
    for (var c = 0; c < constructors.length; c++) {
        var ctor = constructors[c];
        for (var ret = ctor.instructions.getFirst(); ret !== null; ret = ret.getNext()) {
            if (ret.getOpcode() !== Opcodes.RETURN) continue;
            var init = new InsnList();
            init.add(new VarInsnNode(Opcodes.ALOAD, 0));
            init.add(new VarInsnNode(Opcodes.ALOAD, 0));
            init.add(new FieldInsnNode(Opcodes.GETFIELD, node.name, 'polygons', faces));
            init.add(new FieldInsnNode(Opcodes.GETSTATIC, node.name, 'EMPTY_VERTEX', vertices));
            init.add(new MethodInsnNode(Opcodes.INVOKESTATIC, node.name, helperName, helperDesc, false));
            init.add(new FieldInsnNode(Opcodes.PUTFIELD, node.name, 'polygons', faces));
            ctor.instructions.insertBefore(ret, init);
            ctor.maxStack = Math.max(ctor.maxStack, 3);
        }
    }
    print('[Project Y] Compacting TaCZ empty faces at model load: ' + node.name);
}
