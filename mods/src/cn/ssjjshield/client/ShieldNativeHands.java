package cn.ssjjshield.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.model.FunctionalBedrockPart;
import com.tacz.guns.client.model.IFunctionalRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;

/** Fits the original held animation's forearm proportions to TaCZ's player-skin arm renderers. */
final class ShieldNativeHands {
    private static final float WIDTH_SCALE = 0.47f;
    private static final float LEFT_LENGTH_SCALE = 0.433f;
    // The square avatar palm is wider than the original curved grip.
    // Shorten it from its forward cap so the forearm keeps its rear anchor.
    private static final float RIGHT_LENGTH_SCALE = 0.335f;

    private ShieldNativeHands() {}

    static void install(BedrockAnimatedModel model) {
        install(model, "lefthand_pos", LEFT_LENGTH_SCALE, -0.03125);
        install(model, "righthand_pos", RIGHT_LENGTH_SCALE, 0.03125);
    }

    private static void install(BedrockAnimatedModel model, String name, float lengthScale, double slimCenterOffset) {
        if (!(model.getNode(name) instanceof FunctionalBedrockPart part) || part.functionalRenderer == null) {
            throw new IllegalArgumentException("Missing native Energy Defender arm anchor " + name);
        }
        var base = part.functionalRenderer;
        model.setFunctionalRenderer(name, node -> new ArmRenderer(base.apply(node), lengthScale, slimCenterOffset));
    }

    private record ArmRenderer(IFunctionalRenderer nativeArm, float lengthScale, double slimCenterOffset) implements IFunctionalRenderer {
        private void position(PoseStack pose) {
            pose.scale(WIDTH_SCALE, lengthScale, WIDTH_SCALE);
            var player = Minecraft.getInstance().player;
            if (player != null && "slim".equals(player.getModelName())) pose.translate(slimCenterOffset, 0, 0);
        }

        @Override
        public void render(PoseStack pose, VertexConsumer vertices, ItemDisplayContext context, int light, int overlay) {
            if (!context.firstPerson()) return;
            pose.pushPose();
            try {
                position(pose);
                nativeArm.render(pose, vertices, context, light, overlay);
            } finally {
                pose.popPose();
            }
        }

        @Override
        public void render(PoseStack pose, VertexConsumer vertices, ItemDisplayContext context, int light, int overlay,
                           MultiBufferSource buffers) {
            if (!context.firstPerson()) return;
            pose.pushPose();
            try {
                position(pose);
                nativeArm.render(pose, vertices, context, light, overlay, buffers);
            } finally {
                pose.popPose();
            }
        }
    }
}
