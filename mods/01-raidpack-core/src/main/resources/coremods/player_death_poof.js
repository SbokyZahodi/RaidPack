// Suppresses vanilla's white POOF smoke cloud (LivingEntity#makePoofParticles)
// when a Player dies so the first-person death choreography stays clean.
function initializeCoreMod() {
    return {
        'project_y_player_death_poof': {
            'target': { 'type': 'CLASS', 'name': 'net.minecraft.world.entity.LivingEntity' },
            'transformer': function(node) {
                var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
                var mapped = ASMAPI.mapMethod('m_147246_');
                return skipPlayerPoof(node, mapped);
            }
        }
    };
}

function skipPlayerPoof(node, targetName) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var TypeInsnNode = Java.type('org.objectweb.asm.tree.TypeInsnNode');
    var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
    var playerType = 'net/minecraft/world/entity/player/Player';

    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if ((method.name !== targetName && method.name !== 'makePoofParticles') || method.desc !== '()V') {
            continue;
        }
        // Idempotence guard
        var first = method.instructions.getFirst();
        for (var scan = first; scan !== null; scan = scan.getNext()) {
            if (scan.getOpcode() === O.INSTANCEOF && scan.desc === playerType) {
                return node;
            }
        }
        var continueLabel = new LabelNode();
        var guard = new InsnList();
        guard.add(new VarInsnNode(O.ALOAD, 0));
        guard.add(new TypeInsnNode(O.INSTANCEOF, playerType));
        guard.add(new JumpInsnNode(O.IFEQ, continueLabel));
        guard.add(new InsnNode(O.RETURN));
        guard.add(continueLabel);
        method.instructions.insert(guard);
        method.maxStack = Math.max(method.maxStack, 2);
        return node;
    }
    throw new Error('Project Y: LivingEntity#makePoofParticles (' + targetName + ') not found');
}
