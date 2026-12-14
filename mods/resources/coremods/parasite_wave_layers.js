var WOp = Java.type('org.objectweb.asm.Opcodes');
var WCall = Java.type('org.objectweb.asm.tree.MethodInsnNode');
var WAVE = 'cn/ssjjcompat/photon/ParasiteWavePass';
function initializeCoreMod() {
    return {
        // After the main view, before the HUD. Do not depend on a visible GUI or on a hand event.
        'parasite_finish_frame': {target:{type:'CLASS',name:'net.minecraft.client.renderer.GameRenderer'},
            transformer:function(node) {
                var count=0;
                for each(var method in node.methods) {
                    if(method.desc!=='(FJZ)V')continue;
                    for each(var call in method.instructions.toArray()) {
                        if(!(call instanceof WCall)||call.owner!==node.name||
                            call.desc!=='(FJLcom/mojang/blaze3d/vertex/PoseStack;)V')continue;
                        method.instructions.insert(call,new WCall(WOp.INVOKESTATIC,WAVE,'finish','()V',false));
                        count++;
                    }
                }
                if(count!==1)throw new Error('Unexpected GameRenderer level invocation count: '+count);
                return node;
            }},
        'parasite_marker_text': {target:{type:'CLASS',name:'cn.ssjjparasite2.client.ParasiteDestructionClient'},
            transformer:function(node) {
                var count=0;
                for each(var method in node.methods) {
                    if(method.name!=='renderDestructionMarkers')continue;
                    for each(var call in method.instructions.toArray()) {
                        if(call instanceof WCall && call.owner===node.name && call.name==='drawLabel') {
                            call.owner=WAVE;
                            call.name='label';
                            count++;
                        }
                    }
                }
                if(count!==1)throw new Error('Unexpected Parasite marker layout: '+count);
                return node;
            }},
        // Only impact geometry. Body, muzzle and through-wall icons keep their existing passes.
        'parasite_impact_fog': {target:{type:'CLASS',name:'cn.ssjjparasite2.client.ParasiteEffectsClient'},
            transformer:function(node) {
                var count=0;
                for each(var method in node.methods) {
                    if(method.name!=='world')continue;
                    for each(var call in method.instructions.toArray()) {
                        if(call instanceof WCall && call.owner===node.name && call.name==='draw') {
                            call.owner=WAVE;
                            call.name='impact';
                            count++;
                        }
                    }
                }
                if(count!==1)throw new Error('Unexpected Parasite impact layout: '+count);
                return node;
            }}
    };
}
