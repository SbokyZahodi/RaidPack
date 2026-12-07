// Memoize only the immutable KeyframeAnimationPlayer leaf results. Modifier
// stacks, fades and every original render pass remain under PlayerAnimator.
function initializeCoreMod() {
    return { 'project_y_npc_animation_samples': {
        'target': { 'type': 'CLASS', 'name': 'dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer$BodyPart' },
        'transformer': cacheNpcSamples
    } };
}

function cacheNpcSamples(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var FieldInsnNode = Java.type('org.objectweb.asm.tree.FieldInsnNode');
    var FieldNode = Java.type('org.objectweb.asm.tree.FieldNode');
    var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
    var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
    var FrameNode = Java.type('org.objectweb.asm.tree.FrameNode');
    var MethodNode = Java.type('org.objectweb.asm.tree.MethodNode');
    var LdcInsnNode = Java.type('org.objectweb.asm.tree.LdcInsnNode');
    var Type = Java.type('org.objectweb.asm.Type');
    var player = 'dev/kosmx/playerAnim/api/layered/KeyframeAnimationPlayer';
    var vec = 'dev/kosmx/playerAnim/core/util/Vec3f';
    var helper = 'com/example/examplemod/compat/render/NpcAnimationSamples';
    var sample = helper + '$Sample', context = 'com/example/examplemod/client/NpcRenderContext';
    var descriptor = '(L' + vec + ';)L' + vec + ';';
    if (node.name !== player + '$BodyPart') return node;
    var ownerField = false, methods = [], indexes = [];
    for (var f = 0; f < node.fields.size(); f++) {
        var field = node.fields.get(f);
        if (field.name.indexOf('projecty$sample') === 0) return node;
        if (field.name === 'this$0' && field.desc === 'L' + player + ';') ownerField = true;
    }
    if (!ownerField) return node;
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if ((method.name === 'getBodyOffset' || method.name === 'getBodyRotation') && method.desc === descriptor) {
            var axes = 0;
            for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
                var op = insn.getOpcode();
                if (op === O.PUTFIELD || op === O.PUTSTATIC || op === O.INVOKESTATIC
                        || op === O.INVOKEINTERFACE || op === O.INVOKEDYNAMIC) return node;
                if (op === O.INVOKEVIRTUAL || op === O.INVOKESPECIAL) {
                    var knownCall = (insn.owner === vec && (insn.name === '<init>' || insn.name === 'getX' || insn.name === 'getY' || insn.name === 'getZ'))
                            || (insn.owner === 'java/lang/Float' && insn.name === 'floatValue')
                            || ((insn.owner === player + '$Axis' || insn.owner === player + '$RotationAxis') && insn.name === 'getValueAtCurrentTick');
                    if (!knownCall) return node;
                }
                if (insn.getOpcode() === O.INVOKEVIRTUAL && insn.name === 'getValueAtCurrentTick'
                        && insn.desc === '(F)F' && (insn.owner === player + '$Axis' || insn.owner === player + '$RotationAxis')) axes++;
            }
            if (axes !== 3 || (method.access & O.ACC_STATIC) !== 0) return node;
            methods.push(method);
            indexes.push(m);
        }
    }
    if (methods.length !== 2) return node;
    // Build every method/field off-node. Forge retains its input after a script
    // error, so a rejected Java class must never leave renamed public methods.
    var prepared = [];
    for (var k = 0; k < methods.length; k++) {
        var original = methods[k], methodName = original.name, fieldName = 'projecty$sample$' + methodName;
        var field = new FieldNode(O.ACC_PRIVATE | O.ACC_SYNTHETIC, fieldName, 'L' + sample + ';', null, null);
        var target = new MethodNode(original.access, methodName, descriptor, null, null);
        var alias = new MethodNode(O.ACC_PRIVATE | O.ACC_SYNTHETIC, 'projecty$uncached$' + methodName, descriptor, null, null);
        original.accept(alias);
        var npc = new LabelNode(), miss = new LabelNode(), entry = target.instructions;
        entry.add(new MethodInsnNode(O.INVOKESTATIC, context, 'active', '()Z', false));
        entry.add(new JumpInsnNode(O.IFNE, npc));
        uncached(entry, alias.name);
        entry.add(new InsnNode(O.ARETURN));
        entry.add(npc); entry.add(new FrameNode(O.F_SAME, 0, null, 0, null));
        // Subclasses may redefine public state getters; retain their original calls.
        var exactPlayer = new LabelNode();
        owner(entry);
        entry.add(new MethodInsnNode(O.INVOKEVIRTUAL, 'java/lang/Object', 'getClass', '()Ljava/lang/Class;', false));
        entry.add(new LdcInsnNode(Type.getObjectType(player)));
        entry.add(new JumpInsnNode(O.IF_ACMPEQ, exactPlayer));
        uncached(entry, alias.name); entry.add(new InsnNode(O.ARETURN));
        entry.add(exactPlayer); entry.add(new FrameNode(O.F_SAME, 0, null, 0, null));
        sampleAndState(entry, fieldName);
        entry.add(new VarInsnNode(O.ALOAD, 1));
        entry.add(new MethodInsnNode(O.INVOKESTATIC, helper, 'find', '(L' + sample + ';IFZL' + vec + ';)L' + vec + ';', false));
        entry.add(new InsnNode(O.DUP));
        entry.add(new JumpInsnNode(O.IFNULL, miss));
        entry.add(new InsnNode(O.ARETURN));
        // Implicit conversion to the constructor's Object[] is supported by
        // Forge; Java.to(..., 'java.lang.Object[]') is blocked by its class filter.
        entry.add(miss); entry.add(new FrameNode(O.F_SAME1, 0, null, 1, [vec]));
        entry.add(new InsnNode(O.POP));
        uncached(entry, alias.name);
        entry.add(new VarInsnNode(O.ASTORE, 2));
        entry.add(new VarInsnNode(O.ALOAD, 0));
        sampleAndState(entry, fieldName);
        entry.add(new VarInsnNode(O.ALOAD, 1));
        entry.add(new VarInsnNode(O.ALOAD, 2));
        entry.add(new MethodInsnNode(O.INVOKESTATIC, helper, 'remember', '(L' + sample + ';IFZL' + vec + ';L' + vec + ';)L' + sample + ';', false));
        entry.add(new FieldInsnNode(O.PUTFIELD, node.name, fieldName, 'L' + sample + ';'));
        entry.add(new VarInsnNode(O.ALOAD, 2));
        entry.add(new InsnNode(O.ARETURN));
        target.maxLocals = 3; target.maxStack = 8;
        prepared.push({ index: indexes[k], field: field, alias: alias, target: target });
    }
    // Publish dependencies first. Even a failure here leaves every original
    // public accessor callable; replacing a method never removes its API name.
    for (var p = 0; p < prepared.length; p++) {
        node.fields.add(prepared[p].field);
        node.methods.add(prepared[p].alias);
    }
    for (var q = 0; q < prepared.length; q++) {
        node.methods.set(prepared[q].index, prepared[q].target);
    }
    return node;

    function sampleAndState(list, fieldName) {
        list.add(new VarInsnNode(O.ALOAD, 0));
        list.add(new FieldInsnNode(O.GETFIELD, node.name, fieldName, 'L' + sample + ';'));
        owner(list); list.add(new MethodInsnNode(O.INVOKEVIRTUAL, player, 'getTick', '()I', false));
        owner(list); list.add(new FieldInsnNode(O.GETFIELD, player, 'tickDelta', 'F'));
        owner(list); list.add(new MethodInsnNode(O.INVOKEVIRTUAL, player, 'isLoopStarted', '()Z', false));
    }
    function owner(list) {
        list.add(new VarInsnNode(O.ALOAD, 0));
        list.add(new FieldInsnNode(O.GETFIELD, node.name, 'this$0', 'L' + player + ';'));
    }
    function uncached(list, methodName) {
        list.add(new VarInsnNode(O.ALOAD, 0));
        list.add(new VarInsnNode(O.ALOAD, 1));
        list.add(new MethodInsnNode(O.INVOKESPECIAL, node.name, methodName, descriptor, false));
    }
}
