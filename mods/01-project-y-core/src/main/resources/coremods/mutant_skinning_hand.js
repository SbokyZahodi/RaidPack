// Substitute the held presentation only. Both inventory stacks remain server-owned and unchanged.
function initializeCoreMod() {
    return { 'project_y_mutant_skinning_hand': {
        'target': { 'type': 'CLASS', 'name': 'net.minecraft.client.renderer.entity.layers.ItemInHandLayer' },
        'transformer': skinningHeldPresentation
    } };
}

function skinningHeldPresentation(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
    var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
    var desc = '(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V';
    var bridge = 'com/example/examplemod/ai/corpse/client/SkinningRenderer';
    for (var i = 0; i < node.methods.size(); i++) {
        var method = node.methods.get(i);
        if (method.desc !== desc) continue;
        for (var check = method.instructions.getFirst(); check !== null; check = check.getNext()) {
            if (check.getOpcode() === O.INVOKESTATIC && check.owner === bridge) return node;
        }
        var code = new InsnList();
        var normal = new LabelNode();
        code.add(new VarInsnNode(O.ALOAD, 0));
        code.add(new VarInsnNode(O.ALOAD, 1));
        code.add(new VarInsnNode(O.ALOAD, 2));
        code.add(new VarInsnNode(O.ILOAD, 3));
        code.add(new VarInsnNode(O.ALOAD, 4));
        code.add(new MethodInsnNode(O.INVOKESTATIC, bridge, 'renderBody',
            '(Lnet/minecraft/client/renderer/entity/layers/ItemInHandLayer;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;)Z', false));
        code.add(new JumpInsnNode(O.IFEQ, normal));
        code.add(new InsnNode(O.RETURN));
        code.add(normal);
        method.instructions.insert(code);
        method.maxStack = Math.max(method.maxStack, 5);
    }
    return node;
}
