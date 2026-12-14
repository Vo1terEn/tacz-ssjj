var O = Java.type('org.objectweb.asm.Opcodes');
var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var Insns = Java.type('org.objectweb.asm.tree.InsnList');
var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
var BULLET = 'com/tacz/guns/entity/EntityKineticBullet';
var HIT = 'Lcom/tacz/guns/util/TacHitResult;';
var VEC = 'Lnet/minecraft/world/phys/Vec3;';
var HELPER = 'cn/ssjjshield/ShieldCharge';

function markImpact(method) {
    var prefix = new Insns();
    prefix.add(new Var(O.ALOAD, 0));
    prefix.add(new Var(O.ALOAD, 1));
    prefix.add(new Call(O.INVOKESTATIC, HELPER, 'beginImpact', '(L' + BULLET + ';' + HIT + ')V', false));
    for each (var instruction in method.instructions.toArray()) {
        if (instruction.getOpcode() !== O.RETURN) continue;
        var exit = new Insns();
        exit.add(new Var(O.ALOAD, 0));
        exit.add(new Call(O.INVOKESTATIC, HELPER, 'endImpact', '(L' + BULLET + ';)V', false));
        method.instructions.insertBefore(instruction, exit);
    }
    method.instructions.insert(prefix);
    method.maxStack = Math.max(method.maxStack, 2);
    return method;
}

// Leave TaCZ's native callback argument sequence intact for the existing creative damage hook.
function scaleDamage(method) {
    var exits = 0;
    for each (var instruction in method.instructions.toArray()) {
        if (instruction.getOpcode() !== O.FRETURN) continue;
        var hook = new Insns();
        hook.add(new Var(O.ALOAD, 0));
        hook.add(new Call(O.INVOKESTATIC, HELPER, 'scaleImpact', '(FL' + BULLET + ';)F', false));
        method.instructions.insertBefore(instruction, hook);
        exits++;
    }
    if (exits === 0) throw 'TaCZ damage getter has no float return';
    method.maxStack = Math.max(method.maxStack, 2);
    return method;
}

function initializeCoreMod() {
    return {
        'shield_penetration_hit': {
            'target': {
                'type': 'METHOD',
                'class': 'com.tacz.guns.entity.EntityKineticBullet',
                'methodName': 'onHitEntity',
                'methodDesc': '(' + HIT + VEC + VEC + ')V'
            },
            'transformer': markImpact
        },
        'shield_penetration_damage': {
            'target': {
                'type': 'METHOD',
                'class': 'com.tacz.guns.entity.EntityKineticBullet',
                'methodName': 'getDamage',
                'methodDesc': '(' + VEC + ')F'
            },
            'transformer': scaleDamage
        }
    };
}
