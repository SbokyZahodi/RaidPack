// TaCZ uses Inventory directly in the refit screen and its ammo counter.
// The held gun still uses the real hand; only carried supplies use this view.
function initializeCoreMod() {
    return {
        'project_y_refit_list': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.gui.GunRefitScreen' },
            'transformer': refitInventoryView
        },
        'project_y_refit_slot': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.gui.components.refit.InventoryAttachmentSlot' },
            'transformer': refitInventoryView
        },
        'project_y_ammo_counter': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.gui.overlay.GunHudOverlay' },
            'transformer': refitInventoryView
        },
        'project_y_smith_ingredients': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.gui.GunSmithTableScreen' },
            'transformer': smithInventoryView
        },
        'project_y_refit_install': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.network.message.ClientMessageRefitGun' },
            'transformer': function (node) { return replaceRefitWork(node, true); }
        },
        'project_y_refit_remove': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.network.message.ClientMessageUnloadAttachment' },
            'transformer': function (node) { return replaceRefitWork(node, false); }
        }
    };
}

function smithInventoryView(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var Field = Java.type('org.objectweb.asm.tree.FieldInsnNode');
    var inventory = 'net/minecraft/world/entity/player/Inventory';
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        for (var i = method.instructions.getFirst(); i !== null; i = i.getNext()) {
            if (!(i instanceof Field) || i.getOpcode() !== O.GETFIELD || i.owner !== inventory
                    || (i.name !== 'f_35974_' && i.name !== 'items')) continue;
            var next = i.getNext();
            if (!(next instanceof Call) || next.owner !== 'net/minecraft/core/NonNullList'
                    || next.name !== 'iterator' || next.desc !== '()Ljava/util/Iterator;') continue;
            method.instructions.set(i, new Call(O.INVOKESTATIC,
                'com/raidpack/compat/tacz/TaczAmmoInventory', 'backpackItems',
                '(L' + inventory + ';)Ljava/util/Iterator;', false));
            method.instructions.remove(next);
            return node;
        }
    }
    throw new Error('Project Y: TaCZ smith ingredient list not found');
}

function refitInventoryView(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var Insn = Java.type('org.objectweb.asm.tree.InsnNode');
    var inventory = 'net/minecraft/world/entity/player/Inventory';
    var access = 'com/raidpack/compat/tacz/TaczAmmoInventory';
    var tooltip = 'com/raidpack/compat/tacz/TaczRefitTooltip';
    var tooltipDesc = '(Lnet/minecraft/client/gui/GuiGraphics;IILnet/minecraft/world/item/ItemStack;)V';
    var tooltipHost = node.name.endsWith('/GunRefitScreen');
    var tooltipHooked = false;
    var attachmentWidget = node.name.endsWith('/InventoryAttachmentSlot');
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.name === 'lambda$render$7' && method.desc === tooltipDesc) {
            // The hovered attachment card replaces the vanilla item tooltip.
            if (!hasCall(method, tooltip, 'render')) {
                method.instructions.clear();
                method.tryCatchBlocks.clear();
                if (method.localVariables !== null) method.localVariables.clear();
                method.instructions.add(new Var(O.ALOAD, 1));
                method.instructions.add(new Var(O.ALOAD, 4));
                method.instructions.add(new Var(O.ILOAD, 2));
                method.instructions.add(new Var(O.ILOAD, 3));
                method.instructions.add(new Call(O.INVOKESTATIC, tooltip, 'render',
                    '(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/world/item/ItemStack;II)V', false));
                method.instructions.add(new Insn(O.RETURN));
                method.maxStack = 4;
                method.maxLocals = 5;
            }
            tooltipHooked = true;
            continue;
        }
        for (var insn = method.instructions.getFirst(); insn !== null;) {
            var next = insn.getNext();
            if (insn instanceof Call && insn.owner === inventory && insn.getOpcode() === O.INVOKEVIRTUAL) {
                var name = insn.name;
                var list = attachmentWidget || method.name === 'handleInventoryAmmo'
                    || method.name === 'addInventoryAttachmentButtons'
                    || method.name.indexOf('lambda$addInventoryAttachmentButtons$') === 0;
                if (list && (name === 'm_6643_' || name === 'getContainerSize') && insn.desc === '()I') {
                    method.instructions.set(insn, new Call(O.INVOKESTATIC, access, 'slotCount', '(L' + inventory + ';)I', false));
                } else if (list && (name === 'm_8020_' || name === 'getItem')
                        && insn.desc === '(I)Lnet/minecraft/world/item/ItemStack;') {
                    method.instructions.set(insn, new Call(O.INVOKESTATIC, access, 'backpackStack',
                        '(L' + inventory + ';I)Lnet/minecraft/world/item/ItemStack;', false));
                } else if (method.name.indexOf('lambda$addAttachmentTypeButtons$') === 0
                        && (name === 'm_36062_' || name === 'getFreeSlot') && insn.desc === '()I') {
                    // The server plans the whole return, including merging into an existing stack.
                    method.instructions.insertBefore(insn, new Insn(O.POP));
                    method.instructions.set(insn, new Insn(O.ICONST_0));
                }
            }
            insn = next;
        }
    }
    if (tooltipHost && !tooltipHooked) {
        throw new Error('Project Y: TaCZ refit tooltip hook not found');
    }
    return node;
}

function hasCall(method, owner, name) {
    var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if (insn instanceof Call && insn.owner === owner && insn.name === name) return true;
    }
    return false;
}

function replaceRefitWork(node, install) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var Field = Java.type('org.objectweb.asm.tree.FieldInsnNode');
    var Insn = Java.type('org.objectweb.asm.tree.InsnNode');
    var ctx = 'net/minecraftforge/network/NetworkEvent$Context';
    var player = 'Lnet/minecraft/server/level/ServerPlayer;';
    var type = 'Lcom/tacz/guns/api/item/attachment/AttachmentType;';
    var desc = '(L' + ctx + ';L' + node.name + ';)V';
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.name !== 'lambda$handle$0' || method.desc !== desc) continue;
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        if (method.localVariables !== null) method.localVariables.clear();
        method.instructions.add(new Var(O.ALOAD, 0));
        method.instructions.add(new Call(O.INVOKEVIRTUAL, ctx, 'getSender', '()' + player, false));
        if (install) {
            method.instructions.add(new Var(O.ALOAD, 1));
            method.instructions.add(new Field(O.GETFIELD, node.name, 'attachmentSlotIndex', 'I'));
        }
        method.instructions.add(new Var(O.ALOAD, 1));
        method.instructions.add(new Field(O.GETFIELD, node.name, 'gunSlotIndex', 'I'));
        method.instructions.add(new Var(O.ALOAD, 1));
        method.instructions.add(new Field(O.GETFIELD, node.name, 'attachmentType', type));
        method.instructions.add(new Call(O.INVOKESTATIC, 'com/raidpack/compat/tacz/TaczBackpackRefit',
            install ? 'install' : 'remove', '(' + player + (install ? 'II' : 'I') + type + ')V', false));
        method.instructions.add(new Insn(O.RETURN));
        method.maxStack = install ? 4 : 3;
        method.maxLocals = 2;
        return node;
    }
    throw new Error('Project Y: TaCZ refit handler not found in ' + node.name);
}
