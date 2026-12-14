var Opcodes = Java.type('org.objectweb.asm.Opcodes');
var InsnList = Java.type('org.objectweb.asm.tree.InsnList');
var VarInsnNode = Java.type('org.objectweb.asm.tree.VarInsnNode');
var MethodInsnNode = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var JumpInsnNode = Java.type('org.objectweb.asm.tree.JumpInsnNode');
var LabelNode = Java.type('org.objectweb.asm.tree.LabelNode');
var InsnNode = Java.type('org.objectweb.asm.tree.InsnNode');

var BULLET = 'Lcom/tacz/guns/entity/EntityKineticBullet;';
var POSE = 'Lcom/mojang/blaze3d/vertex/PoseStack;';
var BUFFERS = 'Lnet/minecraft/client/renderer/MultiBufferSource;';
var BALL = 'cn/ssjjshield/client/ShieldEnergyBall';

function replaceShieldProjectile(node) {
    for each (var method in node.methods) {
        if (method.name !== 'render' || method.desc !== '(' + BULLET + 'FF' + POSE + BUFFERS + 'I)V') continue;
        for each (var instruction in method.instructions.toArray()) {
            if (instruction instanceof MethodInsnNode && instruction.owner === BALL) return node;
        }
        var nativeRender = new LabelNode();
        var prefix = new InsnList();
        prefix.add(new VarInsnNode(Opcodes.ALOAD, 1));
        prefix.add(new VarInsnNode(Opcodes.FLOAD, 3));
        prefix.add(new VarInsnNode(Opcodes.ALOAD, 4));
        prefix.add(new VarInsnNode(Opcodes.ALOAD, 5));
        prefix.add(new MethodInsnNode(Opcodes.INVOKESTATIC, BALL, 'render', '(' + BULLET + 'F' + POSE + BUFFERS + ')Z', false));
        prefix.add(new JumpInsnNode(Opcodes.IFEQ, nativeRender));
        prefix.add(new InsnNode(Opcodes.RETURN));
        prefix.add(nativeRender);
        method.instructions.insert(prefix);
        method.maxStack = Math.max(method.maxStack, 4);
        return node;
    }
    throw new Error('Shield Cannon: unsupported TaCZ projectile render entry');
}

function initializeCoreMod() {
    return {
        shield_projectile: {
            target: { type: 'CLASS', name: 'com.tacz.guns.client.renderer.entity.EntityBulletRenderer' },
            transformer: replaceShieldProjectile
        }
    };
}
