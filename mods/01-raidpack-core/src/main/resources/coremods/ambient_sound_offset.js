// Prevents AmbientSounds Worker-Main thread from spinning at 100% CPU inside
// OggAudioStreamMixin.seekTillPage() when random offset lands near EOF.
function initializeCoreMod() {
    return {
        'project_y_ambient_sound_offset': {
            'target': { 'type': 'CLASS', 'name': 'team.creative.ambientsounds.sound.AmbientSound$SoundStream$1' },
            'transformer': disableBrokenRandomSeek
        }
    };
}

function disableBrokenRandomSeek(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
    var FieldInsnNode = Java.type('org.objectweb.asm.tree.FieldInsnNode');
    var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');

    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.name !== 'm_120169_'
                || method.desc !== '(Ljava/io/InputStream;)Lnet/minecraft/client/sounds/AudioStream;') {
            continue;
        }
        var hasSetPos = false;
        var hasConfigOffset = false;
        for (var scan = method.instructions.getFirst(); scan !== null; scan = scan.getNext()) {
            if (scan instanceof MethodInsnNode
                    && scan.owner === 'team/creative/ambientsounds/sound/OggAudioStreamExtended'
                    && scan.name === 'setPositionRandomly') {
                hasSetPos = true;
            }
            if (scan instanceof FieldInsnNode
                    && scan.getOpcode() === O.GETSTATIC
                    && scan.owner === 'team/creative/ambientsounds/AmbientSounds'
                    && scan.name === 'CONFIG') {
                var next = scan.getNext();
                if (next instanceof FieldInsnNode
                        && next.getOpcode() === O.GETFIELD
                        && next.owner === 'team/creative/ambientsounds/AmbientSoundsConfig'
                        && next.name === 'playSoundWithOffset'
                        && next.getNext() instanceof JumpInsnNode
                        && next.getNext().getOpcode() === O.IFEQ) {
                    hasConfigOffset = true;
                    method.instructions.insertBefore(scan, new InsnNode(O.ICONST_0));
                    method.instructions.remove(scan);
                    method.instructions.remove(next);
                    return node;
                }
            }
        }
        if (hasSetPos && !hasConfigOffset) {
            return node;
        }
        throw new Error('Project Y: expected AmbientSoundsConfig.playSoundWithOffset guard before setPositionRandomly');
    }
    throw new Error('Project Y: expected AmbientSound$SoundStream$1.m_120169_');
}
