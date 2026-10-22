// Apply after LevelRenderer returns, before the hand pass clears world depth.
function initializeCoreMod() {
    var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
    return { 'project_y_blowout_completed_world': {
        'target': {
            'type': 'METHOD',
            'class': 'net.minecraft.client.renderer.GameRenderer',
            'methodName': ASMAPI.mapMethod('m_109089_'),
            'methodDesc': '(FJLcom/mojang/blaze3d/vertex/PoseStack;)V'
        },
        'transformer': gradeCompletedWorld
    } };
}

function gradeCompletedWorld(method) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var bridge = 'com/example/examplemod/client/BlowoutSkyHandler';
    for (var check = method.instructions.getFirst(); check !== null; check = check.getNext()) {
        if (check.getOpcode() === O.INVOKESTATIC && check.owner === bridge
                && check.name === 'renderCompletedWorld') return method;
    }
    for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if (insn.getOpcode() !== O.INVOKEVIRTUAL
                || insn.owner !== 'net/minecraft/client/renderer/LevelRenderer'
                || insn.desc !== '(Lcom/mojang/blaze3d/vertex/PoseStack;FJZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;)V') continue;
        var code = new InsnList();
        code.add(new VarInsnNode(O.FLOAD, 1));
        code.add(new MethodInsnNode(O.INVOKESTATIC, bridge, 'renderCompletedWorld', '(F)V', false));
        method.instructions.insert(insn, code);
    }
    method.maxStack = Math.max(method.maxStack, 1);
    return method;
}
