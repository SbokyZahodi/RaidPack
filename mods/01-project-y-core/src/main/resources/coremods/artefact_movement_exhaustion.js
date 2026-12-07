function initializeCoreMod() {
    var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
    return {
        'project_y_artefact_movement_exhaustion': {
            'target': { 'type': 'CLASS', 'name': 'net.minecraft.world.entity.player.Player' },
            'transformer': function (node) {
                return bridgeArtefactMovementExhaustion(node, ASMAPI.mapMethod('m_36378_'),
                    ASMAPI.mapMethod('m_6135_'), ASMAPI.mapMethod('m_36399_'));
            }
        }
    };
}

function bridgeArtefactMovementExhaustion(node, movement, jump, exhaustion) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        var travel = (method.name === movement || method.name === 'checkMovementStatistics')
            && method.desc === '(DDD)V';
        var jumping = (method.name === jump || method.name === 'jumpFromGround')
            && method.desc === '()V';
        if (!travel && !jumping) continue;
        var instruction = method.instructions.getFirst();
        while (instruction !== null) {
            var next = instruction.getNext();
            if (instruction instanceof Call && instruction.owner === node.name
                    && instruction.desc === '(F)V'
                    && (instruction.name === exhaustion || instruction.name === 'causeFoodExhaustion')) {
                method.instructions.set(instruction, new Call(O.INVOKESTATIC,
                    'com/example/examplemod/inventory/ArtefactEquipment', 'addMovementExhaustion',
                    '(Lnet/minecraft/world/entity/player/Player;F)V', false));
            }
            instruction = next;
        }
    }
    return node;
}
