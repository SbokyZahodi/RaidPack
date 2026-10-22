// Let FPM hide its body arms/items while Project Y renders an item-use scene.
// Dynamic hands must also be disabled, otherwise looking down restores the duplicate arms.
function initializeCoreMod() {
    return { 'project_y_firstperson_item_use': {
        'target': { 'type': 'CLASS', 'name': 'dev.tr7zw.firstperson.LogicHandler' },
        'transformer': useSceneHands
    } };
}

function useSceneHands(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var bridge = 'com/example/examplemod/compat/firstperson/FirstPersonItemUseBridge';
    var desc = '(Lnet/minecraft/world/entity/LivingEntity;)Z';
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.desc !== desc || (method.name !== 'showVanillaHands'
                && method.name !== 'hideArmsAndItems' && method.name !== 'dynamicHandsEnabled')) continue;
        var patched = false;
        for (var check = method.instructions.getFirst(); check !== null; check = check.getNext()) {
            if (check.getOpcode() === O.INVOKESTATIC && check.owner === bridge
                    && check.name === 'ownsHands') patched = true;
        }
        if (patched) continue;
        for (var i = method.instructions.getFirst(); i !== null; i = i.getNext()) {
            if (i.getOpcode() !== O.IRETURN) continue;
            var code = new InsnList();
            code.add(new VarInsnNode(O.ALOAD, 1));
            code.add(new MethodInsnNode(O.INVOKESTATIC, bridge, 'ownsHands', desc, false));
            if (method.name === 'dynamicHandsEnabled') {
                code.add(new InsnNode(O.ICONST_1));
                code.add(new InsnNode(O.IXOR));
                code.add(new InsnNode(O.IAND));
            } else {
                code.add(new InsnNode(O.IOR));
            }
            method.instructions.insertBefore(i, code);
        }
        method.maxStack = Math.max(method.maxStack, 3);
    }
    return node;
}
