function initializeCoreMod() {
    var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
    return {
        'project_y_backpack_access': {
            'target': { 'type': 'CLASS', 'name': 'net.minecraft.world.entity.player.Inventory' },
            'transformer': function (node) {
                return bridgeVanillaBackpack(node, ASMAPI.mapMethod('m_36040_'), ASMAPI.mapMethod('m_150076_'));
            }
        }
    };
}

function bridgeVanillaBackpack(node, addName, returnName) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var Frame = Java.type('org.objectweb.asm.tree.FrameNode');
    var Insn = Java.type('org.objectweb.asm.tree.InsnNode');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var Jump = Java.type('org.objectweb.asm.tree.JumpInsnNode');
    var Label = Java.type('org.objectweb.asm.tree.LabelNode');
    var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var inventory = 'L' + node.name + ';';
    var stack = 'Lnet/minecraft/world/item/ItemStack;';
    var hook = 'com/example/examplemod/inventory/VanillaBackpackAccess';
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        var add = (method.name === addName || method.name === 'add' || method.name === 'm_36040_')
            && method.desc === '(I' + stack + ')Z';
        var returning = (method.name === returnName || method.name === 'placeItemBackInInventory'
            || method.name === 'm_150076_') && method.desc === '(' + stack + 'Z)V';
        if (add || returning) {
            var before = new InsnList();
            var original = new Label();
            if (add) {
                before.add(new Var(O.ILOAD, 1));
                before.add(new Insn(O.ICONST_M1));
                before.add(new Jump(O.IF_ICMPNE, original));
            }
            before.add(new Var(O.ALOAD, 0));
            before.add(new Call(O.INVOKESTATIC, hook, 'usesBackpack', '(' + inventory + ')Z', false));
            before.add(new Jump(O.IFEQ, original));
            before.add(new Var(O.ALOAD, 0));
            before.add(new Var(O.ALOAD, add ? 2 : 1));
            if (returning) before.add(new Var(O.ILOAD, 2));
            before.add(new Call(O.INVOKESTATIC, hook, add ? 'add' : 'returnItem',
                '(' + inventory + stack + (add ? ')Z' : 'Z)V'), false));
            before.add(new Insn(add ? O.IRETURN : O.RETURN));
            before.add(original);
            before.add(new Frame(O.F_SAME, 0, null, 0, null));
            method.instructions.insert(before);
        } else if (method.desc === '(Ljava/util/function/Predicate;ILnet/minecraft/world/Container;)I') {
            // The first clear/count is on this Inventory; the next is crafting input.
            for (var i = method.instructions.getFirst(); i !== null; i = i.getNext()) {
                if (i instanceof Call && i.owner === 'net/minecraft/world/ContainerHelper'
                        && i.desc === '(Lnet/minecraft/world/Container;Ljava/util/function/Predicate;IZ)I') {
                    method.instructions.set(i, new Call(O.INVOKESTATIC, hook, 'clearOrCount',
                        '(' + inventory + 'Ljava/util/function/Predicate;IZ)I', false));
                    break;
                }
            }
        }
    }
    return node;
}
