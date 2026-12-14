package cn.punishmenteye;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.TreeSet;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;

final class SkinVisuals {
    // Compilation declarations. Only renderEffects is transplanted.
    private static final MultiBufferSource.BufferSource BUFFERS = null;
    private static ResourceLocation texture(String name) {
        throw new UnsupportedOperationException();
    }

    private static void renderEffects(MuzzleGeometry.Definition definition, PoseStack pose, int overlay, float age) {
        if (definition == null) return;
        var layers = new TreeSet<Integer>();
        if (definition.passes != null) {
            for (var pass : definition.passes) layers.add(pass.layer);
        }
        if (definition.emitters != null) {
            for (var emitter : definition.emitters) layers.add(emitter.layer);
        }
        for (int layer : layers) {
            if (definition.passes != null) {
                for (var pass : definition.passes) {
                    if (pass.layer != layer) continue;
                    var type = MuzzleRenderTypes.layer(texture(pass.texture), pass.blend);
                    MuzzleGeometry.render(pass, pose, BUFFERS.getBuffer(type), age, overlay);
                }
            }
            if (definition.emitters != null) {
                for (var emitter : definition.emitters) {
                    if (emitter.layer != layer) continue;
                    var type = MuzzleRenderTypes.layer(texture(emitter.texture), emitter.blend);
                    MuzzleParticles.renderEffect(emitter, pose, BUFFERS.getBuffer(type), age, overlay);
                }
            }
            BUFFERS.endBatch();
        }
    }
}
