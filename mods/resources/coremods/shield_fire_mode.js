var O = Java.type('org.objectweb.asm.Opcodes');
var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var Insns = Java.type('org.objectweb.asm.tree.InsnList');
var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
var fireMode = 'Lcom/tacz/guns/api/item/gun/FireMode;';
var itemStack = 'Lnet/minecraft/world/item/ItemStack;';
var helper = 'cn/ssjjshield/ShieldFireMode';

function normalizeShieldFireMode(method) {
    var instructions = method.instructions.toArray();
    for each (var instruction in instructions) {
        if (instruction.getOpcode() === O.INVOKESTATIC && instruction.owner === helper) return method;
    }
    var exits = 0;
    for each (var instruction in instructions) {
        if (instruction.getOpcode() !== O.ARETURN) continue;
        var hook = new Insns();
        hook.add(new Var(O.ALOAD, 1));
        hook.add(new Call(O.INVOKESTATIC, helper, 'normalize',
            '(' + fireMode + itemStack + ')' + fireMode, false));
        method.instructions.insertBefore(instruction, hook);
        exits++;
    }
    if (exits === 0) throw new Error('TaCZ fire-mode getter has no return');
    method.maxStack = Math.max(method.maxStack, 2);
    return method;
}

function initializeCoreMod() {
    return {
        'get_shield_fire_mode': {
            'target': {
                'type': 'METHOD',
                'class': 'com.tacz.guns.api.item.nbt.GunItemDataAccessor',
                'methodName': 'getFireMode',
                'methodDesc': '(' + itemStack + ')' + fireMode
            },
            'transformer': normalizeShieldFireMode
        }
    };
}
