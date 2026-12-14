var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
var O = Java.type('org.objectweb.asm.Opcodes');
var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
var Insns = Java.type('org.objectweb.asm.tree.InsnList');
var HELPER = 'cn/ssjjshield/ShieldMuzzle';
var VEC = 'net/minecraft/world/phys/Vec3';

function suppressShieldDrag(method) {
    var scale = null;
    for each (var instruction in method.instructions.toArray()) {
        if (instruction.getOpcode() === O.INVOKESTATIC && instruction.owner === HELPER && instruction.name === 'flightDrag')
            return method;
        if (instruction.getOpcode() === O.INVOKEVIRTUAL && instruction.owner === VEC &&
            (instruction.name === ASMAPI.mapMethod('m_82490_') || instruction.name === 'scale') &&
            instruction.desc === '(D)L' + VEC + ';') {
            if (scale !== null) throw 'Expected one native projectile drag scale';
            scale = instruction;
        }
    }
    if (scale === null) throw 'Missing native projectile drag scale';
    var hook = new Insns();
    hook.add(new Var(O.ALOAD, 0));
    hook.add(new Call(O.INVOKESTATIC, HELPER, 'flightDrag', '(DLnet/minecraft/world/entity/projectile/Projectile;)D', false));
    method.instructions.insertBefore(scale, hook);
    method.maxStack += 1;
    return method;
}

function initializeCoreMod() {
    return {
        'shield_energy_ball_constant_speed': {
            'target': {'type': 'METHOD', 'class': 'com.tacz.guns.entity.EntityKineticBullet',
                       'methodName': 'm_8119_', 'methodDesc': '()V'},
            'transformer': suppressShieldDrag
        }
    };
}
