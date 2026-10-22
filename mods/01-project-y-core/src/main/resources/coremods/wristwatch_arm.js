// RenderArmEvent precedes skin setupAnim, so an attachment drawn there misses the final idle/animation pose.
function initializeCoreMod() {
    var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
    return { 'project_y_wristwatch_arm': {
        'target': {
            'type': 'METHOD',
            'class': 'net.minecraft.client.renderer.entity.player.PlayerRenderer',
            'methodName': ASMAPI.mapMethod('m_117813_'),
            'methodDesc': '(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;)V'
        },
        'transformer': attachWatchAfterArm
    } };
}

function attachWatchAfterArm(method) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var bridge = 'com/example/examplemod/client/watch/WristwatchRenderer';
    for (var check = method.instructions.getFirst(); check !== null; check = check.getNext()) {
        if (check.getOpcode() === O.INVOKESTATIC && check.owner === bridge
                && check.name === 'renderSkinArm') return method;
    }
    for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if ((insn.getOpcode() !== O.INVOKEVIRTUAL && insn.getOpcode() !== O.INVOKESPECIAL)
                || insn.owner !== 'net/minecraft/client/renderer/entity/player/PlayerRenderer'
                || insn.desc !== '(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/client/model/geom/ModelPart;Lnet/minecraft/client/model/geom/ModelPart;)V') continue;
        var code = new InsnList();
        code.add(new VarInsnNode(O.ALOAD, 0));
        code.add(new VarInsnNode(O.ALOAD, 1));
        code.add(new VarInsnNode(O.ALOAD, 2));
        code.add(new VarInsnNode(O.ILOAD, 3));
        code.add(new VarInsnNode(O.ALOAD, 4));
        code.add(new MethodInsnNode(O.INVOKESTATIC, bridge, 'renderSkinArm',
                '(Lnet/minecraft/client/renderer/entity/player/PlayerRenderer;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/player/AbstractClientPlayer;)V', false));
        // Place inside Forge's successful skin-render branch: a cancelled/replaced arm must not get a second watch.
        method.instructions.insert(insn, code);
    }
    method.maxStack = Math.max(method.maxStack, 5);
    return method;
}
