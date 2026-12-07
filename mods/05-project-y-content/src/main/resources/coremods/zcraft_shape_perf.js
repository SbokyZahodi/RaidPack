// Eliminates ZCraft ModelShapeCache worker thread stalls:
// 1. Replaces sequential O(N^2) shapeFromBoxes folding with balanced binary-tree unions.
// 2. Moves heavy ConcurrentHashMap cache builds outside computeIfAbsent bin locks,
//    preventing multi-thread transfer/bin-lock livelocks in zcraft_decorations-shape-build.
function initializeCoreMod() {
    return {
        'project_y_zcraft_shape_perf': {
            'target': { 'type': 'CLASS', 'name': 'com.zcraft.decorations.model.ModelShapeCache' },
            'transformer': optimizeModelShapeCache
        }
    };
}

function optimizeModelShapeCache(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var bridge = 'com/example/examplemod/compat/zcraft/ZcraftShapePerf';

    for (var i = 0; i < node.methods.size(); i++) {
        var method = node.methods.get(i);
        if (method.name === 'shapeFromBoxes'
                && method.desc === '(Ljava/util/List;)Lnet/minecraft/world/phys/shapes/VoxelShape;') {
            patchShapeFromBoxes(node, method, bridge, O, InsnList, InsnNode, VarInsnNode, MethodInsnNode);
        } else if (method.name !== 'scheduleLocalShapeSetBuild') {
            replaceComputeIfAbsent(method, bridge, O, MethodInsnNode);
        }
    }
    return node;
}

function patchShapeFromBoxes(node, method, bridge, O, InsnList, InsnNode, VarInsnNode, MethodInsnNode) {
    for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if (insn instanceof MethodInsnNode && insn.owner === bridge && insn.name === 'unionOptimizedBoxes') {
            return;
        }
    }
    var hasOptimizeBoxes = false;
    for (var scan = method.instructions.getFirst(); scan !== null; scan = scan.getNext()) {
        if (scan instanceof MethodInsnNode && scan.owner === node.name && scan.name === 'optimizeBoxes'
                && scan.desc === '(Ljava/util/List;)Ljava/util/List;') {
            hasOptimizeBoxes = true;
            break;
        }
    }
    if (!hasOptimizeBoxes) {
        throw new Error('Project Y: expected optimizeBoxes call in ModelShapeCache.shapeFromBoxes');
    }

    var replacement = new InsnList();
    replacement.add(new VarInsnNode(O.ALOAD, 0));
    replacement.add(new MethodInsnNode(O.INVOKESTATIC, node.name, 'optimizeBoxes',
        '(Ljava/util/List;)Ljava/util/List;', false));
    replacement.add(new MethodInsnNode(O.INVOKESTATIC, bridge, 'unionOptimizedBoxes',
        '(Ljava/util/List;)Lnet/minecraft/world/phys/shapes/VoxelShape;', false));
    replacement.add(new InsnNode(O.ARETURN));
    method.instructions = replacement;
    method.tryCatchBlocks.clear();
    method.localVariables = null;
    method.maxStack = 1;
    method.maxLocals = 1;
}

function replaceComputeIfAbsent(method, bridge, O, MethodInsnNode) {
    for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
        if (insn instanceof MethodInsnNode
                && insn.getOpcode() === O.INVOKEINTERFACE
                && insn.owner === 'java/util/Map'
                && insn.name === 'computeIfAbsent'
                && insn.desc === '(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;') {
            var replacement = new MethodInsnNode(O.INVOKESTATIC, bridge, 'getOrComputeLockFree',
                '(Ljava/util/Map;Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;', false);
            method.instructions.insertBefore(insn, replacement);
            method.instructions.remove(insn);
            insn = replacement;
        }
    }
}
