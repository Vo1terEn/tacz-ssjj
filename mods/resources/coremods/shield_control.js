var O = Java.type('org.objectweb.asm.Opcodes');
var ASMAPI = Java.type('net.minecraftforge.coremod.api.ASMAPI');
var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var Frame = Java.type('org.objectweb.asm.tree.FrameNode');
var Insn = Java.type('org.objectweb.asm.tree.InsnNode');
var Insns = Java.type('org.objectweb.asm.tree.InsnList');
var Jump = Java.type('org.objectweb.asm.tree.JumpInsnNode');
var Label = Java.type('org.objectweb.asm.tree.LabelNode');
var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
var ENTITY = 'net/minecraft/world/entity/Entity';
var LIVING_OWNER = 'net/minecraft/world/entity/LivingEntity';
var LIVING = 'L' + LIVING_OWNER + ';';
var SERVER_LEVEL = 'Lnet/minecraft/server/level/ServerLevel;';
var SERVER_PLAYER = 'Lnet/minecraft/server/level/ServerPlayer;';
var VEC = 'Lnet/minecraft/world/phys/Vec3;';
var STUN = 'cn/judgfire/StunState';
var HELP = 'cn/ssjjshield/skill/ShieldDeployment';

function shieldStun(method, maintain) {
    var nativePath = new Label();
    var code = new Insns();
    code.add(new Var(O.ALOAD, 0));
    code.add(new Call(O.INVOKESTATIC, HELP, 'isProtected', '(' + LIVING + ')Z', false));
    code.add(new Jump(O.IFEQ, nativePath));
    if (maintain) {
        code.add(new Var(O.ALOAD, 0));
        code.add(new Call(O.INVOKESTATIC, HELP, 'clearLegacyStun', '(' + LIVING + ')V', false));
        code.add(new Var(O.ALOAD, 0));
        code.add(new Insn(O.ICONST_0));
        code.add(new Call(O.INVOKESTATIC, STUN, 'release', '(' + LIVING + 'Z)V', false));
        code.add(new Insn(O.RETURN));
    } else {
        code.add(new Insn(O.ICONST_0));
        code.add(new Insn(O.IRETURN));
    }
    code.add(nativePath);
    code.add(new Frame(O.F_SAME, 0, null, 0, null));
    method.instructions.insert(code);
    method.maxStack = Math.max(method.maxStack, 2);
    return method;
}

function findCall(method, opcode, owner, mapped, named, desc) {
    var match = null;
    for each (var instruction in method.instructions.toArray()) {
        if (instruction.getOpcode() === opcode && instruction.owner === owner && instruction.desc === desc &&
            (instruction.name === mapped || instruction.name === named)) {
            if (match !== null) throw 'Expected one call to ' + owner + '.' + named + ' in ' + method.name;
            match = instruction;
        }
    }
    if (match === null) throw 'Missing call to ' + owner + '.' + named + ' in ' + method.name;
    return match;
}

function interceptMotion(method) {
    var motion = findCall(method, O.INVOKEVIRTUAL, ENTITY, ASMAPI.mapMethod('m_20256_'), 'setDeltaMovement',
        '(' + VEC + ')V');
    method.instructions.set(motion, new Call(O.INVOKESTATIC, HELP, 'applyForcedMotion',
        '(L' + ENTITY + ';' + VEC + ')V', false));
    return method;
}

function shieldExplosion(method) {
    var put = '(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;';
    var packets = findCall(method, O.INVOKEINTERFACE, 'java/util/Map', 'put', 'put', put);
    interceptMotion(method);
    method.instructions.set(packets, new Call(O.INVOKESTATIC, HELP, 'recordExplosionMotion',
        '(Ljava/util/Map;' + put.substring(1), false));
    return method;
}

function interceptPush(method, owner) {
    var push = findCall(method, O.INVOKEVIRTUAL, owner, ASMAPI.mapMethod('m_5997_'), 'push', '(DDD)V');
    method.instructions.set(push, new Call(O.INVOKESTATIC, HELP, 'applyForcedPush', '(L' + ENTITY + ';DDD)V', false));
    return method;
}

function guardControl(method, targetIndex) {
    var resume = new Label();
    var code = new Insns();
    code.add(new Var(O.ALOAD, targetIndex));
    code.add(new Call(O.INVOKESTATIC, HELP, 'isProtected', '(' + LIVING + ')Z', false));
    code.add(new Jump(O.IFEQ, resume));
    code.add(new Insn(O.RETURN));
    code.add(resume);
    code.add(new Frame(O.F_SAME, 0, null, 0, null));
    method.instructions.insert(code);
    method.maxStack = Math.max(method.maxStack, 1);
    return method;
}

function interceptRootMaintenance(method) {
    // Follow the existing unroot-and-sync branch when a rooted player gains protection.
    var alive = findCall(method, O.INVOKEVIRTUAL, LIVING_OWNER, ASMAPI.mapMethod('m_6084_'), 'isAlive', '()Z');
    method.instructions.set(alive, new Call(O.INVOKESTATIC, HELP, 'canRemainRooted', '(' + LIVING + ')Z', false));
    return method;
}

function initializeCoreMod() {
    return {
        'shield_stun_application': {
            'target': {'type': 'METHOD', 'class': 'cn.judgfire.StunState', 'methodName': 'apply',
                'methodDesc': '(' + LIVING + 'IZ)Z'},
            'transformer': function (method) { return shieldStun(method, false); }
        },
        'shield_stun_maintenance': {
            'target': {'type': 'METHOD', 'class': 'cn.judgfire.StunState', 'methodName': 'maintain',
                'methodDesc': '(' + LIVING + ')V'},
            'transformer': function (method) { return shieldStun(method, true); }
        },
        'shield_explosion_knockback': {
            'target': {'type': 'METHOD', 'class': 'net.minecraft.world.level.Explosion',
                'methodName': 'm_46061_', 'methodDesc': '()V'},
            'transformer': shieldExplosion
        },
        'shield_iron_golem_launch': {
            'target': {'type': 'METHOD', 'class': 'net.minecraft.world.entity.animal.IronGolem',
                'methodName': 'm_7327_', 'methodDesc': '(L' + ENTITY + ';)Z'},
            'transformer': interceptMotion
        },
        'shield_ravager_roar': {
            'target': {'type': 'METHOD', 'class': 'net.minecraft.world.entity.monster.Ravager',
                'methodName': 'm_33339_', 'methodDesc': '(L' + ENTITY + ';)V'},
            'transformer': function (method) { return interceptPush(method, ENTITY); }
        },
        'shield_warden_boom': {
            'target': {'type': 'METHOD', 'class': 'net.minecraft.world.entity.ai.behavior.warden.SonicBoom',
                'methodName': 'm_217701_', 'methodDesc': '(Lnet/minecraft/world/entity/monster/warden/Warden;'
                    + SERVER_LEVEL + LIVING + ')V'},
            'transformer': function (method) { return interceptPush(method, LIVING_OWNER); }
        },
        'shield_hyper_root_application': {
            'target': {'type': 'METHOD', 'class': 'cn.ssjjhyper.HyperCharge', 'methodName': 'root',
                'methodDesc': '(' + LIVING + SERVER_PLAYER + 'Ljava/lang/String;J)V'},
            'transformer': function (method) { return guardControl(method, 0); }
        },
        'shield_hyper_root_maintenance': {
            'target': {'type': 'METHOD', 'class': 'cn.ssjjhyper.HyperCharge', 'methodName': 'roots',
                'methodDesc': '(' + SERVER_LEVEL + 'J)V'},
            'transformer': interceptRootMaintenance
        },
        'shield_ares_pull': {
            'target': {'type': 'METHOD', 'class': 'cn.ssjjares.AresRage', 'methodName': 'pull',
                'methodDesc': '(' + LIVING + VEC + ')V'},
            'transformer': function (method) { return guardControl(method, 0); }
        },
        'shield_parasite_pull': {
            'target': {'type': 'METHOD', 'class': 'cn.ssjjparasite2.client.ParasiteShockwave', 'methodName': 'pull',
                'methodDesc': '(' + SERVER_LEVEL + LIVING + VEC + VEC + ')V'},
            'transformer': function (method) { return guardControl(method, 1); }
        }
    };
}
