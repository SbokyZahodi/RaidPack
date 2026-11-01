function initializeCoreMod() {
    return {
        'project_y_tacz_player_hit_zones': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.entity.EntityKineticBullet' },
            'transformer': function(node) {
                var Opcodes = Java.type('org.objectweb.asm.Opcodes');
                var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
                var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
                var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
                var count = 0;
                for (var i = 0; i < node.methods.size(); i++) {
                    var method = node.methods.get(i);
                    if (method.name !== 'onHitEntity' || method.desc !== '(Lcom/tacz/guns/util/TacHitResult;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)V') continue;
                    var present = false;
                    for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
                        if (insn instanceof MethodInsnNode && insn.owner === 'com/example/examplemod/compat/tacz/TaczPlayerHitZones' && insn.name === 'capture') present = true;
                    }
                    if (present) { count++; continue; }
                    var hook = new InsnList();
                    hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    hook.add(new VarInsnNode(Opcodes.ALOAD, 1));
                    hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                        'com/example/examplemod/compat/tacz/TaczPlayerHitZones', 'capture',
                        '(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/EntityHitResult;)V', false));
                    method.instructions.insert(hook);
                    method.maxStack = Math.max(method.maxStack, 2);
                    count++;
                }
                if (count !== 1) throw new Error('Project Y: expected one TaCZ hit contact method, got ' + count);
                return node;
            }
        }
    };
}
