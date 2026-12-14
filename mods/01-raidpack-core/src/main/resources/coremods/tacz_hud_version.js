// Hides the Minecraft/TaCZ version string (e.g. "1.20.1-1.1.8-hotfix")
// rendered at the bottom of TaCZ's GunHudOverlay.
function initializeCoreMod() {
    return {
        'project_y_tacz_hide_hud_version': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.gui.overlay.GunHudOverlay' },
            'transformer': stripHudVersion
        }
    };
}

function stripHudVersion(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
    var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
    var FrameNode = Java.type('org.objectweb.asm.tree.FrameNode');

    var renderDesc = '(Lnet/minecraftforge/client/gui/overlay/ForgeGui;Lnet/minecraft/client/gui/GuiGraphics;FII)V';
    var renderMethod = null;
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.name === 'render' && method.desc === renderDesc) {
            renderMethod = method;
            break;
        }
    }
    if (renderMethod === null) {
        throw new Error('Project Y: TaCZ GunHudOverlay.render not found');
    }

    var startInsn = null;
    var sawModVersion = false;
    var sawDrawString = false;
    var endInsn = null;
    for (var insn = renderMethod.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if (startInsn === null) {
            if (insn instanceof MethodInsnNode
                    && insn.getOpcode() === O.INVOKESTATIC
                    && insn.owner === 'net/minecraft/SharedConstants'
                    && (insn.name === 'm_183709_' || insn.name === 'getCurrentVersion')
                    && insn.desc === '()Lnet/minecraft/WorldVersion;') {
                startInsn = insn;
            }
            continue;
        }
        if (insn instanceof JumpInsnNode || insn instanceof FrameNode) {
            throw new Error('Project Y: unexpected control flow in TaCZ GunHudOverlay version block');
        }
        if (insn instanceof MethodInsnNode
                && insn.owner === 'net/minecraftforge/forgespi/language/IModFileInfo'
                && insn.name === 'versionString'
                && insn.desc === '()Ljava/lang/String;') {
            sawModVersion = true;
        } else if (sawModVersion && !sawDrawString
                && insn instanceof MethodInsnNode
                && insn.owner === 'net/minecraft/client/gui/GuiGraphics'
                && (insn.name === 'm_280488_' || insn.name === 'drawString')
                && insn.desc === '(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)I') {
            sawDrawString = true;
        } else if (sawDrawString
                && insn instanceof MethodInsnNode
                && insn.owner === 'com/mojang/blaze3d/vertex/PoseStack'
                && (insn.name === 'm_85849_' || insn.name === 'popPose')
                && insn.desc === '()V') {
            endInsn = insn;
            break;
        }
    }

    if (startInsn === null) {
        for (var check = renderMethod.instructions.getFirst(); check !== null; check = check.getNext()) {
            if (check instanceof MethodInsnNode
                    && check.owner === 'net/minecraftforge/forgespi/language/IModFileInfo'
                    && check.name === 'versionString') {
                throw new Error('Project Y: TaCZ GunHudOverlay version block start not found');
            }
        }
        return node;
    }
    if (!sawModVersion || !sawDrawString || endInsn === null) {
        throw new Error('Project Y: TaCZ GunHudOverlay version block end not found');
    }

    // Keep local slots expected by subsequent stack map frames initialized to null.
    var stringSlots = [];
    var toRemove = [];
    for (var cur = startInsn; cur !== null; cur = cur.getNext()) {
        if (cur instanceof VarInsnNode && cur.getOpcode() === O.ASTORE) {
            if (stringSlots.indexOf(cur.var) < 0) {
                stringSlots.push(cur.var);
            }
        }
        if (!(cur instanceof LabelNode)) {
            toRemove.push(cur);
        }
        if (cur === endInsn) break;
    }

    var initNulls = new InsnList();
    for (var s = 0; s < stringSlots.length; s++) {
        initNulls.add(new InsnNode(O.ACONST_NULL));
        initNulls.add(new VarInsnNode(O.ASTORE, stringSlots[s]));
    }
    renderMethod.instructions.insertBefore(startInsn, initNulls);

    for (var r = 0; r < toRemove.length; r++) {
        renderMethod.instructions.remove(toRemove[r]);
    }
    return node;
}
