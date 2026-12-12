// Oculus 1.8.0 owns the lifetime of DH framebuffers, but DH owns their depth
// attachment. Keep them out of the main-depth refresh while preserving cleanup.
function initializeCoreMod() {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var FieldInsnNode = Java.type('org.objectweb.asm.tree.FieldInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var FieldNode = Java.type('org.objectweb.asm.tree.FieldNode');
    var MethodNode = Java.type('org.objectweb.asm.tree.MethodNode');

    var framebuffer = 'net/irisshaders/iris/gl/framebuffer/GlFramebuffer';
    var targets = 'net/irisshaders/iris/targets/RenderTargets';
    var dhOwned = 'projecty$usesDhDepth';
    var usesMainDepth = 'projecty$hasMainDepthAttachment';

    return {
        'project_y_oculus_dh_framebuffer': {
            'target': { 'type': 'CLASS', 'name': framebuffer.replace(/\//g, '.') },
            'transformer': function(node) {
                for (var m = 0; m < node.methods.size(); m++) {
                    var existing = node.methods.get(m);
                    if (existing.name === usesMainDepth && existing.desc === '()Z') return node;
                }

                node.fields.add(new FieldNode(O.ACC_PUBLIC | O.ACC_SYNTHETIC, dhOwned, 'Z', null, null));
                var method = new MethodNode(O.ACC_PUBLIC | O.ACC_SYNTHETIC, usesMainDepth, '()Z', null, null);
                method.instructions.add(new VarInsnNode(O.ALOAD, 0));
                method.instructions.add(new MethodInsnNode(O.INVOKEVIRTUAL, framebuffer, 'hasDepthAttachment', '()Z', false));
                method.instructions.add(new VarInsnNode(O.ALOAD, 0));
                method.instructions.add(new FieldInsnNode(O.GETFIELD, framebuffer, dhOwned, 'Z'));
                method.instructions.add(new InsnNode(O.ICONST_1));
                method.instructions.add(new InsnNode(O.IXOR));
                method.instructions.add(new InsnNode(O.IAND));
                method.instructions.add(new InsnNode(O.IRETURN));
                method.maxLocals = 1;
                method.maxStack = 3;
                node.methods.add(method);
                return node;
            }
        },
        'project_y_oculus_dh_render_targets': {
            'target': { 'type': 'CLASS', 'name': targets.replace(/\//g, '.') },
            'transformer': function(node) {
                var factory = null;
                var returns = [];
                var depthCheck = null;
                for (var m = 0; m < node.methods.size(); m++) {
                    var method = node.methods.get(m);
                    if (method.name === 'createDHFramebuffer'
                            && method.desc === '(Lcom/google/common/collect/ImmutableSet;[I)L' + framebuffer + ';') {
                        factory = method;
                        for (var i = method.instructions.getFirst(); i !== null; i = i.getNext()) {
                            if (i.getOpcode() === O.ARETURN) returns.push(i);
                        }
                    }
                    if (method.name === 'resizeIfNeeded') {
                        for (var i = method.instructions.getFirst(); i !== null; i = i.getNext()) {
                            if (!(i instanceof MethodInsnNode) || i.owner !== framebuffer || i.desc !== '()Z') continue;
                            if (i.name === usesMainDepth) return node;
                            if (i.name !== 'hasDepthAttachment') continue;
                            if (depthCheck !== null) throw new Error('Unexpected Oculus depth refresh path');
                            depthCheck = i;
                        }
                    }
                }
                if (returns.length !== 2 || depthCheck === null) throw new Error('Oculus DH depth hooks not found');

                for (var r = 0; r < returns.length; r++) {
                    var mark = new InsnList();
                    mark.add(new InsnNode(O.DUP));
                    mark.add(new InsnNode(O.ICONST_1));
                    mark.add(new FieldInsnNode(O.PUTFIELD, framebuffer, dhOwned, 'Z'));
                    factory.instructions.insertBefore(returns[r], mark);
                }
                factory.maxStack = Math.max(factory.maxStack, 3);
                depthCheck.name = usesMainDepth;
                return node;
            }
        }
    };
}
