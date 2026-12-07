var Opcodes = Java.type('org.objectweb.asm.Opcodes');
var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
var pickupBridge = 'com/example/examplemod/client/WorldItemPickupAudio';
var takePacket = 'Lnet/minecraft/network/protocol/game/ClientboundTakeItemEntityPacket;';
var localSoundDesc = '(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZ)V';
var pickupBridgeDesc = '(Lnet/minecraft/client/multiplayer/ClientLevel;' + localSoundDesc.substring(1, localSoundDesc.length - 2) + takePacket + ')V';

function itemPickupAudio(node) {
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        if (method.desc !== '(' + takePacket + ')V') continue;
        var changed = 0;
        var instructions = method.instructions.toArray();
        for (var i = 0; i < instructions.length; i++) {
            var call = instructions[i];
            if (call instanceof MethodInsnNode && call.getOpcode() === Opcodes.INVOKEVIRTUAL &&
                call.owner === 'net/minecraft/client/multiplayer/ClientLevel' && call.desc === localSoundDesc) {
                method.instructions.insertBefore(call, new VarInsnNode(Opcodes.ALOAD, 1));
                method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, pickupBridge, 'play', pickupBridgeDesc, false));
                changed++;
            }
        }
        if (changed > 0) method.maxStack++;
    }
    return node;
}

function initializeCoreMod() {
    return { 'project_y_item_pickup_audio': {
        target: { type: 'CLASS', name: 'net.minecraft.client.multiplayer.ClientPacketListener' },
        transformer: itemPickupAudio
    }};
}
