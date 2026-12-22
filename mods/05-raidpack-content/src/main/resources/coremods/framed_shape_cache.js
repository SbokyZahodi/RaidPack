// Expands FramedCollapsibleBlock.SHAPE_CACHE from 1,024 to 16,384 entries so
// dense FramedBlocks maps do not thrash the Guava LoadingCache during ClientLevel.animateTick.
function initializeCoreMod() {
    return {
        'project_y_framed_shape_cache': {
            'target': { 'type': 'CLASS', 'name': 'xfacthd.framedblocks.common.block.cube.FramedCollapsibleBlock' },
            'transformer': expandShapeCache
        }
    };
}

function expandShapeCache(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var Long = Java.type('java.lang.Long');
    var LdcInsnNode = Java.type('org.objectweb.asm.tree.LdcInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var TARGET_SIZE = 16384;

    for (var i = 0; i < node.methods.size(); i++) {
        var method = node.methods.get(i);
        if (method.name !== '<clinit>') continue;
        for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
            if (!(insn instanceof MethodInsnNode)
                    || insn.getOpcode() !== O.INVOKEVIRTUAL
                    || insn.owner !== 'com/google/common/cache/CacheBuilder'
                    || insn.name !== 'maximumSize'
                    || insn.desc !== '(J)Lcom/google/common/cache/CacheBuilder;') {
                continue;
            }
            var prev = insn.getPrevious();
            while (prev !== null && prev.getOpcode() < 0) {
                prev = prev.getPrevious();
            }
            if (prev instanceof LdcInsnNode && prev.cst !== null) {
                var current = Number(prev.cst);
                if (current >= TARGET_SIZE) {
                    return node;
                }
                if (current === 1024) {
                    prev.cst = Long.valueOf(TARGET_SIZE);
                    print('[Project Y] FramedCollapsibleBlock.SHAPE_CACHE expanded: ' + current + ' -> ' + TARGET_SIZE);
                    return node;
                }
            }
        }
    }
    throw new Error('Project Y: expected CacheBuilder.maximumSize(1024L) in FramedCollapsibleBlock.<clinit>');
}
