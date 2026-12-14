package cn.ssjjshield.client;

import cn.ssjjcompat.photon.HeldPhoton;
import cn.ssjjcompat.photon.ShieldWorldEffects;
import cn.ssjjdimension.client.DimensionEffectRenderType;
import cn.ssjjshield.skill.ShieldBarrier;
import cn.ssjjshield.skill.ShieldBeacon;
import cn.ssjjshield.skill.ShieldDeployment;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Quaternionf;

@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ShieldSkillRenderers {
    private static final Uv FULL = new Uv(0, 0, 1, 1);
    private static final BeaconArt BASE_BEACON = BeaconArt.from("");
    private static final Map<String, BeaconArt> BEACONS = Map.of(
        "gamer", BeaconArt.from("gamer/"),
        "rock", BeaconArt.from("rock/"),
        "ship", BeaconArt.from("ship/"));

    private ShieldSkillRenderers() {}

    @SubscribeEvent
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ShieldDeployment.BEACON.get(), BeaconRenderer::new);
        event.registerEntityRenderer(ShieldDeployment.BARRIER.get(), BarrierRenderer::new);
    }

    private static ResourceLocation texture(String path) {
        return new ResourceLocation("ssjj_shield", "textures/skill/" + path + ".png");
    }

    private static VertexConsumer buffer(MultiBufferSource buffers, ResourceLocation texture) {
        return buffers.getBuffer(ShieldWorldEffects.glow(texture));
    }

    private record BeaconArt(ResourceLocation glow, ResourceLocation bolt, ResourceLocation star) {
        static BeaconArt from(String skin) {
            String folder = "beacon/" + skin;
            return new BeaconArt(texture(folder + "glow"), texture(folder + "bolt"), texture(folder + "star"));
        }
    }

    private record Uv(float left, float top, float right, float bottom) {
        static Uv frame(int frame, int columns, int rows) {
            float inset = .5f / 128;
            int column = frame % columns, row = frame / columns;
            return new Uv(column / (float) columns + inset, row / (float) rows + inset,
                (column + 1) / (float) columns - inset, (row + 1) / (float) rows - inset);
        }
    }

    private static final class BarrierRenderer extends EntityRenderer<ShieldBarrier> {
        BarrierRenderer(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        public ResourceLocation getTextureLocation(ShieldBarrier shield) {
            return ShieldBarrierEffects.ground(shield.skin());
        }

        @Override
        public void render(ShieldBarrier shield, float yaw, float partialTick, PoseStack pose,
                           MultiBufferSource buffers, int light) {
            if (HeldPhoton.dropShadowBody()) return;
            float age = shield.tickCount + partialTick;
            float opacity = Mth.clamp(shield.lifetimeTicks() / 10f, 0, 1);
            if (opacity <= 0) return;
            var player = Minecraft.getInstance().player;
            boolean friendly = player != null && shield.isOwnedBy(player.getUUID());
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(-shield.getYRot()));
            if (friendly) drawProjection(shield, pose, buffers, opacity);
            ShieldBarrierEffects.draw(shield, friendly, age, opacity, entityRenderDispatcher.cameraOrientation(), pose, buffers);
            pose.popPose();
        }

        private void drawProjection(ShieldBarrier shield, PoseStack pose, MultiBufferSource buffers, float opacity) {
            var reflection = buffers.getBuffer(DimensionEffectRenderType.of(ShieldBarrierEffects.ground(shield.skin())));
            // The yellow source reflection has about half the peak alpha of the
            // blue original. Match their readable floor luminance while using
            // each skin's own texture and leaving the interior translucent.
            ProtectionProjection.draw(reflection, pose.last(), opacity * (shield.skin().equals("gamer") ? .76f : .40f));
        }
    }

    /** The floating shadow and the collision test use the same shield-local rectangle. */
    private static final class ProtectionProjection {
        private static final float EDGE = .19f;
        private static final float[] WIDTH = {-ShieldBarrier.HALF_WIDTH, -ShieldBarrier.HALF_WIDTH + EDGE,
            ShieldBarrier.HALF_WIDTH - EDGE, ShieldBarrier.HALF_WIDTH};
        private static final float[] DEPTH = {(float) -ShieldBarrier.PROTECTION_DEPTH,
            (float) -ShieldBarrier.PROTECTION_DEPTH + EDGE, 0};

        static void draw(VertexConsumer target, PoseStack.Pose pose, float opacity) {
            for (int x = 0; x < WIDTH.length - 1; x++) {
                for (int z = 0; z < DEPTH.length - 1; z++) {
                    projectVertex(target, pose, x, z + 1, opacity);
                    projectVertex(target, pose, x + 1, z + 1, opacity);
                    projectVertex(target, pose, x + 1, z, opacity);
                    projectVertex(target, pose, x, z, opacity);
                }
            }
        }

        private static void projectVertex(VertexConsumer target, PoseStack.Pose pose, int x, int z, float opacity) {
            float fade = x == 0 || x == WIDTH.length - 1 || z == 0 ? .86f : 1;
            float depth = (DEPTH[z] - DEPTH[0]) / -DEPTH[0];
            float across = (WIDTH[x] - WIDTH[0]) / (2 * ShieldBarrier.HALF_WIDTH);
            // Use the visible centre of the original reflection gradient across
            // the entire protected footprint. Its transparent padding otherwise
            // hides the real boundary from the player on both sides and the rear.
            float u = Mth.lerp(across, .23f, .77f);
            float v = Mth.lerp(depth, .24f, .0f);
            target.vertex(pose.pose(), WIDTH[x], 0, DEPTH[z]).color(1f, 1f, 1f, opacity * fade)
                .uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(pose.normal(), 0, 1, 0).endVertex();
        }
    }

    private static final class BeaconRenderer extends EntityRenderer<ShieldBeacon> {
        BeaconRenderer(EntityRendererProvider.Context context) {
            super(context);
        }

        @Override
        public ResourceLocation getTextureLocation(ShieldBeacon beacon) {
            return art(beacon).glow();
        }

        private static BeaconArt art(ShieldBeacon beacon) {
            return BEACONS.getOrDefault(beacon.skin(), BASE_BEACON);
        }

        @Override
        public void render(ShieldBeacon beacon, float yaw, float partialTick, PoseStack pose,
                           MultiBufferSource buffers, int light) {
            if (HeldPhoton.dropShadowBody()) return;
            float age = beacon.tickCount + partialTick;
            Vec3 velocity = beacon.getDeltaMovement();
            Vec3 flight = velocity.lengthSqr() > 1e-5 ? velocity.normalize() : beacon.getLookAngle();
            var camera = entityRenderDispatcher.cameraOrientation();
            var art = art(beacon);
            float length = Mth.clamp(age * .27f, .14f, .76f);
            pose.pushPose();
            pose.mulPose(new Quaternionf().rotationTo(0, 1, 0, (float) flight.x, (float) flight.y, (float) flight.z));
            var bolt = buffer(buffers, art.bolt());
            rectangle(bolt, pose, -.16f, -length, .16f, .11f, FULL, .79f);
            pose.mulPose(Axis.YP.rotationDegrees(90));
            rectangle(bolt, pose, -.16f, -length, .16f, .11f, FULL, .67f);
            pose.popPose();

            pose.pushPose();
            pose.mulPose(camera);
            float pulse = .27f + .035f * Mth.sin(age * 1.2f);
            rectangle(buffer(buffers, art.glow()), pose, -pulse, -pulse, pulse, pulse, FULL, .83f);
            pose.popPose();

            var stars = buffer(buffers, art.star());
            for (int dot = 1; dot <= 2; dot++) {
                float distance = length * dot / 2.3f;
                float radius = .125f - dot * .025f;
                pose.pushPose();
                pose.translate(-flight.x * distance, -flight.y * distance, -flight.z * distance);
                pose.mulPose(camera);
                rectangle(stars, pose, -radius, -radius, radius, radius, FULL, .76f - dot * .19f);
                pose.popPose();
            }
        }
    }

    private static void rectangle(VertexConsumer buffer, PoseStack stack, float left, float bottom, float right,
                                  float top, Uv uv, float opacity) {
        rectangle(buffer, stack, left, bottom, right, top, uv, opacity, 1, 1);
    }

    private static void rectangle(VertexConsumer buffer, PoseStack stack, float left, float bottom, float right,
                                  float top, Uv uv, float opacity, float green, float blue) {
        var pose = stack.last();
        vertex(buffer, pose, left, bottom, uv.left, uv.bottom, opacity, green, blue);
        vertex(buffer, pose, right, bottom, uv.right, uv.bottom, opacity, green, blue);
        vertex(buffer, pose, right, top, uv.right, uv.top, opacity, green, blue);
        vertex(buffer, pose, left, top, uv.left, uv.top, opacity, green, blue);
    }

    private static void vertex(VertexConsumer buffer, PoseStack.Pose pose, float x, float y, float u, float v,
                               float opacity, float green, float blue) {
        buffer.vertex(pose.pose(), x, y, 0).color(1f, green, blue, opacity).uv(u, v)
            .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
            .normal(pose.normal(), 0, 0, 1).endVertex();
    }
}
