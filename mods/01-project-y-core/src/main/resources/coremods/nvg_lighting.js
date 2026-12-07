function initializeCoreMod() {
    var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
    return {
        'project_y_nvg_strength': {
            'target': {
                'type': 'METHOD',
                'class': 'net.minecraft.client.renderer.GameRenderer',
                'methodName': ASMAPI.mapMethod('m_109108_'),
                'methodDesc': '(Lnet/minecraft/world/entity/LivingEntity;F)F'
            },
            'transformer': filterNightVision
        },
        'project_y_nvg_lightmap': {
            'target': {
                'type': 'METHOD',
                'class': 'net.minecraft.client.renderer.LightTexture',
                'methodName': ASMAPI.mapMethod('m_109881_'),
                'methodDesc': '(F)V'
            },
            'transformer': refreshLightmap
        }
    };
}

function filterNightVision(method) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if (insn.getOpcode() !== O.FRETURN) continue;
        var code = new InsnList();
        code.add(new VarInsnNode(O.ALOAD, 0));
        code.add(new MethodInsnNode(O.INVOKESTATIC, 'com/example/examplemod/client/ProjectYNvgClient',
                'filterNightVision', '(FLnet/minecraft/world/entity/LivingEntity;)F', false));
        method.instructions.insertBefore(insn, code);
    }
    method.maxStack = Math.max(method.maxStack, 2);
    return method;
}

function refreshLightmap(method) {
    var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var dirtyField = ASMAPI.mapField('f_109873_');
    for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if (insn.getOpcode() !== O.GETFIELD || insn.name !== dirtyField || insn.desc !== 'Z') continue;
        // OR the existing dirty flag with the NVG transition before the update guard.
        var code = new InsnList();
        code.add(new MethodInsnNode(O.INVOKESTATIC, 'com/example/examplemod/client/ProjectYNvgClient',
                'lightmapNeedsRefresh', '()Z', false));
        code.add(new InsnNode(O.IOR));
        method.instructions.insert(insn, code);
        method.maxStack = Math.max(method.maxStack, 2);
        return method;
    }
    throw new Error('Project Y: cannot locate lightmap dirty flag');
}
