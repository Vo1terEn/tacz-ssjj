var O = Java.type('org.objectweb.asm.Opcodes');
var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var Frame = Java.type('org.objectweb.asm.tree.FrameNode');
var Insn = Java.type('org.objectweb.asm.tree.InsnNode');
var Insns = Java.type('org.objectweb.asm.tree.InsnList');
var Jump = Java.type('org.objectweb.asm.tree.JumpInsnNode');
var Label = Java.type('org.objectweb.asm.tree.LabelNode');
var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
var Field = Java.type('org.objectweb.asm.tree.FieldInsnNode');
var OWNER = 'cn/ssjjshield/ShieldMuzzleAmmo';
var ACCESSOR = 'com.tacz.guns.api.item.nbt.GunItemDataAccessor';
var STACK = 'Lnet/minecraft/world/item/ItemStack;';

// TaCZ uses this interface for both its native reload and its cached HUD reserve.
// Do not write DummyAmmo NBT, because removing the muzzle must immediately restore stock behavior.
function guardReserve(method, result) {
    for each (var instruction in method.instructions.toArray()) {
        if (instruction.getOpcode() === O.INVOKESTATIC && instruction.owner === OWNER) return method;
    }
    var nativePath = new Label();
    var prefix = new Insns();
    prefix.add(new Var(O.ALOAD, 1));
    prefix.add(new Call(O.INVOKESTATIC, OWNER, 'installed', '(' + STACK + ')Z', false));
    prefix.add(new Jump(O.IFEQ, nativePath));
    if (result === 'enabled') {
        prefix.add(new Insn(O.ICONST_1));
        prefix.add(new Insn(O.IRETURN));
    } else if (result === 'amount') {
        prefix.add(new Field(O.GETSTATIC, OWNER, 'RESERVE', 'I'));
        prefix.add(new Insn(O.IRETURN));
    } else {
        prefix.add(new Insn(O.RETURN));
    }
    prefix.add(nativePath);
    prefix.add(new Frame(O.F_SAME, 0, null, 0, null));
    method.instructions.insert(prefix);
    method.maxStack = Math.max(method.maxStack, 1);
    return method;
}

function initializeCoreMod() {
    return {
        'shield_muzzle_virtual_reserve_enabled': {
            'target': {'type': 'METHOD', 'class': ACCESSOR,
                'methodName': 'useDummyAmmo', 'methodDesc': '(' + STACK + ')Z'},
            'transformer': function (method) { return guardReserve(method, 'enabled'); }
        },
        'shield_muzzle_virtual_reserve_count': {
            'target': {'type': 'METHOD', 'class': ACCESSOR,
                'methodName': 'getDummyAmmoAmount', 'methodDesc': '(' + STACK + ')I'},
            'transformer': function (method) { return guardReserve(method, 'amount'); }
        },
        'shield_muzzle_virtual_reserve_change': {
            'target': {'type': 'METHOD', 'class': ACCESSOR,
                'methodName': 'addDummyAmmoAmount', 'methodDesc': '(' + STACK + 'I)V'},
            'transformer': function (method) { return guardReserve(method, 'ignore'); }
        }
    };
}
