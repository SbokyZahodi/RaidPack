// Route TaCZ's ammo queries and extraction through Project Y's backpack.
function initializeCoreMod() {
    return {
        'project_y_tacz_ammo_abstract': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.api.item.gun.AbstractGunItem' },
            'transformer': bridgeBackpackAmmo
        },
        'project_y_tacz_ammo_api': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.item.ModernKineticGunScriptAPI' },
            'transformer': bridgeBackpackAmmo
        },
        'project_y_tacz_ammo_shoot': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.entity.shooter.LivingEntityShoot' },
            'transformer': bridgeBackpackAmmo
        },
        'project_y_tacz_ammo_animation': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.client.animation.statemachine.GunAnimationStateContext' },
            'transformer': bridgeBackpackAmmo
        },
        'project_y_tacz_smith_inventory': {
            'target': { 'type': 'CLASS', 'name': 'com.tacz.guns.inventory.GunSmithTableMenu' },
            'transformer': bridgeBackpackAmmo
        }
    };
}

function previousReal(insn) {
    if (insn === null) {
        return null;
    }
    var previous = insn.getPrevious();
    while (previous !== null && previous.getOpcode() < 0) {
        previous = previous.getPrevious();
    }
    return previous;
}

function bridgeBackpackAmmo(node) {
    var Opcodes = Java.type('org.objectweb.asm.Opcodes');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var helper = 'com/example/examplemod/compat/tacz/TaczAmmoInventory';
    var replaced = 0;
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
            if (!(insn instanceof MethodInsnNode) || insn.getOpcode() !== Opcodes.INVOKEVIRTUAL
                    || insn.name !== 'getCapability'
                    || insn.desc !== '(Lnet/minecraftforge/common/capabilities/Capability;Lnet/minecraft/core/Direction;)Lnet/minecraftforge/common/util/LazyOptional;') {
                continue;
            }
            if (insn.owner !== 'net/minecraft/world/entity/LivingEntity'
                    && insn.owner !== 'net/minecraft/world/entity/Entity'
                    && insn.owner !== 'net/minecraft/world/entity/player/Player') {
                continue;
            }
            var direction = previousReal(insn);
            var capability = previousReal(direction);
            if (direction === null || direction.getOpcode() !== Opcodes.ACONST_NULL
                    || capability === null || capability.getOpcode() !== Opcodes.GETSTATIC
                    || capability.owner !== 'net/minecraftforge/common/capabilities/ForgeCapabilities'
                    || capability.name !== 'ITEM_HANDLER') {
                continue;
            }
            // The receiver may be a local (LivingEntity argument) or a field
            // load (ModernKineticGunScriptAPI.shooter); both leave the same
            // Entity reference on the stack for the static bridge.
            method.instructions.remove(capability);
            method.instructions.remove(direction);
            method.instructions.set(insn, new MethodInsnNode(Opcodes.INVOKESTATIC, helper, 'get',
                    '(Lnet/minecraft/world/entity/Entity;)Lnet/minecraftforge/common/util/LazyOptional;', false));
            replaced++;
        }
        if (method.name === 'findAndExtractInventoryAmmo'
                && method.desc === '(Lnet/minecraftforge/items/IItemHandler;Lnet/minecraft/world/item/ItemStack;I)I') {
            for (var ret = method.instructions.getFirst(); ret !== null; ret = ret.getNext()) {
                if (ret.getOpcode() !== Opcodes.IRETURN) continue;
                var previous = previousReal(ret);
                if (previous instanceof MethodInsnNode && previous.owner === helper
                        && previous.name === 'flushExtraction') continue;
                method.instructions.insertBefore(ret, new InsnNode(Opcodes.DUP));
                method.instructions.insertBefore(ret, new VarInsnNode(Opcodes.ALOAD, 1));
                method.instructions.insertBefore(ret, new MethodInsnNode(Opcodes.INVOKESTATIC, helper,
                    'flushExtraction', '(ILnet/minecraftforge/items/IItemHandler;)V', false));
            }
        }
    }
    if (replaced > 0) {
        print('[Project Y] TaCZ backpack ammo bridge: ' + replaced + ' lookup(s) in ' + node.name);
    }
    return node;
}
