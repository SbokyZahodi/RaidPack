// Register Project Y's blowout and continuous wind phase uniforms in Oculus 1.8.0
// so terrain leaves and their shadow passes react to rainstorms and blowouts.
function initializeCoreMod() {
    var O = Java.type('org.objectweb.asm.Opcodes');
    var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
    var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
    var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');

    var targetOwner = 'net.irisshaders.iris.uniforms.CommonUniforms';
    var targetDesc = '(Lnet/irisshaders/iris/gl/uniform/UniformHolder;Lnet/irisshaders/iris/uniforms/FrameUpdateNotifier;Lnet/irisshaders/iris/shaderpack/properties/PackDirectives;)V';
    var hookOwner = 'com/raidpack/compat/oculus/OculusWindUniforms';
    var hookName = 'register';
    var hookDesc = '(Ljava/lang/Object;)V';

    return {
        'project_y_oculus_wind_uniforms': {
            'target': { 'type': 'CLASS', 'name': targetOwner },
            'transformer': function(node) {
                var target = null;
                for (var m = 0; m < node.methods.size(); m++) {
                    var method = node.methods.get(m);
                    if (method.name === 'generalCommonUniforms' && method.desc === targetDesc) {
                        target = method;
                        break;
                    }
                }
                if (target === null) throw new Error('Oculus CommonUniforms.generalCommonUniforms not found');

                var returns = [];
                for (var i = target.instructions.getFirst(); i !== null; i = i.getNext()) {
                    if (i instanceof MethodInsnNode && i.owner === hookOwner && i.name === hookName && i.desc === hookDesc) {
                        return node;
                    }
                    if (i.getOpcode() === O.RETURN) returns.push(i);
                }
                if (returns.length === 0) throw new Error('Oculus CommonUniforms.generalCommonUniforms has no return');

                for (var r = 0; r < returns.length; r++) {
                    var call = new InsnList();
                    call.add(new VarInsnNode(O.ALOAD, 0));
                    call.add(new MethodInsnNode(O.INVOKESTATIC, hookOwner, hookName, hookDesc, false));
                    target.instructions.insertBefore(returns[r], call);
                }
                target.maxStack = Math.max(target.maxStack, 1);
                return node;
            }
        }
    };
}
