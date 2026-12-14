var Op = Java.type('org.objectweb.asm.Opcodes');
var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var Local = Java.type('org.objectweb.asm.tree.VarInsnNode');
var Code = Java.type('org.objectweb.asm.tree.InsnList');
var Label = Java.type('org.objectweb.asm.tree.LabelNode');
var Jump = Java.type('org.objectweb.asm.tree.JumpInsnNode');
var Simple = Java.type('org.objectweb.asm.tree.InsnNode');
var Frame = Java.type('org.objectweb.asm.tree.FrameNode');

var HELD = 'cn/ssjjcompat/photon/HeldPhoton';
var HAND = 'cn/ssjjcompat/photon/NativeHandPass';
var OCULUS_HAND = 'net/irisshaders/iris/pathways/HandRenderer';
var RENDER_BUFFERS = 'net/minecraft/client/renderer/RenderBuffers';
var BUFFER_SOURCE = 'Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;';
var HAND_ARGS = 'Lcom/mojang/blaze3d/vertex/PoseStack;FLnet/minecraft/client/Camera;' +
    'Lnet/minecraft/client/renderer/GameRenderer;Lnet/irisshaders/iris/pipeline/WorldRenderingPipeline;';

function returnIf(code, owner, name, desc) {
    var original = new Label();
    code.add(new Call(Op.INVOKESTATIC, owner, name, desc, false));
    code.add(new Jump(Op.IFEQ, original));
    code.add(new Simple(Op.RETURN));
    code.add(original);
    code.add(new Frame(Op.F_SAME, 0, null, 0, null));
}

function postponeHand(node) {
    for each (var method in node.methods) {
        // The native late pass flushes both hands together instead of splitting them
        // into the solid and translucent Iris render calls.
        var solid = method.name === 'isRenderingSolid' && method.desc === '()Z';
        var translucent = method.name === 'isHandTranslucent' &&
            method.desc === '(Lnet/minecraft/world/InteractionHand;)Z';
        if (solid || translucent) {
            var flag = new Code();
            var original = new Label();
            flag.add(new Call(Op.INVOKESTATIC, HAND, 'replaying', '()Z', false));
            flag.add(new Jump(Op.IFEQ, original));
            flag.add(new Simple(solid ? Op.ICONST_1 : Op.ICONST_0));
            flag.add(new Simple(Op.IRETURN));
            flag.add(original);
            flag.add(new Frame(Op.F_SAME, 0, null, 0, null));
            method.instructions.insert(flag);
            method.maxStack = Math.max(method.maxStack, 1);
            continue;
        }
        if (method.desc !== '(' + HAND_ARGS + ')V') continue;
        var code = new Code();
        if (method.name === 'renderSolid') {
            code.add(new Local(Op.ALOAD, 0));
            code.add(new Local(Op.ALOAD, 1));
            code.add(new Local(Op.FLOAD, 2));
            code.add(new Local(Op.ALOAD, 3));
            code.add(new Local(Op.ALOAD, 4));
            code.add(new Local(Op.ALOAD, 5));
            returnIf(code, HAND, 'deferSolid', '(L' + OCULUS_HAND + ';' + HAND_ARGS + ')Z');
            method.maxStack = Math.max(method.maxStack, 6);
        } else if (method.name === 'renderTranslucent') {
            returnIf(code, HAND, 'deferTranslucent', '()Z');
        } else continue;
        method.instructions.insert(code);
    }
    return node;
}

function resolveHand(node) {
    for each (var method in node.methods) {
        if (method.name !== 'finalizeLevelRendering' || method.desc !== '()V') continue;
        for each (var insn in method.instructions.toArray()) {
            if (insn.getOpcode() === Op.RETURN)
                method.instructions.insertBefore(insn, new Call(Op.INVOKESTATIC, HAND, 'draw', '()V', false));
        }
    }
    return node;
}

function bodyBuffers(node) {
    var replacements = 0;
    for each (var method in node.methods) {
        if (!method.name.startsWith('lambda$defer') ||
            !method.desc.endsWith('Lnet/minecraft/world/item/ItemDisplayContext;II)V')) continue;
        for each (var insn in method.instructions.toArray()) {
            if (insn.getOpcode() !== Op.INVOKEVIRTUAL || insn.owner !== RENDER_BUFFERS ||
                insn.desc !== '()' + BUFFER_SOURCE) continue;
            method.instructions.set(insn, new Call(Op.INVOKESTATIC, HELD, 'bodyBuffers',
                '(L' + RENDER_BUFFERS + ';)' + BUFFER_SOURCE, false));
            var skipShadow = new Code();
            returnIf(skipShadow, HELD, 'dropShadowBody', '()Z');
            method.instructions.insert(skipShadow);
            replacements++;
            break;
        }
    }
    if (replacements !== 1) throw new Error('SSJJ: unsupported body delegate layout in ' + node.name);
    return node;
}

function initializeCoreMod() {
    var specs = {
        'ssjj_postpone_native_hand': {target: {type: 'CLASS', name: 'net.irisshaders.iris.pathways.HandRenderer'}, transformer: postponeHand},
        'ssjj_resolve_native_hand': {target: {type: 'CLASS', name: 'net.irisshaders.iris.pipeline.IrisRenderingPipeline'}, transformer: resolveHand}
    };
    for each (var name in [
        'cn.ssjjdimension.client.DimensionMeshRenderer', 'cn.ssjjdimension.client.DimensionParticleEffects',
        'cn.ssjjparasite2.client.ParasiteEffectsClient', 'cn.ssjjhyper.client.HyperChargeFlash',
        'cn.ssjjdark.client.DarkSkinEffects'
    ]) specs[name] = {target: {type: 'CLASS', name: name}, transformer: bodyBuffers};
    return specs;
}
