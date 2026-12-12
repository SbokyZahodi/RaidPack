// TaCZ ammo stacks reach 300. Vanilla truncates both saved and synced counts
// to a signed byte (128 becomes empty; 300 becomes 44).
function initializeCoreMod() {
    return {
        'project_y_saved_stack_counts': {
            'target': { 'type': 'CLASS', 'name': 'net.minecraft.world.item.ItemStack' },
            'transformer': widenSavedStackCounts
        },
        'project_y_synced_stack_counts': {
            'target': { 'type': 'CLASS', 'name': 'net.minecraft.network.FriendlyByteBuf' },
            'transformer': widenSyncedStackCounts
        }
    };
}

function widenSavedStackCounts(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        var reading = method.name === '<init>' && method.desc === '(Lnet/minecraft/nbt/CompoundTag;)V';
        var writing = method.desc === '(Lnet/minecraft/nbt/CompoundTag;)Lnet/minecraft/nbt/CompoundTag;';
        if (!reading && !writing) continue;
        for (var i = method.instructions.getFirst(); i !== null; i = i.getNext()) {
            if (!(i instanceof MethodInsnNode) || i.owner !== 'net/minecraft/nbt/CompoundTag') continue;
            if (reading && (i.name === 'getByte' || i.name === 'm_128445_')
                    && i.desc === '(Ljava/lang/String;)B') {
                // getInt also accepts the byte tags from existing vanilla saves.
                i.name = i.name === 'getByte' ? 'getInt' : 'm_128451_';
                i.desc = '(Ljava/lang/String;)I';
            } else if (writing && (i.name === 'putByte' || i.name === 'm_128344_')
                    && i.desc === '(Ljava/lang/String;B)V') {
                var cast = i.getPrevious();
                if (cast === null || cast.getOpcode() !== O.I2B)
                    throw new Error('Project Y: unexpected ItemStack count serialization');
                method.instructions.remove(cast);
                i.name = i.name === 'putByte' ? 'putInt' : 'm_128405_';
                i.desc = '(Ljava/lang/String;I)V';
            }
        }
    }
    return node;
}

function widenSyncedStackCounts(node) {
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        var reading = method.name === 'readItem' || method.name === 'm_130267_';
        // Forge routes writeItem through writeItemStack, including custom packets.
        var writing = method.name === 'writeItemStack';
        if (!reading && !writing) continue;
        for (var i = method.instructions.getFirst(); i !== null; i = i.getNext()) {
            if (!(i instanceof MethodInsnNode) || i.owner !== node.name) continue;
            if (reading && i.name === 'readByte' && i.desc === '()B') {
                i.name = method.name === 'readItem' ? 'readVarInt' : 'm_130242_';
                i.desc = '()I';
            } else if (writing && i.name === 'writeByte' && i.desc === '(I)Lio/netty/buffer/ByteBuf;') {
                // writeItem is SRG in production; writeItemStack is Forge-owned.
                var named = false;
                for (var n = 0; n < node.methods.size(); n++)
                    if (node.methods.get(n).name === 'writeVarInt') named = true;
                i.name = named ? 'writeVarInt' : 'm_130130_';
                i.desc = '(I)Lnet/minecraft/network/FriendlyByteBuf;';
            }
        }
    }
    return node;
}
