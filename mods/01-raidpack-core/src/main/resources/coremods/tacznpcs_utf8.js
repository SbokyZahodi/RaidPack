// TaCZ NPCs 2.1 uses FileReader(File), which reads UTF-8 configs as CP1251
// on Windows/Java 17. Names then reach death messages already corrupted.
function initializeCoreMod() {
    return { 'project_y_tacznpcs_utf8': {
        'target': { 'type': 'CLASS', 'name': 'mod.cdv.tnpc.data.TemplateDataManager' },
        'transformer': useUtf8Readers
    } };
}

function useUtf8Readers(node) {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var FieldInsnNode = Java.type('org.objectweb.asm.tree.FieldInsnNode');
    for (var m = 0; m < node.methods.size(); m++) {
        var method = node.methods.get(m);
        for (var i = method.instructions.getFirst(); i !== null; i = i.getNext()) {
            if (i.getOpcode() === O.INVOKESPECIAL && i.owner === 'java/io/FileReader'
                    && i.name === '<init>' && i.desc === '(Ljava/io/File;)V') {
                method.instructions.insertBefore(i, new FieldInsnNode(O.GETSTATIC,
                    'java/nio/charset/StandardCharsets', 'UTF_8', 'Ljava/nio/charset/Charset;'));
                i.desc = '(Ljava/io/File;Ljava/nio/charset/Charset;)V';
                method.maxStack += 1;
            }
        }
    }
    return node;
}
