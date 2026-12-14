package cn.ssjjshield.client;

import cn.ssjjcompat.photon.ShieldWorldEffects;
import cn.ssjjdimension.client.DimensionParticles;
import cn.ssjjshield.skill.ShieldBarrier;
import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Renders the original shield prefab's mesh strips, gradients, and animated particles. */
@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ShieldBarrierEffects {
    private static final String NAMESPACE = "ssjj_shield";
    private static final String DIRECTORY = "effects/barrier";
    private static final String TEXTURES = NAMESPACE + ":textures/skill/source_barrier/";
    private static final Gson GSON = new Gson();
    private static final List<String> SKINS = List.of("base", "gamer", "ship", "rock");
    private static final List<String> RELATIONS = List.of("friendly", "foreign");
    private static final float WIDTH_SCALE = (2 * ShieldBarrier.HALF_WIDTH) / 4.44f;
    private static final float HEIGHT_SCALE = ShieldBarrier.HEIGHT / 3.48f;
    private static volatile Map<String, List<Track>> profiles = Map.of();
    private static volatile Art art = new Art(Map.of(), Map.of(), Map.of());

    private record Atlas(int columns, int rows, int width, int height) {
        float[] rect(float[] key) {
            int frame = Math.floorMod(Math.round(key[2] * columns + key[3] * rows * columns), rows * columns);
            int column = frame % columns;
            // The extracted texture's origin is the top-left, whereas the Unity
            // source advances sprite rows from its bottom-left UV origin.
            int row = rows - 1 - frame / columns;
            float left = (Math.round((float) column * width / columns) + .5f) / width;
            float right = (Math.round((float) (column + 1) * width / columns) - .5f) / width;
            float top = (Math.round((float) row * height / rows) + .5f) / height;
            float bottom = (Math.round((float) (row + 1) * height / rows) - .5f) / height;
            return new float[]{right - left, bottom - top, left, top};
        }
    }

    private record Art(Map<String, Atlas> atlases, Map<String, String> grounds,
                       Map<String, Map<String, Float>> loops) {}

    private record Track(DimensionParticles.Data data, float birth) {}

    private ShieldBarrierEffects() {}

    @SubscribeEvent
    public static void register(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) ShieldBarrierEffects::reload);
    }

    private static void reload(ResourceManager manager) {
        var loaded = new LinkedHashMap<String, DimensionParticles.Data>();
        for (String skin : SKINS) {
            for (String relation : RELATIONS) {
                var key = skin + "_" + relation;
                var id = ResourceLocation.tryBuild(NAMESPACE, DIRECTORY + "/" + key + ".json");
                try (var reader = new InputStreamReader(manager.open(id), StandardCharsets.UTF_8)) {
                    var profile = GSON.fromJson(reader, DimensionParticles.Data.class);
                    DimensionParticles.validate(profile, NAMESPACE + ":" + key, "shield_barrier", TEXTURES);
                    for (var emitter : profile.emitters) {
                        if (manager.getResource(ResourceLocation.tryParse(emitter.texture)).isEmpty()) {
                            throw new IllegalArgumentException("Missing original shield texture " + emitter.texture);
                        }
                    }
                    loaded.put(key, profile);
                } catch (Exception failure) {
                    LogUtils.getLogger().error("Cannot load Shield Cannon barrier profile " + key, failure);
                }
            }
        }
        var manifest = ResourceLocation.tryBuild(NAMESPACE, "effects/barrier-art.json");
        try (var reader = new InputStreamReader(manager.open(manifest), StandardCharsets.UTF_8)) {
            var parsed = GSON.fromJson(reader, Art.class);
            parsed.atlases().forEach((texture, atlas) -> {
                if (atlas.columns < 1 || atlas.rows < 1 || atlas.width < atlas.columns * 2 || atlas.height < atlas.rows * 2) {
                    throw new IllegalArgumentException("Invalid shield atlas " + texture);
                }
            });
            parsed.grounds().values().forEach(texture -> {
                if (!texture.startsWith(TEXTURES) || manager.getResource(ResourceLocation.tryParse(texture)).isEmpty()) {
                    throw new IllegalArgumentException("Missing shield reflection texture " + texture);
                }
            });
            art = parsed;
        } catch (Exception failure) {
            art = new Art(Map.of(), Map.of(), Map.of());
            LogUtils.getLogger().error("Cannot load Shield Cannon barrier art", failure);
        }
        var tracks = new LinkedHashMap<String, List<Track>>();
        loaded.forEach((key, profile) -> tracks.put(key, tracks(profile, art.loops().getOrDefault(key, Map.of()))));
        profiles = Map.copyOf(tracks);
        LogUtils.getLogger().info("Loaded {} original Shield Cannon barrier profiles", profiles.size());
    }

    private static List<Track> tracks(DimensionParticles.Data profile, Map<String, Float> loops) {
        var result = new ArrayList<Track>();
        for (var emitter : profile.emitters) {
            Float wait = loops.get(emitter.name);
            if (wait == null) {
                result.add(new Track(singleEmitter(emitter), 0));
                continue;
            }
            // In the supplied looped prefab, each particle begins at its own source
            // birth curve and restarts at the end of its lifetime plus nextTime.
            // The common emitter period would discard most of the emitted particles
            // for three seconds at a time and leave the mature shield almost empty.
            for (var particle : emitter.particles) {
                var loop = new DimensionParticles.Emitter();
                loop.name = emitter.name;
                loop.texture = emitter.texture;
                loop.mode = emitter.mode;
                loop.render = emitter.render;
                loop.geometry = emitter.geometry;
                loop.billboard_axis = emitter.billboard_axis;
                loop.duration = particle.life + Math.max(0, wait);
                var instance = new DimensionParticles.Particle();
                instance.birth = 0;
                instance.life = particle.life;
                instance.frames = particle.frames;
                loop.particles = new DimensionParticles.Particle[]{instance};
                result.add(new Track(singleEmitter(loop), particle.birth));
            }
        }
        return List.copyOf(result);
    }

    private static DimensionParticles.Data singleEmitter(DimensionParticles.Emitter emitter) {
        var data = new DimensionParticles.Data();
        data.emitters = new DimensionParticles.Emitter[]{emitter};
        return data;
    }

    private static String key(String skin, boolean friendly) {
        return (SKINS.contains(skin) ? skin : "base") + (friendly ? "_friendly" : "_foreign");
    }

    public static boolean hasProfile(String skin, boolean friendly) {
        return profiles.containsKey(key(skin, friendly));
    }

    public static ResourceLocation ground(String skin) {
        return ResourceLocation.tryParse(art.grounds().getOrDefault(key(skin, true),
            NAMESPACE + ":textures/skill/barrier/blue/face.png"));
    }

    static void draw(ShieldBarrier shield, boolean friendly, float age, float opacity, Quaternionf camera,
                     PoseStack pose, MultiBufferSource buffers) {
        var tracks = profiles.get(key(shield.skin(), friendly));
        if (tracks == null) return;
        var localCamera = Axis.YP.rotationDegrees(shield.getYRot()).mul(camera);
        var right = localCamera.transform(new Vector3f(1, 0, 0));
        var up = localCamera.transform(new Vector3f(0, 1, 0));
        var groups = new LinkedHashMap<String, List<DimensionParticles.Batch>>();
        for (var track : tracks) {
            for (var batch : DimensionParticles.sample(track.data(), age / 20f - track.birth(), right, up)) {
                groups.computeIfAbsent(batch.texture(), ignored -> new ArrayList<>()).add(batch);
            }
        }
        var matrix = pose.last();
        float offsetX = shield.skin().equals("base") ? .054f : 0f;
        for (var entry : groups.entrySet()) {
            var atlas = art.atlases().get(entry.getKey());
            var texture = ResourceLocation.tryParse(entry.getKey());
            var buffer = buffers.getBuffer(ShieldWorldEffects.glow(texture));
            for (var batch : entry.getValue()) {
                emit(buffer, matrix, batch, atlas, opacity, offsetX);
            }
        }
    }

    private static void emit(VertexConsumer target, PoseStack.Pose pose, DimensionParticles.Batch batch,
                             Atlas atlas, float opacity, float offsetX) {
        var mesh = batch.mesh();
        var color = batch.color();
        var key = batch.uvST();
        var uv = atlas == null ? new float[]{key[0], key[1], key[2], -key[3]} : atlas.rect(key);
        for (int[] face : mesh.triangles) {
            // The shared effect RenderType consumes quads. Repeat each triangle's final
            // vertex rather than replacing the supplied UV topology with four rectangles.
            for (int corner = 0; corner < 4; corner++) {
                int index = face[Math.min(corner, 2)];
                var point = mesh.positions[index];
                var coordinate = mesh.uv[index];
                float u = atlas == null ? coordinate[0] : Math.max(0, Math.min(1, coordinate[0]));
                float v = atlas == null ? coordinate[1] : Math.max(0, Math.min(1, coordinate[1]));
                target.vertex(pose.pose(), (point[0] - offsetX) * WIDTH_SCALE, point[1] * HEIGHT_SCALE, point[2])
                    .color(color[0], color[1], color[2], color[3] * opacity)
                    .uv(u * uv[0] + uv[2], v * uv[1] + uv[3])
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                    .normal(pose.normal(), 0, 0, 1).endVertex();
            }
        }
    }
}
