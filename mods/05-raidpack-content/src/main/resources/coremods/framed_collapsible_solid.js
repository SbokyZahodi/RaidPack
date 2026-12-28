// Forces BlockBehaviour.Properties.forceSolidOn() on FramedBlocks collapsible blocks.
// Both classes call dynamicShape() (because their collision shape comes from the BlockEntity),
// which skips BlockStateBase.Cache creation in MC 1.20.1. Without forceSolidOn(),
// BlockStateBase.calculateSolid() returns false, so blocksMotion() is false and
// Heightmap.Types.MOTION_BLOCKING ignores collapsible roofs (rain falls right through them).
function initializeCoreMod() {
    var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
    var dynamicShape = ASMAPI.mapMethod('m_60988_');
    var forceSolidOn = ASMAPI.mapMethod('m_280606_');
    return {
        'project_y_framed_collapsible_solid': {
            'target': { 'type': 'CLASS', 'name': 'xfacthd.framedblocks.common.block.cube.FramedCollapsibleBlock' },
            'transformer': function(node) {
                return forceCollapsibleSolid(node, dynamicShape, forceSolidOn);
            }
        },
        'project_y_framed_collapsible_copycat_solid': {
            'target': { 'type': 'CLASS', 'name': 'xfacthd.framedblocks.common.block.cube.FramedCollapsibleCopycatBlock' },
            'transformer': function(node) {
                return forceCollapsibleSolid(node, dynamicShape, forceSolidOn);
            }
        }
    };
}

function forceCollapsibleSolid(node, dynamicShapeMethod, forceSolidOnMethod) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var PROPS_OWNER = 'net/minecraft/world/level/block/state/BlockBehaviour$Properties';
    var PROPS_DESC = '()Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;';

    for (var i = 0; i < node.methods.size(); i++) {
        var method = node.methods.get(i);
        if (method.name !== '<init>') continue;
        for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
            if (!(insn instanceof MethodInsnNode)
                    || insn.getOpcode() !== O.INVOKEVIRTUAL
                    || insn.owner !== PROPS_OWNER
                    || insn.name !== dynamicShapeMethod
                    || insn.desc !== PROPS_DESC) {
                continue;
            }
            var next = insn.getNext();
            while (next !== null && next.getOpcode() < 0) {
                next = next.getNext();
            }
            if (next instanceof MethodInsnNode
                    && next.getOpcode() === O.INVOKEVIRTUAL
                    && next.owner === PROPS_OWNER
                    && next.name === forceSolidOnMethod
                    && next.desc === PROPS_DESC) {
                return node;
            }
            method.instructions.insert(insn, new MethodInsnNode(
                O.INVOKEVIRTUAL, PROPS_OWNER, forceSolidOnMethod, PROPS_DESC, false));
            print('[Project Y] ' + node.name + ': enabled forceSolidOn() after ' + dynamicShapeMethod + '()');
            return node;
        }
    }
    throw new Error('Project Y: expected Properties.' + dynamicShapeMethod + '() in ' + node.name + '.<init>');
}
