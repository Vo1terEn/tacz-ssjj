package cn.ssjjshield.client;

import cn.ssjjcompat.photon.HeldPhoton;
import cn.ssjjdimension.client.DimensionEffectRenderType;
import cn.ssjjdimension.client.DimensionParticles;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.model.FunctionalBedrockPart;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** Keeps Shield Cannon body sprites in their own cells while reusing the source particle sampler. */
@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ShieldBodyEffects {
    private static final String NAMESPACE = "ssjj_shield";
    private static final String DIRECTORY = "effects/body";
    private static final String BONE = "WeaponAnchor";
    private static final Gson GSON = new Gson();
    private static final long START = System.nanoTime();
    private static Map<String, DimensionParticles.Data> profiles = Map.of();
    private static Map<String, Atlas> atlases = Map.of();
    private static final String GAMER_TAIL = NAMESPACE + ":textures/effects/body/aee4f9e874f5f9f8dd31.png";
    private static List<ScreenTail> screenTails = List.of();

    private record Atlas(int columns, int rows, int width, int height) {
        float[] rect(float[] key) {
            // A row transition interpolates both UV offsets. Recover one frame index
            // so the last cell in a row cannot jump through intermediate columns.
            int frame = Math.floorMod(Math.round(key[2] * columns + key[3] * rows * columns), rows * columns);
            int column = frame % columns;
            // The extracted PNG atlases retain the original top-to-bottom
            // frame order. Index rows in PNG coordinates after converting
            // the source frame number.
            int row = frame / columns;
            float left = (Math.round((float) column * width / columns) + .5f) / width;
            float right = (Math.round((float) (column + 1) * width / columns) - .5f) / width;
            float top = (Math.round((float) row * height / rows) + .5f) / height;
            float bottom = (Math.round((float) (row + 1) * height / rows) - .5f) / height;
            return new float[]{right - left, bottom - top, left, top};
        }
    }

    private record Material(String texture, boolean additive) {}

    private ShieldBodyEffects() {}

    @SubscribeEvent
    public static void register(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) ShieldBodyEffects::reload);
    }

    private static void reload(ResourceManager manager) {
        var loaded = new LinkedHashMap<String, DimensionParticles.Data>();
        var entries = manager.listResources(DIRECTORY,
            id -> id.getNamespace().equals(NAMESPACE) && id.getPath().endsWith(".json"));
        for (var entry : entries.entrySet()) {
            try (var reader = new InputStreamReader(entry.getValue().open(), StandardCharsets.UTF_8)) {
                var profile = GSON.fromJson(reader, DimensionParticles.Data.class);
                String path = entry.getKey().getPath();
                String key = path.substring(DIRECTORY.length() + 1, path.length() - 5);
                String[] parts = key.split("_");
                DimensionParticles.validate(profile, NAMESPACE + ":" + parts[0] + "_" + parts[1], BONE,
                    NAMESPACE + ":textures/effects/body/");
                for (var emitter : profile.emitters) {
                    if (manager.getResource(new ResourceLocation(emitter.texture)).isEmpty()) {
                        throw new IllegalArgumentException("Missing original body particle texture " + emitter.texture);
                    }
                }
                loaded.put(key, profile);
            } catch (Exception failure) {
                LogUtils.getLogger().error("Cannot load Shield Cannon body effects " + entry.getKey(), failure);
            }
        }
        profiles = Map.copyOf(loaded);
        var manifest = new ResourceLocation(NAMESPACE, "effects/body-atlases.json");
        try (var reader = new InputStreamReader(manager.open(manifest), StandardCharsets.UTF_8)) {
            var type = new TypeToken<Map<String, Atlas>>() {}.getType();
            Map<String, Atlas> layouts = GSON.fromJson(reader, type);
            layouts.forEach((key, atlas) -> {
                if (atlas.columns() < 1 || atlas.rows() < 1 || atlas.width() < atlas.columns() * 2
                    || atlas.height() < atlas.rows() * 2) throw new IllegalArgumentException("Invalid atlas " + key);
            });
            var namespaced = new LinkedHashMap<String, Atlas>();
            layouts.forEach((key, value) -> namespaced.put(NAMESPACE + ":" + key, value));
            atlases = Map.copyOf(namespaced);
        } catch (Exception failure) {
            atlases = Map.of();
            LogUtils.getLogger().error("Cannot load Shield Cannon body frame layouts", failure);
        }
        LogUtils.getLogger().info("Loaded {} Shield Cannon body effect profiles and {} frame grids", profiles.size(), atlases.size());
    }

    public static boolean hasProfile(String key) {
        return profiles.containsKey(key);
    }

    public static void bind(BedrockAnimatedModel model, String key) {
        if (!(model.getNode(BONE) instanceof FunctionalBedrockPart nativePart) || nativePart.functionalRenderer == null) {
            throw new IllegalStateException("Missing Shield Cannon source body callback for " + key);
        }
        var nativeRenderer = nativePart.functionalRenderer;
        model.setFunctionalRenderer(BONE, node -> {
            var body = nativeRenderer.apply(node);
            return (pose, consumer, context, light, overlay) -> {
                body.render(pose, consumer, context, light, overlay);
                var profile = profiles.get(key);
                if (profile != null && !HeldPhoton.dropShadowBody()) defer(model, pose, profile, context.firstPerson());
            };
        });
    }

    private static void defer(BedrockAnimatedModel model, PoseStack pose, DimensionParticles.Data profile,
                              boolean firstPerson) {
        var matrix = new Matrix4f(pose.last().pose());
        var normals = new Matrix3f(pose.last().normal());
        float time = (System.nanoTime() - START) / 1e9f;
        // TaCZ submits these delegates once the main gun texture has flushed.
        model.delegateRender((unused, consumer, context, light, overlay) -> {
            var inverse = new Matrix3f(matrix).invert();
            var right = inverse.transform(new Vector3f(1, 0, 0)).normalize();
            var up = inverse.transform(new Vector3f(0, 1, 0)).normalize();
            var camera = new Matrix4f(matrix).invert().transformPosition(new Vector3f());
            var groups = new LinkedHashMap<Material, List<DimensionParticles.Batch>>();
            for (var batch : DimensionParticles.sample(profile, time, right, up, camera)) {
                var material = new Material(batch.texture(), "additive".equals(batch.render()));
                groups.computeIfAbsent(material, ignored -> new ArrayList<>()).add(batch);
            }
            var buffers = HeldPhoton.bodyBuffers(Minecraft.getInstance().renderBuffers());
            List<DimensionParticles.Batch> foregroundTail = null;
            for (var entry : groups.entrySet()) {
                var material = entry.getKey();
                if (firstPerson && GAMER_TAIL.equals(material.texture())) {
                    foregroundTail = entry.getValue();
                }
                var type = DimensionEffectRenderType.of(new ResourceLocation(material.texture()), material.additive());
                var target = buffers.getBuffer(type);
                var atlas = atlases.get(material.texture());
                for (var batch : entry.getValue()) {
                    emit(target, matrix, normals, batch, atlas);
                    // The original Starship source material blooms the short
                    // arc core to white-blue. The retained source atlas is
                    // dark blue before additive compositing; reproduce its
                    // higher exposure without repainting the texture.
                    if (material.texture().contains("44f0e76a") || material.texture().contains("6419d4ac")) {
                        emit(target, matrix, normals, batch, atlas);
                    }
                }
                buffers.endBatch(type);
            }
            if (foregroundTail != null) {
                var atlas = atlases.get(GAMER_TAIL);
                var projection = new Matrix4f(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix());
                var visible = new ArrayList<ScreenTail>();
                for (var batch : foregroundTail) {
                    var trail = projectTail(matrix, projection, batch, atlas);
                    if (trail != null) visible.add(trail);
                }
                screenTails = List.copyOf(visible);
            }
        });
    }

    private record ScreenTail(Vector3f[] points, float[] uv, float[] color) {}

    private static ScreenTail projectTail(Matrix4f matrix, Matrix4f projection,
                                          DimensionParticles.Batch batch, Atlas atlas) {
        var points = batch.mesh().positions;
        if (points.length < 4) return null;
        var a = matrix.transformPosition(new Vector3f(points[0]));
        var b = matrix.transformPosition(new Vector3f(points[1]));
        var c = matrix.transformPosition(new Vector3f(points[2]));
        var d = matrix.transformPosition(new Vector3f(points[3]));
        var origin = new Vector3f(a).add(b).mul(.5f);
        var tip = new Vector3f(c).add(d).mul(.5f);
        var axis = tip.sub(origin);
        if (Math.abs(origin.z) < 1e-4f) return null;
        // Project the actual nozzle axis into its camera plane. The source
        // trail still follows the animated weapon's axis but does not cross
        // the first-person near plane along the obstructing block arm.
        var projected = new Vector3f(axis.x - origin.x * axis.z / origin.z,
            axis.y - origin.y * axis.z / origin.z, 0);
        if (projected.lengthSquared() < 1e-8f) return null;
        float depth = Math.abs(origin.z);
        float length = Math.max(depth * .10f, Math.min(depth * .33f, projected.length()));
        projected.normalize().mul(length);
        var edge = new Vector3f(-projected.y, projected.x, 0).normalize()
            .mul(Math.min(depth * .024f, a.distance(b) * .5f));
        var v0 = new Vector3f(origin).sub(edge);
        var v1 = new Vector3f(origin).add(edge);
        var v2 = new Vector3f(v1).add(projected);
        var v3 = new Vector3f(v0).add(projected);
        Vector3f[] screen = {v0, v1, v2, v3};
        for (var point : screen) {
            var clip = projection.transform(new Vector4f(point, 1));
            if (clip.w <= 1e-5f) return null;
            point.set(clip.x / clip.w, clip.y / clip.w, 0);
        }
        var key = batch.uvST();
        var uv = atlas == null ? new float[]{key[0], key[1], key[2], -key[3]} : atlas.rect(key);
        return new ScreenTail(screen, uv, batch.color());
    }

    /** Only the first-person center trail overlaps the block-shaped native forearm. */
    @Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT)
    public static final class Foreground {
        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void render(RenderGuiEvent.Pre event) {
            var trails = screenTails;
            screenTails = List.of();
            if (trails.isEmpty() || Minecraft.getInstance().player == null) return;
            var pose = event.getGuiGraphics().pose().last().pose();
            float width = event.getWindow().getGuiScaledWidth(), height = event.getWindow().getGuiScaledHeight();
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            RenderSystem.disableDepthTest();
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, ResourceLocation.tryParse(GAMER_TAIL));
            RenderSystem.setShaderColor(1, 1, 1, 1);
            try {
                var vertices = Tesselator.getInstance().getBuilder();
                vertices.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
                for (var trail : trails) {
                    float[] uv = trail.uv(), color = trail.color();
                    for (int repeat = 0; repeat < 2; repeat++) {
                        for (int i = 0; i < 4; i++) {
                            var p = trail.points()[i];
                            float u = (i == 1 || i == 2) ? 1 : 0;
                            float v = i < 2 ? .45f : 0;
                            vertices.vertex(pose, (p.x + 1) * width / 2, (1 - p.y) * height / 2, 0)
                                .uv(u * uv[0] + uv[2], v * uv[1] + uv[3])
                                .color(color[0], color[1], color[2], color[3]).endVertex();
                        }
                    }
                }
                BufferUploader.drawWithShader(vertices.end());
            } finally {
                RenderSystem.enableDepthTest();
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableBlend();
            }
        }
    }

    private static void emit(VertexConsumer target, Matrix4f matrix, Matrix3f normals,
                             DimensionParticles.Batch batch, Atlas atlas) {
        var mesh = batch.mesh();
        var color = batch.color();
        var key = batch.uvST();
        var uv = atlas == null ? new float[]{key[0], key[1], key[2], -key[3]} : atlas.rect(key);
        for (int[] face : mesh.triangles) {
            for (int corner = 0; corner < 4; corner++) {
                int vertex = face[Math.min(corner, 2)];
                var p = mesh.positions[vertex];
                var coordinate = mesh.uv[vertex];
                float u = atlas == null ? coordinate[0] : Math.max(0, Math.min(1, coordinate[0]));
                float v = atlas == null ? coordinate[1] : Math.max(0, Math.min(1, coordinate[1]));
                target.vertex(matrix, p[0], p[1], p[2]).color(color[0], color[1], color[2], color[3])
                    .uv(u * uv[0] + uv[2], v * uv[1] + uv[3])
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                    .normal(normals, 0, 0, 1).endVertex();
            }
        }
    }
}
