var O = Java.type('org.objectweb.asm.Opcodes');
var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var Frame = Java.type('org.objectweb.asm.tree.FrameNode');
var Insn = Java.type('org.objectweb.asm.tree.InsnNode');
var Insns = Java.type('org.objectweb.asm.tree.InsnList');
var Jump = Java.type('org.objectweb.asm.tree.JumpInsnNode');
var Label = Java.type('org.objectweb.asm.tree.LabelNode');
var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
var HELPER = 'cn/ssjjshield/ShieldMuzzle';
var CHARGE = 'cn/ssjjshield/ShieldCharge';
var PROJECTILE = 'Lnet/minecraft/world/entity/projectile/Projectile;';
var ENTITY = 'Lnet/minecraft/world/entity/Entity;';
var STACK = 'Lnet/minecraft/world/item/ItemStack;';
var SHOOTER = 'Lnet/minecraft/world/entity/LivingEntity;';
var VEC = 'Lnet/minecraft/world/phys/Vec3;';
var AABB = 'net/minecraft/world/phys/AABB';

function shieldMuzzleLaunch(method) {
    for each (var instruction in method.instructions.toArray()) {
        if (instruction.getOpcode() === O.INVOKESTATIC && instruction.owner === HELPER) return method;
    }
    var prefix = new Insns();
    var useNative = new Label();
    prefix.add(new Var(O.ALOAD, 4));
    prefix.add(new Var(O.ALOAD, 2));
    prefix.add(new Call(O.INVOKESTATIC, CHARGE, 'bind', '(' + PROJECTILE + STACK + ')V', false));
    prefix.add(new Var(O.ALOAD, 4));
    prefix.add(new Var(O.ALOAD, 3));
    prefix.add(new Var(O.FLOAD, 6));
    prefix.add(new Var(O.FLOAD, 8));
    prefix.add(new Var(O.FLOAD, 9));
    prefix.add(new Call(O.INVOKESTATIC, HELPER, 'launch', '(' + PROJECTILE + SHOOTER + 'FFF)Z', false));
    prefix.add(new Jump(O.IFEQ, useNative));
    prefix.add(new Insn(O.RETURN));
    prefix.add(useNative);
    prefix.add(new Frame(O.F_SAME, 0, null, 0, null));
    method.instructions.insert(prefix);
    method.maxStack = Math.max(method.maxStack, 5);
    return method;
}

function shieldInitialEntityClip(method) {
    var original = null;
    for each (var instruction in method.instructions.toArray()) {
        if (instruction.getOpcode() === O.INVOKESTATIC && instruction.owner === HELPER) return method;
        if (instruction.getOpcode() === O.INVOKEVIRTUAL && instruction.owner === AABB &&
            (instruction.name === ASMAPI.mapMethod('m_82371_') || instruction.name === 'clip') &&
            instruction.desc === '(' + VEC + VEC + ')Ljava/util/Optional;') {
            if (original !== null) throw 'Expected a single TaCZ entity hitbox clip';
            original = instruction;
        }
    }
    if (original === null) throw 'TaCZ entity hitbox clip was not found';
    method.instructions.insertBefore(original, new Var(O.ALOAD, 0));
    method.instructions.set(original, new Call(O.INVOKESTATIC, HELPER, 'clipInitial',
        '(L' + AABB + ';' + VEC + VEC + PROJECTILE + ')Ljava/util/Optional;', false));
    var prefix = new Insns();
    var fresh = new Label();
    prefix.add(new Var(O.ALOAD, 0));
    prefix.add(new Var(O.ALOAD, 1));
    prefix.add(new Call(O.INVOKESTATIC, CHARGE, 'alreadyCrossed', '(' + PROJECTILE + ENTITY + ')Z', false));
    prefix.add(new Jump(O.IFEQ, fresh));
    prefix.add(new Insn(O.ACONST_NULL));
    prefix.add(new Insn(O.ARETURN));
    prefix.add(fresh);
    prefix.add(new Frame(O.F_SAME, 0, null, 0, null));
    method.instructions.insert(prefix);
    method.maxStack = Math.max(method.maxStack, 4);
    return method;
}

function initializeCoreMod() {
    return {
        'shield_muzzle_launch': {
            'target': {
                'type': 'METHOD',
                'class': 'com.tacz.guns.item.ModernKineticGunItem',
                'methodName': 'doBulletSpread',
                'methodDesc': '(Lcom/tacz/guns/entity/shooter/ShooterDataHolder;Lnet/minecraft/world/item/ItemStack;'
                    + SHOOTER + PROJECTILE + 'IFFFF)V'
            },
            'transformer': shieldMuzzleLaunch
        },
        'shield_initial_entity_clip': {
            'target': {
                'type': 'METHOD',
                'class': 'com.tacz.guns.util.EntityUtil',
                'methodName': 'getHitResult',
                'methodDesc': '(' + PROJECTILE + 'Lnet/minecraft/world/entity/Entity;' + VEC + VEC +
                    ')Lcom/tacz/guns/entity/EntityKineticBullet$EntityResult;'
            },
            'transformer': shieldInitialEntityClip
        }
    };
}
