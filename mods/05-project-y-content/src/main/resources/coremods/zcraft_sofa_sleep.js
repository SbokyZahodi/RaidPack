// Expose the existing sofa to vanilla's sleep, camera, wake-up and respawn paths.
// No ZCraft classes are linked from Project Y; the target is optional.
function initializeCoreMod() {
    return { 'project_y_zcraft_sofa_sleep': {
        'target': { 'type': 'CLASS', 'name': 'com.zcraft.decorations.block.ModelBasedFacingBlock' },
        'transformer': sofaBedHooks
    }, 'project_y_sofa_sleep_admission_direction': {
        'target': { 'type': 'CLASS', 'name': 'net.minecraft.server.level.ServerPlayer' },
        'transformer': sofaSleepDirections
    }, 'project_y_sofa_wake_direction': {
        'target': { 'type': 'CLASS', 'name': 'net.minecraft.world.entity.LivingEntity' },
        'transformer': sofaSleepDirections
    }, 'project_y_zcraft_sofa_camera': {
        'target': { 'type': 'CLASS', 'name': 'net.minecraft.client.Camera' },
        'transformer': sofaCameraLift
    } };
}

function sofaBedHooks(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var MethodNode = Java.type('org.objectweb.asm.tree.MethodNode');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var state = 'Lnet/minecraft/world/level/block/state/BlockState;';
    var bedDesc = '(' + state + 'Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;)Z';
    var occupiedDesc = '(' + state + 'Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/LivingEntity;Z)V';
    var directionDesc = '(' + state + 'Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Direction;';
    var hasBed = false, hasOccupied = false, hasDirection = false;
    for (var i = 0; i < node.methods.size(); i++) {
        var method = node.methods.get(i);
        if (method.name === 'isBed' && method.desc === bedDesc) hasBed = true;
        if (method.name === 'setBedOccupied' && method.desc === occupiedDesc) hasOccupied = true;
        if (method.name === 'getBedDirection' && method.desc === directionDesc) hasDirection = true;
    }
    if (!hasBed) {
        var bed = new MethodNode(O.ACC_PUBLIC, 'isBed', bedDesc, null, null);
        bed.instructions.add(new VarInsnNode(O.ALOAD, 1));
        bed.instructions.add(new MethodInsnNode(O.INVOKESTATIC,
            'com/example/examplemod/compat/zcraft/SofaSleep', 'isSofa', '(' + state + ')Z', false));
        bed.instructions.add(new InsnNode(O.IRETURN));
        bed.maxStack = 1;
        bed.maxLocals = 5;
        node.methods.add(bed);
    }
    if (!hasOccupied) {
        // The Forge default writes BedBlock.OCCUPIED, which ZCraft states do not have.
        // SofaSleep checks live sleepers instead; never replace or rotate the furniture.
        var occupied = new MethodNode(O.ACC_PUBLIC, 'setBedOccupied', occupiedDesc, null, null);
        occupied.instructions.add(new InsnNode(O.RETURN));
        occupied.maxStack = 0;
        occupied.maxLocals = 6;
        node.methods.add(occupied);
    }
    if (!hasDirection) {
        var direction = new MethodNode(O.ACC_PUBLIC, 'getBedDirection', directionDesc, null, null);
        direction.instructions.add(new VarInsnNode(O.ALOAD, 1));
        direction.instructions.add(new MethodInsnNode(O.INVOKESTATIC,
            'com/example/examplemod/compat/zcraft/SofaSleep', 'sleepDirection', '(' + state + ')Lnet/minecraft/core/Direction;', false));
        direction.instructions.add(new InsnNode(O.ARETURN));
        direction.maxStack = 1;
        direction.maxLocals = 4;
        node.methods.add(direction);
    }
    return node;
}

// Vanilla admission and wake-up read the furniture's visual FACING instead of its bed axis.
// sha_fa_1 runs across FACING: using it as a bed axis checks the wall behind the backrest.
function sofaSleepDirections(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.desc !== '(Lnet/minecraft/core/BlockPos;)Lcom/mojang/datafixers/util/Either;'
                && method.desc !== '(Lnet/minecraft/core/BlockPos;)V') continue;
        for (var field = method.instructions.getFirst(); field !== null; field = field.getNext()) {
            if (field.getOpcode() !== O.GETSTATIC
                    || (field.owner !== 'net/minecraft/world/level/block/HorizontalDirectionalBlock'
                        && field.owner !== 'net/minecraft/world/level/block/BedBlock')
                    || field.desc !== 'Lnet/minecraft/world/level/block/state/properties/DirectionProperty;') continue;
            var getter = field.getNext();
            var cast = getter === null ? null : getter.getNext();
            if (getter === null || getter.getOpcode() !== O.INVOKEVIRTUAL
                    || getter.owner !== 'net/minecraft/world/level/block/state/BlockState'
                    || getter.desc !== '(Lnet/minecraft/world/level/block/state/properties/Property;)Ljava/lang/Comparable;'
                    || cast === null || cast.getOpcode() !== O.CHECKCAST || cast.desc !== 'net/minecraft/core/Direction') continue;
            var replacement = new MethodInsnNode(O.INVOKESTATIC,
                'com/example/examplemod/compat/zcraft/SofaSleep', 'sleepDirection',
                '(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/core/Direction;', false);
            method.instructions.insertBefore(field, replacement);
            method.instructions.remove(field);
            method.instructions.remove(getter);
            method.instructions.remove(cast);
            field = replacement;
        }
    }
    return node;
}

// Vanilla lifts a sleeping camera 0.3 above the sleeping eye, which leaves a sofa sleeper just
// under the 23.5/16 backrest cap. Apply the extra clearance after the vanilla camera setup;
// SofaSleep.cameraLift returns zero for beds, detached cameras and non-sofa sleepers.
function sofaCameraLift(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var setupDesc = '(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V';
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.desc !== setupDesc) continue;
        var injected = false;
        for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
            if (insn.getOpcode() === O.INVOKESTATIC
                    && insn.owner === 'com/example/examplemod/compat/zcraft/SofaSleep'
                    && insn.name === 'cameraLift') injected = true;
        }
        // The transformer may run twice for the same class; never stack the lift.
        if (injected) return node;
        var returns = [];
        for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
            if (insn.getOpcode() === O.RETURN) returns.push(insn);
        }
        for (var r = 0; r < returns.length; r++) {
            var at = returns[r];
            method.instructions.insertBefore(at, new VarInsnNode(O.ALOAD, 0));
            method.instructions.insertBefore(at, new InsnNode(O.DCONST_0));
            method.instructions.insertBefore(at, new VarInsnNode(O.ALOAD, 2));
            method.instructions.insertBefore(at, new VarInsnNode(O.ILOAD, 3));
            method.instructions.insertBefore(at, new MethodInsnNode(O.INVOKESTATIC,
                'com/example/examplemod/compat/zcraft/SofaSleep', 'cameraLift',
                '(Lnet/minecraft/world/entity/Entity;Z)D', false));
            method.instructions.insertBefore(at, new InsnNode(O.DCONST_0));
            method.instructions.insertBefore(at, new MethodInsnNode(O.INVOKEVIRTUAL,
                'net/minecraft/client/Camera', 'm_90568_', '(DDD)V', false));
        }
        return node;
    }
    return node;
}
