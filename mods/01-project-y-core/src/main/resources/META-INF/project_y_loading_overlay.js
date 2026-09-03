var Opcodes = Java.type('org.objectweb.asm.Opcodes');
var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');

function initializeCoreMod() {
    return {
        'project_y_loading_overlay': {
            'target': {
                'type': 'CLASS',
                'name': 'net.minecraftforge.client.loading.ForgeLoadingOverlay'
            },
            'transformer': function(classNode) {
                var methods = classNode.methods;
                for (var methodIndex = 0; methodIndex < methods.size(); methodIndex++) {
                    var method = methods.get(methodIndex);
                    if (!method.name.equals('newInstance')
                            || !method.desc.equals('(Ljava/util/function/Supplier;Ljava/util/function/Supplier;'
                                    + 'Ljava/util/function/Consumer;Lnet/minecraftforge/fml/earlydisplay/DisplayWindow;)'
                                    + 'Ljava/util/function/Supplier;')) {
                        continue;
                    }

                    var instructions = method.instructions;
                    while (instructions.size() > 0) {
                        instructions.remove(instructions.get(0));
                    }
                    instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
                    instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
                    instructions.add(new VarInsnNode(Opcodes.ALOAD, 2));
                    instructions.add(new VarInsnNode(Opcodes.ALOAD, 3));
                    instructions.add(new MethodInsnNode(
                            Opcodes.INVOKESTATIC,
                            'com/example/examplemod/client/StalkerLoadingOverlay',
                            'newInstance',
                            '(Ljava/util/function/Supplier;Ljava/util/function/Supplier;'
                                    + 'Ljava/util/function/Consumer;Lnet/minecraftforge/fml/earlydisplay/DisplayWindow;)'
                                    + 'Ljava/util/function/Supplier;',
                            false));
                    instructions.add(new InsnNode(Opcodes.ARETURN));
                }
                return classNode;
            }
        },
        'project_y_early_display': {
            'target': {
                'type': 'CLASS',
                'name': 'net.minecraftforge.fml.earlydisplay.DisplayWindow'
            },
            'transformer': function(classNode) {
                var methods = classNode.methods;
                for (var methodIndex = 0; methodIndex < methods.size(); methodIndex++) {
                    var method = methods.get(methodIndex);
                    if (!method.name.equals('paintFramebuffer') || !method.desc.equals('()V')) {
                        continue;
                    }

                    var instructions = method.instructions;
                    var backgroundAnchor = null;
                    var lastReturn = null;
                    for (var instructionIndex = 0;
                            instructionIndex < instructions.size(); instructionIndex++) {
                        var instruction = instructions.get(instructionIndex);
                        if (instruction.getOpcode() == Opcodes.RETURN) {
                            lastReturn = instruction;
                        }
                        if (instruction.getOpcode() == Opcodes.INVOKESTATIC
                                && instruction.owner.equals('org/lwjgl/opengl/GL32C')
                                && instruction.name.equals('glBlendFunc')
                                && instruction.desc.equals('(II)V')) {
                            backgroundAnchor = instruction;
                        }
                    }

                    if (backgroundAnchor !== null) {
                        var backgroundInjection = new InsnList();
                        backgroundInjection.add(new VarInsnNode(Opcodes.ALOAD, 0));
                        backgroundInjection.add(new MethodInsnNode(
                                Opcodes.INVOKESTATIC,
                                'com/example/examplemod/client/EarlyStalkerDisplay',
                                'drawBackground',
                                '(Lnet/minecraftforge/fml/earlydisplay/DisplayWindow;)V',
                                false));
                        instructions.insert(backgroundAnchor, backgroundInjection);
                    }

                    if (lastReturn !== null) {
                        var radiationInjection = new InsnList();
                        radiationInjection.add(new VarInsnNode(Opcodes.ALOAD, 0));
                        radiationInjection.add(new MethodInsnNode(
                                Opcodes.INVOKESTATIC,
                                'com/example/examplemod/client/EarlyStalkerDisplay',
                                'drawRadiation',
                                '(Lnet/minecraftforge/fml/earlydisplay/DisplayWindow;)V',
                                false));
                        instructions.insertBefore(lastReturn, radiationInjection);
                    }
                }
                return classNode;
            }
        }
    };
}
