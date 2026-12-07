// Routes TaCZ 3rd-person, shadow-pass, ground and standalone attachment renders through
// OculusGunBuffers' dedicated immediate buffer when Oculus shaders are active. Without this,
// BedrockModel and BedrockAttachmentModel call Minecraft.renderBuffers().bufferSource().endBatch()
// per attachment, flushing the entire FullyBufferedMultiBufferSource every frame.
function initializeCoreMod() {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var Type = Java.type('org.objectweb.asm.Type');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
    var FrameNode = Java.type('org.objectweb.asm.tree.FrameNode');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var TryCatchBlockNode = Java.type('org.objectweb.asm.tree.TryCatchBlockNode');
    var bridge = 'com/example/examplemod/compat/tacz/OculusGunBuffers';

    function frameType(type) {
        var sort = type.getSort();
        if (sort === Type.BOOLEAN || sort === Type.CHAR || sort === Type.BYTE
                || sort === Type.SHORT || sort === Type.INT) return O.INTEGER;
        if (sort === Type.FLOAT) return O.FLOAT;
        if (sort === Type.LONG) return O.LONG;
        if (sort === Type.DOUBLE) return O.DOUBLE;
        return type.getInternalName();
    }

    function wrapWithItemScope(node, methodName, methodDesc) {
        var matched = 0;
        for (var i = 0; i < node.methods.size(); i++) {
            var method = node.methods.get(i);
            if (method.name !== methodName || method.desc !== methodDesc) continue;
            matched++;
            for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode && insn.owner === bridge && insn.name === 'enterItemScope') {
                    return node;
                }
            }

            var returnInsns = [];
            for (var scan = method.instructions.getFirst(); scan !== null; scan = scan.getNext()) {
                if (scan.getOpcode() === O.RETURN) returnInsns.push(scan);
            }
            if (returnInsns.length === 0) {
                throw new Error('Project Y: expected void return in ' + node.name + '.' + methodName);
            }
            for (var r = 0; r < returnInsns.length; r++) {
                method.instructions.insertBefore(returnInsns[r],
                    new MethodInsnNode(O.INVOKESTATIC, bridge, 'exitItemScope', '()V', false));
            }

            var tryStart = new LabelNode();
            var tryEnd = new LabelNode();
            var catchStart = new LabelNode();

            var entry = new InsnList();
            entry.add(new MethodInsnNode(O.INVOKESTATIC, bridge, 'enterItemScope', '()V', false));
            entry.add(tryStart);
            method.instructions.insert(entry);

            var argTypes = Type.getArgumentTypes(method.desc);
            var locals = [node.name];
            for (var a = 0; a < argTypes.length; a++) locals.push(frameType(argTypes[a]));

            var handler = new InsnList();
            handler.add(tryEnd);
            handler.add(catchStart);
            handler.add(new FrameNode(O.F_FULL, locals.length, locals, 1, ['java/lang/Throwable']));
            handler.add(new MethodInsnNode(O.INVOKESTATIC, bridge, 'exitItemScope', '()V', false));
            handler.add(new InsnNode(O.ATHROW));
            method.instructions.add(handler);

            method.tryCatchBlocks.add(new TryCatchBlockNode(tryStart, tryEnd, catchStart, null));
            method.maxStack = Math.max(method.maxStack, 1);
        }
        if (matched !== 1) {
            throw new Error('Project Y: expected one ' + node.name + '.' + methodName + methodDesc + ', got ' + matched);
        }
        return node;
    }

    return {
        'project_y_tacz_gun_model_buffers': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.model.BedrockGunModel' },
            'transformer': function(node) {
                return wrapWithItemScope(node, 'render',
                    '(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemStack;'
                    + 'Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;II)V');
            }
        },
        'project_y_tacz_attachment_item_buffers': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.renderer.item.AttachmentItemRenderer' },
            'transformer': function(node) {
                return wrapWithItemScope(node, 'm_108829_',
                    '(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;'
                    + 'Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V');
            }
        }
    };
}
