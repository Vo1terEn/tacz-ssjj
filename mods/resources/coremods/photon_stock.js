var Opcodes = Java.type('org.objectweb.asm.Opcodes');
var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');

var STOCK = 'cn/ssjjcompat/photon/PhotonStock';
var RENDER_TYPE = 'net/minecraft/client/renderer/RenderType';
var TEXTURE = 'Lnet/minecraft/resources/ResourceLocation;';
var SHADER = 'Lnet/minecraft/client/renderer/ShaderInstance;';
var SHADER_STATE = 'Lnet/minecraft/client/renderer/RenderStateShard$ShaderStateShard;';
var TYPE = 'L' + RENDER_TYPE + ';';

function call(name, desc) {
    return new MethodInsnNode(Opcodes.INVOKESTATIC, STOCK, name, desc, false);
}

function replaceFactories(node) {
    for each (var method in node.methods) for each (var instruction in method.instructions.toArray()) {
        if (instruction.getOpcode() !== Opcodes.INVOKESTATIC || instruction.owner !== RENDER_TYPE) continue;
        var name = instruction.name;
        if (instruction.desc === '(' + TEXTURE + ')' + TYPE) {
            if (name === 'm_110473_' || name === 'entityTranslucent') name = 'entityTranslucent';
            else if (name === 'm_234338_' || name === 'entityTranslucentEmissive') name = 'entityTranslucentEmissive';
            else continue;
        } else if (instruction.desc === '(' + TEXTURE + 'FF)' + TYPE &&
                   (name === 'm_110436_' || name === 'energySwirl')) name = 'energySwirl';
        else continue;
        method.instructions.set(instruction, call(name, instruction.desc));
    }
    return node;
}

function replaceStrikeShader(node) {
    for each (var method in node.methods) for each (var instruction in method.instructions.toArray()) {
        if (instruction.getOpcode() === Opcodes.GETSTATIC && instruction.desc === SHADER_STATE &&
            (instruction.name === 'f_234323_' || instruction.name === 'RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER')) {
            method.instructions.set(instruction, new MethodInsnNode(Opcodes.INVOKESTATIC,
                STOCK + '$StockType', 'emissiveState', '()' + SHADER_STATE, false));
        }
    }
    return node;
}

function replacePhantomShader(node) {
    for each (var method in node.methods) {
        if (method.name !== 'draw') continue;
        for each (var instruction in method.instructions.toArray()) {
            if (instruction.getOpcode() === Opcodes.INVOKESTATIC && instruction.name === 'getShader' &&
                instruction.owner === 'com/mojang/blaze3d/systems/RenderSystem' && instruction.desc === '()' + SHADER) {
                method.instructions.set(instruction, call('currentEmissiveShader', '()' + SHADER));
            }
        }
    }
    return node;
}

function add(specs, name, transformer) {
    specs[name] = {target: {type: 'CLASS', name: name}, transformer: transformer};
}

function initializeCoreMod() {
    var specs = {};
    for each (var name in [
        'cn.judgfire.BurstClient', 'cn.judgfire.FrozenVisuals', 'cn.judgfire.LightningVisuals',
        'cn.judgfire.QinglongBulletRenderer', 'cn.punishmenteye.GazeVisuals', 'cn.punishmenteye.NofaVisuals',
        'cn.punishmenteye.PhantomVisuals', 'cn.punishmenteye.ScopeVisuals', 'cn.ssjjzeus.client.ZeusAdventClient'
    ]) add(specs, name, replaceFactories);
    add(specs, 'cn.punishmenteye.StrikeRenderTypes', replaceStrikeShader);
    add(specs, 'cn.ssjjzeus.client.ZeusPhantomWeapon', replacePhantomShader);
    return specs;
}
