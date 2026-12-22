// Suppresses vanilla's red damage/death overlay (LivingEntityRenderer#getOverlayCoords)
// for players and TaCZ NPCs while leaving all other living entities untouched.
function initializeCoreMod() {
    return {
        'project_y_no_hurt_flash': {
            'target': { 'type': 'CLASS', 'name': 'net.minecraft.client.renderer.entity.LivingEntityRenderer' },
            'transformer': function(node) {
                var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
                var mapped = ASMAPI.mapMethod('m_115338_');
                return skipPlayerAndNpcHurtOverlay(node, mapped);
            }
        }
    };
}

function skipPlayerAndNpcHurtOverlay(node, targetName) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var Integer = Java.type('java.lang.Integer');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var TypeInsnNode = Java.type('org.objectweb.asm.tree.TypeInsnNode');
    var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var LdcInsnNode = Java.type('org.objectweb.asm.tree.LdcInsnNode');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');

    var desc = '(Lnet/minecraft/world/entity/LivingEntity;F)I';
    var playerType = 'net/minecraft/world/entity/player/Player';
    var npcClassName = 'mod.cdv.tnpc.entity.AutoGunOperator';
    var noOverlay = Integer.valueOf(655360); // OverlayTexture.pack(0, OverlayTexture.WHITE_OVERLAY_V)

    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if ((method.name !== targetName && method.name !== 'getOverlayCoords') || method.desc !== desc) {
            continue;
        }
        // Idempotence guard
        for (var scan = method.instructions.getFirst(); scan !== null; scan = scan.getNext()) {
            if (scan.getOpcode() === O.LDC && scan.cst === npcClassName) {
                return node;
            }
        }
        var returnNoOverlay = new LabelNode();
        var continueLabel = new LabelNode();
        var guard = new InsnList();

        // Static method: local 0 is LivingEntity entity, local 1 is float whiteOverlayProgress.
        // if (entity instanceof Player) return OverlayTexture.NO_OVERLAY;
        guard.add(new VarInsnNode(O.ALOAD, 0));
        guard.add(new TypeInsnNode(O.INSTANCEOF, playerType));
        guard.add(new JumpInsnNode(O.IFNE, returnNoOverlay));

        // if ("mod.cdv.tnpc.entity.AutoGunOperator".equals(entity.getClass().getName())) return OverlayTexture.NO_OVERLAY;
        guard.add(new LdcInsnNode(npcClassName));
        guard.add(new VarInsnNode(O.ALOAD, 0));
        guard.add(new MethodInsnNode(O.INVOKEVIRTUAL, 'java/lang/Object', 'getClass', '()Ljava/lang/Class;', false));
        guard.add(new MethodInsnNode(O.INVOKEVIRTUAL, 'java/lang/Class', 'getName', '()Ljava/lang/String;', false));
        guard.add(new MethodInsnNode(O.INVOKEVIRTUAL, 'java/lang/String', 'equals', '(Ljava/lang/Object;)Z', false));
        guard.add(new JumpInsnNode(O.IFEQ, continueLabel));

        guard.add(returnNoOverlay);
        guard.add(new LdcInsnNode(noOverlay));
        guard.add(new InsnNode(O.IRETURN));

        guard.add(continueLabel);
        method.instructions.insert(guard);
        method.maxStack = Math.max(method.maxStack, 2);
        return node;
    }
    throw new Error('Project Y: LivingEntityRenderer#getOverlayCoords (' + targetName + ') not found');
}
