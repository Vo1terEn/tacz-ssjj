var O = Java.type('org.objectweb.asm.Opcodes');
var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
var Insns = Java.type('org.objectweb.asm.tree.InsnList');
var HELPER = 'cn/ssjjshield/skill/ShieldCombat';
var LIVING = 'Lnet/minecraft/world/entity/LivingEntity;';
var ENTITY = 'Lnet/minecraft/world/entity/Entity;';
var SOURCE = 'Lnet/minecraft/world/damagesource/DamageSource;';
var TARGET = 'com/tacz/guns/api/entity/ITargetEntity';
var CALLBACK = '(' + ENTITY + 'Lnet/minecraft/world/phys/EntityHitResult;' + SOURCE + 'F)V';

// Creative stone attacks settle directly without invoking LivingHurtEvent.
function directDamage(method) {
    var prefix = new Insns();
    prefix.add(new Var(O.ALOAD, 0));
    prefix.add(new Var(O.ALOAD, 1));
    prefix.add(new Var(O.FLOAD, 2));
    prefix.add(new Call(O.INVOKESTATIC, HELPER, 'scaleDirect', '(' + LIVING + SOURCE + 'F)F', false));
    prefix.add(new Var(O.FSTORE, 2));
    method.instructions.insert(prefix);
    method.maxStack = Math.max(method.maxStack, 3);
    return method;
}

// The shared DarkWrath bridge already wraps native TaCZ custom-target calls.
// Keep its scale/reentry handling, and add the shield rule at the final callback.
function customDamage(method) {
    var replaced = 0;
    for each (var instruction in method.instructions.toArray()) {
        if (instruction.getOpcode() !== O.INVOKEINTERFACE || instruction.owner !== TARGET
            || instruction.name !== 'onProjectileHit' || instruction.desc !== CALLBACK) continue;
        method.instructions.set(instruction, new Call(O.INVOKESTATIC, HELPER, 'projectileTarget',
            '(L' + TARGET + ';' + CALLBACK.substring(1), false));
        replaced++;
    }
    if (replaced !== 2) throw 'Shield combat: expected two custom-target callbacks, found ' + replaced;
    return method;
}

function initializeCoreMod() {
    return {
        'shield_creative_direct_damage': {
            'target': {'type': 'METHOD', 'class': 'cn.fusionarsenal.CreativeDamage',
                'methodName': 'settle', 'methodDesc': '(' + LIVING + SOURCE + 'FDZ)Z'},
            'transformer': directDamage
        },
        'shield_custom_projectile_damage': {
            'target': {'type': 'METHOD', 'class': 'cn.ssjjdark.DarkWrath', 'methodName': 'projectileTarget',
                'methodDesc': '(L' + TARGET + ';' + CALLBACK.substring(1)},
            'transformer': customDamage
        }
    };
}
