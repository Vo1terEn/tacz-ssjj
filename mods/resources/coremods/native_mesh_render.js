var O = Java.type('org.objectweb.asm.Opcodes');
var Insns = Java.type('org.objectweb.asm.tree.InsnList');
var Insn = Java.type('org.objectweb.asm.tree.InsnNode');
var Var = Java.type('org.objectweb.asm.tree.VarInsnNode');
var Call = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var Field = Java.type('org.objectweb.asm.tree.FieldInsnNode');
var Jump = Java.type('org.objectweb.asm.tree.JumpInsnNode');
var Label = Java.type('org.objectweb.asm.tree.LabelNode');
var Frame = Java.type('org.objectweb.asm.tree.FrameNode');

var COMPAT = 'cn/ssjjcompat/NativeMeshRenderCompat';
var RESULT = 'com/tacz/guns/client/renderer/item/StaticGunRenderResult';
var STACK = 'Lnet/minecraft/world/item/ItemStack;';

// Dual Wield wraps the original tryRender call in GunItemRendererWrapper.
// Keep that call intact. Only our custom meshes opt out inside the VBO renderer.
function preserveNativeMesh(method) {
    if ((method.access & O.ACC_STATIC) === 0) throw new Error('SSJJRPG: expected static tryRender');
    for each (var insn in method.instructions.toArray()) {
        if (insn instanceof Call && insn.owner === COMPAT && insn.name === 'preferNative') return method;
    }
    var external = new Label();
    var prefix = new Insns();
    prefix.add(new Var(O.ALOAD, 0));
    prefix.add(new Call(O.INVOKESTATIC, COMPAT, 'preferNative', '(' + STACK + ')Z', false));
    prefix.add(new Jump(O.IFEQ, external));
    prefix.add(new Field(O.GETSTATIC, RESULT, 'UNSUPPORTED', 'L' + RESULT + ';'));
    prefix.add(new Insn(O.ARETURN));
    prefix.add(external);
    prefix.add(new Frame(O.F_SAME, 0, null, 0, null));
    method.instructions.insert(prefix);
    method.maxStack = Math.max(method.maxStack, 1);
    return method;
}

function initializeCoreMod() {
    // TaCZ 1.1.8 has no VBO renderer, so this transformer never runs there.
    return {'ssjj_native_mesh_render': {
        target: {
            type: 'METHOD',
            class: 'com.tacz.guns.client.renderer.item.ExternalGunItemVboRenderer',
            methodName: 'tryRender',
            methodDesc: '(' + STACK + 'Lnet/minecraft/world/item/ItemDisplayContext;Z'
                + 'Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)L' + RESULT + ';'
        },
        transformer: preserveNativeMesh
    }};
}
