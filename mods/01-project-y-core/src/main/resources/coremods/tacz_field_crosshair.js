function initializeCoreMod() {
    var Opcodes = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
    var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
    var FrameNode = Java.type('org.objectweb.asm.tree.FrameNode');
    var bridge = 'com/example/examplemod/compat/tacz/TaczFieldHudCompat';

    function transform(node, name, desc, hookName, replace) {
        var count = 0;
        for (var i = 0; i < node.methods.size(); i++) {
            var method = node.methods.get(i);
            if (method.name !== name || method.desc !== desc) continue;
            count++;
            for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode && insn.owner === bridge && insn.name === hookName) {
                    return node;
                }
            }
            var hook = new InsnList();
            hook.add(new VarInsnNode(Opcodes.ALOAD, 0));
            hook.add(new VarInsnNode(Opcodes.ALOAD, 1));
            hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC, bridge, hookName, desc, false));
            if (replace) {
                // The caller still owns ADS, reload and animation visibility,
                // and hit markers stay in their separate native method.
                method.instructions.clear();
                method.tryCatchBlocks.clear();
                if (method.localVariables !== null) method.localVariables.clear();
                hook.add(new InsnNode(Opcodes.RETURN));
            }
            method.instructions.insert(hook);
            method.maxStack = Math.max(method.maxStack, 2);
        }
        if (count !== 1) throw new Error('Project Y: expected one TaCZ ' + name + ', got ' + count);
        return node;
    }

    function guardLaser(node) {
        var desc = '(Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;'
            + 'Lnet/minecraft/world/item/ItemDisplayContext;Ljava/util/List;)V';
        for (var i = 0; i < node.methods.size(); i++) {
            var method = node.methods.get(i);
            if (method.name !== 'renderLaserBeam' || method.desc !== desc) continue;
            for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode && insn.owner === bridge && insn.name === 'hideLaser') {
                    return node;
                }
            }
            var draw = new LabelNode();
            var hook = new InsnList();
            hook.add(new VarInsnNode(Opcodes.ALOAD, 2));
            hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC, bridge, 'hideLaser',
                '(Lnet/minecraft/world/item/ItemDisplayContext;)Z', false));
            hook.add(new JumpInsnNode(Opcodes.IFEQ, draw));
            hook.add(new InsnNode(Opcodes.RETURN));
            hook.add(draw);
            hook.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
            method.instructions.insert(hook);
            method.maxStack = Math.max(method.maxStack, 1);
            return node;
        }
        throw new Error('Project Y: expected TaCZ BeamRenderer.renderLaserBeam');
    }

    return {
        'project_y_tacz_capture_barrel': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.renderer.item.GunItemRendererWrapper' },
            'transformer': function(node) {
                return transform(node, 'cacheMuzzlePosition',
                    '(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/tacz/guns/client/model/BedrockGunModel;)V',
                    'capture', false);
            }
        },
        'project_y_tacz_draw_field_crosshair': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.event.RenderCrosshairEvent' },
            'transformer': function(node) {
                return transform(node, 'renderCrosshair',
                    '(Lnet/minecraft/client/gui/GuiGraphics;Lcom/mojang/blaze3d/platform/Window;)V',
                    'renderCrosshair', true);
            }
        },
        'project_y_tacz_guard_laser': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.model.functional.BeamRenderer' },
            'transformer': guardLaser
        }
    };
}
