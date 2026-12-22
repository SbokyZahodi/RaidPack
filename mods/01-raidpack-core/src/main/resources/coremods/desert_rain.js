// Enable rain precipitation in dry biomes (desert, savanna, badlands, etc.) so
// Zone weather never turns into a rainless haze across parts of the map.
function initializeCoreMod() {
    return {
        'project_y_desert_rain': {
            'target': { 'type': 'CLASS', 'name': 'net.minecraft.world.level.biome.Biome' },
            'transformer': forceHasPrecipitation
        }
    };
}

function forceHasPrecipitation(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    var climateSettingsOwner = 'net/minecraft/world/level/biome/Biome$ClimateSettings';

    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.desc !== '()Z'
                || (method.name !== 'm_264473_' && method.name !== 'hasPrecipitation')) {
            continue;
        }
        // Idempotence: already patched to return true.
        var first = method.instructions.getFirst();
        if (first !== null && first.getOpcode() === O.ICONST_1
                && first.getNext() !== null && first.getNext().getOpcode() === O.IRETURN) {
            return node;
        }
        var readsClimateSettings = false;
        for (var insn = method.instructions.getFirst(); insn !== null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode
                    && insn.owner === climateSettingsOwner
                    && insn.desc === '()Z') {
                readsClimateSettings = true;
                break;
            }
        }
        if (!readsClimateSettings) {
            throw new Error('Project Y: unexpected Biome.hasPrecipitation body');
        }
        method.instructions.clear();
        method.tryCatchBlocks.clear();
        method.localVariables = null;
        method.instructions.add(new InsnNode(O.ICONST_1));
        method.instructions.add(new InsnNode(O.IRETURN));
        method.maxStack = 1;
        return node;
    }
    throw new Error('Project Y: Biome.hasPrecipitation (m_264473_) not found');
}
