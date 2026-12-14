var Opcodes = Java.type('org.objectweb.asm.Opcodes');
var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');
var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');

var SHADER = 'net/minecraft/client/renderer/ShaderInstance';
var PHOTON = 'cn/ssjjcompat/photon/PhotonShader';
var HELD = 'cn/ssjjcompat/photon/HeldPhoton';

function invoke(owner, name, desc) {
    return new MethodInsnNode(Opcodes.INVOKESTATIC, owner, name, desc, false);
}

function hasHook(node, owner, name) {
    for each (var method in node.methods) for each (var insn in method.instructions.toArray())
        if (insn.getOpcode() === Opcodes.INVOKESTATIC && insn.owner === owner && insn.name === name) return true;
    return false;
}

function registration(node) {
    for each (var method in node.methods) {
        if (method.desc.indexOf('Lnet/minecraftforge/client/event/RegisterShadersEvent;') < 0) continue;
        for each (var insn in method.instructions.toArray()) {
            if (insn.getOpcode() === Opcodes.NEW && insn.desc === SHADER) insn.desc = PHOTON;
            if (insn.getOpcode() === Opcodes.INVOKESPECIAL && insn.owner === SHADER && insn.name === '<init>')
                insn.owner = PHOTON;
        }
    }
    return node;
}

function lateHand(node) {
    if (hasHook(node, HELD, 'flush')) return node;
    for each (var method in node.methods) if (method.name === 'renderTranslucent') {
        for each (var insn in method.instructions.toArray())
            if (insn.getOpcode() === Opcodes.RETURN) method.instructions.insertBefore(insn, invoke(HELD, 'flush', '()V'));
    }
    return node;
}

function scene(node) {
    if (hasHook(node, PHOTON, 'hasScene')) return node;
    for each (var method in node.methods) {
        var need = new LabelNode();
        var code = new InsnList();
        if (method.name === 'copyScene' && method.desc === '()V') {
            code.add(invoke(PHOTON, 'hasScene', '()Z'));
        } else if (method.name === 'bindScene' && method.desc === '(L' + SHADER + ';)V') {
            code.add(new VarInsnNode(Opcodes.ALOAD, 0));
            code.add(invoke(PHOTON, 'bindScene', '(L' + SHADER + ';)Z'));
        } else continue;
        code.add(new JumpInsnNode(Opcodes.IFEQ, need));
        code.add(new InsnNode(Opcodes.RETURN));
        code.add(need);
        method.instructions.insert(code);
        method.maxStack = Math.max(method.maxStack, 1);
    }
    return node;
}

function registerTarget(specs, name, transform) {
    specs[name] = {target: {type: 'CLASS', name: name}, transformer: transform};
}

function initializeCoreMod() {
    var specs = {};
    for each (var name in [
        'cn.punishmenteye.MuzzleShaders',
        'cn.ssjjdimension.client.DimensionMeshRenderer$ClientResources',
        'cn.ssjjparasite2.client.ParasiteEffectsClient$Resources',
        'cn.ssjjhyper.client.HyperChargeMeshRenderer$Resources',
        'cn.ssjjzeus.client.ZeusParticleMeshes$Resources',
        'cn.ssjjdark.client.DarkLiberationMaterial$Shaders'
    ]) registerTarget(specs, name, registration);
    registerTarget(specs, 'net.irisshaders.iris.pathways.HandRenderer', lateHand);
    registerTarget(specs, 'cn.judgfire.WorldFlameRenderType', scene);
    return specs;
}
