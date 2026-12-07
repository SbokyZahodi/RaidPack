// Keep TaCZ's bone traversal, visibility, materials, animation and stencil
// ordering. Only the final cube loop may use complete verified vertex packets.
function initializeCoreMod() {
    return { 'project_y_tacz_part_packets': {
        'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.model.bedrock.BedrockPart' },
        'transformer': optimizePart
    } };
}

function optimizePart(node) {
    var Opcodes = Java.type('org.objectweb.asm.Opcodes');
    var FieldNode = Java.type('org.objectweb.asm.tree.FieldNode');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
    var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
    var FrameNode = Java.type('org.objectweb.asm.tree.FrameNode');
    var descriptor = '(Lcom/mojang/blaze3d/vertex/PoseStack$Pose;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V';
    var bridge = 'com/example/examplemod/compat/tacz/TaczPartMesh';
    var meshField = 'projecty$mesh';
    var compile = null;
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.name === 'compile' && method.desc === descriptor) compile = method;
    }
    if (compile === null) return node;
    var cubes = 0;
    for (var insn = compile.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if (insn.getOpcode() === Opcodes.INVOKESTATIC && insn.owner === bridge) return node;
        if (insn.getOpcode() === Opcodes.INVOKEINTERFACE && insn.owner === 'com/tacz/guns/client/model/bedrock/BedrockCube'
                && insn.name === 'compile' && insn.desc === descriptor) cubes++;
    }
    if (cubes !== 1) return node;
    var hasMeshField = false;
    for (var f = 0; f < node.fields.size(); f++) {
        if (node.fields.get(f).name === meshField) { hasMeshField = true; break; }
    }
    if (!hasMeshField) {
        node.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_TRANSIENT | Opcodes.ACC_SYNTHETIC,
                meshField, 'Ljava/lang/Object;', null, null));
    }
    var fallback = new LabelNode(), entry = new InsnList();
    entry.add(new VarInsnNode(Opcodes.ALOAD, 0));
    entry.add(new VarInsnNode(Opcodes.ALOAD, 1));
    entry.add(new VarInsnNode(Opcodes.ALOAD, 2));
    entry.add(new VarInsnNode(Opcodes.ILOAD, 3));
    entry.add(new VarInsnNode(Opcodes.ILOAD, 4));
    for (var i = 5; i <= 8; i++) entry.add(new VarInsnNode(Opcodes.FLOAD, i));
    entry.add(new MethodInsnNode(Opcodes.INVOKESTATIC, bridge, 'render',
            '(Lcom/tacz/guns/client/model/bedrock/BedrockPart;' + descriptor.substring(1, descriptor.length - 1) + 'Z', false));
    entry.add(new JumpInsnNode(Opcodes.IFEQ, fallback));
    entry.add(new InsnNode(Opcodes.RETURN));
    entry.add(fallback); entry.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
    compile.instructions.insert(entry);
    compile.maxStack = Math.max(compile.maxStack, 9);
    print('[Project Y] TaCZ bone vertex packets with consumer fallback: ' + node.name);
    return node;
}
