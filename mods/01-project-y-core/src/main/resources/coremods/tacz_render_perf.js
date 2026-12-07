// Reduces TaCZ per-frame CPU/GPU overhead without altering gun animations, optics or shadows:
// 1. BedrockPart.translateAndRotateAndScale: skip zero/identity ops and Quaternionf allocations.
// 2. RenderDistance.inRenderHighPolyModelDistance: use TaCZ LOD models during Oculus shadow pass.
// 3. BedrockAttachmentModel.renderOcularAndDivision: skip 0-radius stencil circle & clipped reticle when not aiming.
// 4. BedrockAttachmentModel.renderTempPart: batch non-first-person passes without mid-model endBatch flushes.
function initializeCoreMod() {
    return {
        'project_y_tacz_bone_transforms': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.model.bedrock.BedrockPart' },
            'transformer': optimizeBoneTransforms
        },
        'project_y_tacz_shadow_lod': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.util.RenderDistance' },
            'transformer': optimizeShadowLod
        },
        'project_y_tacz_scope_culling': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.model.BedrockAttachmentModel' },
            'transformer': optimizeScopeModel
        }
    };
}

function optimizeBoneTransforms(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var FieldInsnNode = Java.type('org.objectweb.asm.tree.FieldInsnNode');
    var bridge = 'com/example/examplemod/compat/tacz/TaczRenderPerf';
    var desc = '(Lcom/mojang/blaze3d/vertex/PoseStack;)V';
    var target = null;
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.name === 'translateAndRotateAndScale' && method.desc === desc) {
            target = method;
            break;
        }
    }
    if (target === null) return node;
    var hasQuat = false;
    for (var insn = target.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if (insn instanceof MethodInsnNode && insn.owner === bridge && insn.name === 'transformPart') return node;
        if (insn instanceof FieldInsnNode && insn.owner === node.name && insn.name === 'additionalQuaternion') hasQuat = true;
    }
    if (!hasQuat) return node;

    var replacement = new InsnList();
    replacement.add(new VarInsnNode(O.ALOAD, 0));
    replacement.add(new VarInsnNode(O.ALOAD, 1));
    replacement.add(new MethodInsnNode(O.INVOKESTATIC, bridge, 'transformPart',
        '(Lcom/tacz/guns/client/model/bedrock/BedrockPart;Lcom/mojang/blaze3d/vertex/PoseStack;)V', false));
    replacement.add(new InsnNode(O.RETURN));
    target.instructions = replacement;
    target.tryCatchBlocks.clear();
    target.localVariables = null;
    target.maxStack = 2;
    target.maxLocals = 2;
    print('[Project Y] Optimized TaCZ bone transforms: ' + node.name);
    return node;
}

function optimizeShadowLod(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
    var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
    var FrameNode = Java.type('org.objectweb.asm.tree.FrameNode');
    var bridge = 'com/example/examplemod/compat/tacz/TaczRenderPerf';
    var target = null;
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.name === 'inRenderHighPolyModelDistance'
                && method.desc === '(Lcom/mojang/blaze3d/vertex/PoseStack;)Z') {
            target = method;
            break;
        }
    }
    if (target === null) return node;
    var guiJump = null;
    for (var insn = target.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if (insn instanceof MethodInsnNode && insn.owner === bridge && insn.name === 'isShadowPass') return node;
        if (insn instanceof MethodInsnNode && insn.owner === node.name && insn.name === 'isGuiRender'
                && insn.desc === '()Z' && insn.getNext() instanceof JumpInsnNode
                && insn.getNext().getOpcode() === O.IFEQ) {
            guiJump = insn.getNext();
        }
    }
    if (guiJump === null) return node;

    var anchor = guiJump.label.getNext();
    while (anchor !== null && (anchor instanceof FrameNode || anchor.getOpcode() === -1)) {
        anchor = anchor.getNext();
    }
    if (anchor === null) return node;

    var continueLabel = new LabelNode();
    var patch = new InsnList();
    patch.add(new MethodInsnNode(O.INVOKESTATIC, bridge, 'isShadowPass', '()Z', false));
    patch.add(new JumpInsnNode(O.IFEQ, continueLabel));
    patch.add(new InsnNode(O.ICONST_0));
    patch.add(new InsnNode(O.IRETURN));
    patch.add(continueLabel);
    patch.add(new FrameNode(O.F_SAME, 0, null, 0, null));
    target.instructions.insertBefore(anchor, patch);
    target.maxStack = Math.max(target.maxStack, 1);
    print('[Project Y] Enabled TaCZ LOD models during Oculus shadow pass: ' + node.name);
    return node;
}

function optimizeScopeModel(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
    var IincInsnNode = Java.type('org.objectweb.asm.tree.IincInsnNode');
    var IntInsnNode = Java.type('org.objectweb.asm.tree.IntInsnNode');
    var oculusCompat = 'com/tacz/guns/compat/oculus/OculusCompat';

    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.name === 'renderOcularAndDivision'
                && method.desc === '(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;IIZ)V') {
            patchOcularAndDivision(method, O, InsnList, InsnNode, VarInsnNode, JumpInsnNode, IincInsnNode, IntInsnNode);
        } else if (method.name === 'renderTempPart'
                && method.desc === '(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/client/renderer/RenderType;IILjava/util/List;)V') {
            patchRenderTempPart(method, O, InsnList, VarInsnNode, MethodInsnNode, JumpInsnNode, oculusCompat);
        }
    }
    return node;
}

function nextReal(insn) {
    var cur = insn !== null ? insn.getNext() : null;
    while (cur !== null && cur.getOpcode() === -1) cur = cur.getNext();
    return cur;
}

function patchOcularAndDivision(method, O, InsnList, InsnNode, VarInsnNode, JumpInsnNode, IincInsnNode, IntInsnNode) {
    // Idempotence: already patched if FLOAD 8; FCONST_0; FCMPL exists.
    for (var scan = method.instructions.getFirst(); scan !== null; scan = scan.getNext()) {
        if (scan instanceof VarInsnNode && scan.getOpcode() === O.FLOAD && scan['var'] === 8
                && scan.getNext() !== null && scan.getNext().getOpcode() === O.FCONST_0
                && scan.getNext().getNext() !== null && scan.getNext().getNext().getOpcode() === O.FCMPL) {
            return;
        }
    }

    // Find Loop 1 start (FSTORE 8 -> [labels/frames] -> ICONST_0 -> ISTORE 10 -> loopStart -> ILOAD 10 ... IF_ICMPGE exitLabel)
    var loop1Store = null;
    var loop1ExitLabel = null;
    for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if (insn instanceof VarInsnNode && insn.getOpcode() === O.FSTORE && insn['var'] === 8) {
            var n1 = nextReal(insn);
            var n2 = nextReal(n1);
            if (n1 !== null && n1.getOpcode() === O.ICONST_0
                    && n2 instanceof VarInsnNode && n2.getOpcode() === O.ISTORE && n2['var'] === 10) {
                loop1Store = n2;
                for (var c = n2.getNext(); c !== null; c = c.getNext()) {
                    if (c instanceof JumpInsnNode && c.getOpcode() === O.IF_ICMPGE) {
                        loop1ExitLabel = c.label;
                        break;
                    }
                }
                break;
            }
        }
    }
    if (loop1Store === null || loop1ExitLabel === null) return;

    // Find Loop 2's clipped division block:
    // ILOAD 10; ICONST_1; IADD; ICONST_M1; IXOR; SIPUSH 255; IAND; ISTORE 11 ... IINC 10, 1
    var divAnchor = null;
    var divContinueLabel = null;
    for (var cur = loop1ExitLabel; cur !== null; cur = cur.getNext()) {
        if (cur instanceof VarInsnNode && cur.getOpcode() === O.ILOAD && cur['var'] === 10) {
            var k1 = nextReal(cur);
            var k2 = nextReal(k1);
            var k3 = nextReal(k2);
            var k4 = nextReal(k3);
            if (k1 !== null && k1.getOpcode() === O.ICONST_1
                    && k2 !== null && k2.getOpcode() === O.IADD
                    && k3 !== null && k3.getOpcode() === O.ICONST_M1
                    && k4 !== null && k4.getOpcode() === O.IXOR) {
                var prevLabel = null;
                for (var fwd = cur; fwd !== null; fwd = fwd.getNext()) {
                    if (fwd.getType() === 8) prevLabel = fwd; // AbstractInsnNode.LABEL == 8
                    if (fwd instanceof IincInsnNode && fwd['var'] === 10 && fwd.incr === 1) {
                        divAnchor = cur;
                        divContinueLabel = prevLabel;
                        break;
                    }
                }
                if (divAnchor !== null) break;
            }
        }
    }
    if (divAnchor === null || divContinueLabel === null) return;

    var skipFan = new InsnList();
    skipFan.add(new VarInsnNode(O.FLOAD, 8));
    skipFan.add(new InsnNode(O.FCONST_0));
    skipFan.add(new InsnNode(O.FCMPL));
    skipFan.add(new JumpInsnNode(O.IFLE, loop1ExitLabel));
    method.instructions.insert(loop1Store, skipFan);

    var skipDiv = new InsnList();
    skipDiv.add(new VarInsnNode(O.FLOAD, 8));
    skipDiv.add(new InsnNode(O.FCONST_0));
    skipDiv.add(new InsnNode(O.FCMPL));
    skipDiv.add(new JumpInsnNode(O.IFLE, divContinueLabel));
    method.instructions.insertBefore(divAnchor, skipDiv);

    method.maxStack = Math.max(method.maxStack, 6);
    print('[Project Y] Skipped 0-radius scope reticle/stencil pass when not aiming');
}

function patchRenderTempPart(method, O, InsnList, VarInsnNode, MethodInsnNode, JumpInsnNode, oculusCompat) {
    var displayCtx = 'net/minecraft/world/item/ItemDisplayContext';
    var firstPersonMethod = 'm_269069_';
    for (var scan = method.instructions.getFirst(); scan !== null; scan = scan.getNext()) {
        if (scan instanceof MethodInsnNode && scan.owner === displayCtx && scan.name === firstPersonMethod) return;
    }
    var endBatchCall = null;
    var afterLabel = null;
    for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if (insn instanceof MethodInsnNode && insn.owner === oculusCompat && insn.name === 'endBatch') {
            var next = insn.getNext();
            if (next instanceof JumpInsnNode && next.getOpcode() === O.IFNE) {
                endBatchCall = insn;
                afterLabel = next.label;
                break;
            }
        }
    }
    if (endBatchCall === null || afterLabel === null) return;
    var loadBuf = endBatchCall.getPrevious();
    if (!(loadBuf instanceof VarInsnNode) || loadBuf.getOpcode() !== O.ALOAD) return;

    var guard = new InsnList();
    guard.add(new VarInsnNode(O.ALOAD, 2));
    guard.add(new MethodInsnNode(O.INVOKEVIRTUAL, displayCtx, firstPersonMethod, '()Z', false));
    guard.add(new JumpInsnNode(O.IFEQ, afterLabel));
    method.instructions.insertBefore(loadBuf, guard);
    method.maxStack = Math.max(method.maxStack, 3);
    print('[Project Y] Batched non-first-person attachment temp parts');
}
