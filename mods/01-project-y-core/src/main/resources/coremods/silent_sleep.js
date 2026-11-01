// Vanilla sleep must stay quiet: advancement popups and chat fanfare break the
// survival atmosphere. Progress itself is untouched - it is still granted, synced
// and visible on the advancement screen; only the noise is removed.
function initializeCoreMod() {
    return {
        'project_y_silent_advancement_toast': {
            'target': { 'type': 'CLASS', 'name': 'net.minecraft.client.multiplayer.ClientAdvancements' },
            'transformer': silenceAdvancementToasts
        },
        'project_y_silent_sleep_spawn_message': {
            'target': { 'type': 'CLASS', 'name': 'net.minecraft.server.level.ServerPlayer' },
            'transformer': silenceSleepSpawnMessage
        }
    };
}

// ClientAdvancements.update drops "this.minecraft.getToasts().addToast(new
// AdvancementToast(advancement));" - the eight straight-line instructions between
// the shouldShowToast branch and its merge goto. Names are not matched: vanilla
// methods are SRG-renamed in production, so only owners and descriptors are used.
function silenceAdvancementToasts(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
    var FrameNode = Java.type('org.objectweb.asm.tree.FrameNode');
    var LineNumberNode = Java.type('org.objectweb.asm.tree.LineNumberNode');
    var toastDesc = '(Lnet/minecraft/client/gui/components/toasts/Toast;)V';
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        var toast = method.instructions.getFirst();
        while (toast !== null) {
            var next = toast.getNext();
            if (toast.getOpcode() === O.INVOKEVIRTUAL
                    && toast.owner === 'net/minecraft/client/gui/components/toasts/ToastComponent'
                    && toast.desc === toastDesc) {
                var block = [toast];
                var cursor = toast.getPrevious();
                while (cursor !== null && !isBlockEdge(cursor)) {
                    if (!(cursor instanceof LineNumberNode)) block.unshift(cursor);
                    cursor = cursor.getPrevious();
                }
                if (cursor === null || block.length !== 8)
                    throw new Error('Project Y: unexpected advancement toast sequence');
                for (var b = 0; b < block.length; b++) method.instructions.remove(block[b]);
            }
            toast = next;
        }
    }
    return node;
}

// A jump target or stack map ends straight-line code; line numbers are inert.
function isBlockEdge(insn) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    if (insn instanceof Java.type('org.objectweb.asm.tree.LabelNode')
            || insn instanceof Java.type('org.objectweb.asm.tree.FrameNode')) return true;
    var op = insn.getOpcode();
    if (op === -1) return false;
    return (op >= O.IFEQ && op <= O.IF_ACMPNE) || op === O.GOTO || op === O.JSR || op === O.RET
            || op === O.TABLESWITCH || op === O.LOOKUPSWITCH || op === O.ATHROW
            || (op >= O.IRETURN && op <= O.RETURN);
}

// startSleepInBed calls setRespawnPosition(..., forced=false, sendMessage=true);
// the second boolean becomes false so waking up never prints the respawn chat.
// ServerPlayer contains exactly one setRespawnPosition call, matched by its
// descriptor alone, and ICONST_0 before ICONST_1 pins the argument pair.
function silenceSleepSpawnMessage(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var respawnDesc = '(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/core/BlockPos;FZZ)V';
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        var call = method.instructions.getFirst();
        while (call !== null) {
            var next = call.getNext();
            if (call.getOpcode() === O.INVOKEVIRTUAL && call.owner === node.name
                    && call.desc === respawnDesc) {
                var send = previousReal(call.getPrevious());
                if (send.getOpcode() === O.ICONST_1) {
                    var forced = previousReal(send.getPrevious());
                    if (forced === null || forced.getOpcode() !== O.ICONST_0)
                        throw new Error('Project Y: unexpected sleep respawn point call');
                    method.instructions.insertBefore(send, new InsnNode(O.ICONST_0));
                    method.instructions.remove(send);
                }
                // ICONST_0 already in place: the patch ran before (idempotence).
            }
            call = next;
        }
    }
    return node;
}

function previousReal(insn) {
    var LineNumberNode = Java.type('org.objectweb.asm.tree.LineNumberNode');
    while (insn !== null && insn instanceof LineNumberNode) insn = insn.getPrevious();
    return insn;
}
