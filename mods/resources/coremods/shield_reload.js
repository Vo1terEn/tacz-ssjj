var O = Java.type('org.objectweb.asm.Opcodes');
var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var Frame = Java.type('org.objectweb.asm.tree.FrameNode');
var Insn = Java.type('org.objectweb.asm.tree.InsnNode');
var Insns = Java.type('org.objectweb.asm.tree.InsnList');
var Jump = Java.type('org.objectweb.asm.tree.JumpInsnNode');
var Label = Java.type('org.objectweb.asm.tree.LabelNode');
var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
var OWNER = 'cn/ssjjshield/ShieldReload';
var STACK = 'Lnet/minecraft/world/item/ItemStack;';
var GUN = 'Lcom/tacz/guns/api/item/gun/AbstractGunItem;';
var RELOAD_EVENT = 'com/tacz/guns/api/event/common/GunReloadEvent';

// Both native reload callbacks skip canReload() in Creative mode. Check
// capacity before they lock the client, play sounds, or broadcast a reload.
function guardReload(method) {
    for each (var instruction in method.instructions.toArray()) {
        if (instruction.getOpcode() === O.INVOKESTATIC &&
            instruction.owner === OWNER && instruction.name === 'fullMagazine') return;
    }
    var normal = new Label();
    var prefix = new Insns();
    prefix.add(new Var(O.ALOAD, 2));
    prefix.add(new Call(O.INVOKESTATIC, OWNER, 'fullMagazine', '(' + STACK + ')Z', false));
    prefix.add(new Jump(O.IFEQ, normal));
    prefix.add(new Insn(O.RETURN));
    prefix.add(normal);
    prefix.add(new Frame(O.F_SAME, 0, null, 0, null));
    method.instructions.insert(prefix);
    method.maxStack = Math.max(method.maxStack, 1);
}

function guardClass(node) {
    for each (var method in node.methods) {
        if (method.name.indexOf('lambda$reload$') !== 0 ||
            method.desc.indexOf('(' + GUN + STACK) !== 0 ||
            (method.access & O.ACC_STATIC) !== 0) continue;
        for each (var instruction in method.instructions.toArray()) {
            if (instruction.getOpcode() === O.NEW && instruction.desc === RELOAD_EVENT) {
                guardReload(method);
                return node;
            }
        }
    }
    throw 'Could not find TaCZ native reload callback in ' + node.name;
}

function initializeCoreMod() {
    return {
        'shield_client_full_magazine': {
            'target': {'type': 'CLASS', 'name': 'com.tacz.guns.client.gameplay.LocalPlayerReload'},
            'transformer': guardClass
        },
        'shield_server_full_magazine': {
            'target': {'type': 'CLASS', 'name': 'com.tacz.guns.entity.shooter.LivingEntityReload'},
            'transformer': guardClass
        }
    };
}
