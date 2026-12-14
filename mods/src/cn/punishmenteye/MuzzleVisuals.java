package cn.punishmenteye;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;

final class MuzzleVisuals {
    // These fields belong to the published runtime. Only renderEffects is transplanted.
    private static MuzzleGeometry.Definition definition;
    private static final MultiBufferSource.BufferSource BUFFERS = null;

    public static void renderEffects(PoseStack pose, int overlay, float age) {
        if (definition == null) return;
        for (int layer = 1; layer <= 2; layer++) {
            for (var pass : definition.passes) {
                if (pass.layer != layer) continue;
                var texture = new ResourceLocation("eyeofpunishment", "textures/fx/" + pass.texture + ".png");
                var type = MuzzleRenderTypes.layer(texture, pass.blend);
                MuzzleGeometry.render(pass, pose, BUFFERS.getBuffer(type), age, overlay);
            }
            if (definition.emitters != null) {
                for (var emitter : definition.emitters) {
                    if (emitter.layer != layer) continue;
                    var texture = new ResourceLocation("eyeofpunishment", "textures/fx/" + emitter.texture + ".png");
                    var type = MuzzleRenderTypes.layer(texture, emitter.blend);
                    MuzzleParticles.renderEffect(emitter, pose, BUFFERS.getBuffer(type), age, overlay);
                }
            }
            // This immediate buffer submits the prior RenderType when the type changes.
            // Keep the explicit boundary between the two original layers.
            BUFFERS.endBatch();
        }
    }
}
