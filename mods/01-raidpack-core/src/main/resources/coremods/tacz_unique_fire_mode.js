function initializeCoreMod() {
    return {
        'project_y_tacz_unique_fire_mode': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.item.ModernKineticGunItem' },
            'transformer': function(node) {
                var Opcodes = Java.type('org.objectweb.asm.Opcodes');
                var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
                var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
                var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
                var count = 0;
                var targetDesc = '(Lnet/minecraft/world/item/ItemStack;Lcom/tacz/guns/resource/index/CommonGunIndex;)Lcom/tacz/guns/api/item/gun/FireMode;';
                for (var i = 0; i < node.methods.size(); i++) {
                    var method = node.methods.get(i);
                    if (method.desc !== targetDesc) continue;
                    for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
                        if (!(insn instanceof MethodInsnNode)) continue;
                        if (insn.owner !== 'com/tacz/guns/resource/pojo/data/gun/GunData'
                                || insn.name !== 'getFireModeSet'
                                || insn.desc !== '()Ljava/util/List;') continue;
                        var next = insn.getNext();
                        var next2 = next !== null ? next.getNext() : null;
                        if (next2 instanceof MethodInsnNode
                                && next2.owner === 'com/raidpack/compat/tacz/UniqueWeapons'
                                && next2.name === 'fireModes') {
                            count++;
                            continue;
                        }
                        var hook = new InsnList();
                        hook.add(new VarInsnNode(Opcodes.ALOAD, 1));
                        hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                            'com/raidpack/compat/tacz/UniqueWeapons', 'fireModes',
                            '(Ljava/util/List;Lnet/minecraft/world/item/ItemStack;)Ljava/util/List;', false));
                        method.instructions.insert(insn, hook);
                        method.maxStack = Math.max(method.maxStack, 3);
                        count++;
                    }
                }
                if (count !== 1) {
                    throw new Error('Project Y: expected one TaCZ fireSelect getFireModeSet call, got ' + count);
                }
                return node;
            }
        }
    };
}
