package cn.ssjjshield.client;

import cn.ssjjcompat.photon.HeldPhoton;
import cn.ssjjcompat.photon.ShieldWorldEffects;
import cn.ssjjdimension.client.DimensionEffectRenderType;
import cn.ssjjdimension.client.DimensionParticles;
import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import com.tacz.guns.entity.EntityKineticBullet;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Original moving-particle prefabs selected by the native projectile's saved display identity. */
@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ShieldEnergyBall {
    private static final String NAMESPACE = "ssjj_shield";
    private static final String DIRECTORY = "effects/projectile";
    private static final String TEXTURES = NAMESPACE + ":textures/entity/projectile/";
    private static final ResourceLocation AMMO = id("shield_energy_cell");
    private static final Gson GSON = new Gson();
    private static final List<String> GUNS = List.of("shield_cannon", "shield_cannon1", "shield_cannon2");
    private static final List<String> SKINS = List.of("base", "gamer", "rock", "ship");
    private static volatile Map<String, List<Track>> profiles = Map.of();
    private static volatile Map<String, Atlas> atlases = Map.of();

    private record Loop(float delay, float prewarm) {}
    private record Art(Map<String, Atlas> atlases, Map<String, Map<String, Loop>> loops) {}
    private record Track(DimensionParticles.Data effect, float offset) {}
    private record Material(String texture, boolean additive) {}
    private record Atlas(int columns, int rows, int width, int height) {
        float[] rect(float[] key) {
            int frame = Math.floorMod(Math.round(key[2] * columns + key[3] * rows * columns), rows * columns);
            int column = frame % columns, row = frame / columns;
            float left = (Math.round((float) column * width / columns) + .5f) / width;
            float right = (Math.round((float) (column + 1) * width / columns) - .5f) / width;
            float top = (Math.round((float) row * height / rows) + .5f) / height;
            float bottom = (Math.round((float) (row + 1) * height / rows) - .5f) / height;
            return new float[]{right - left, bottom - top, left, top};
        }
    }

    private ShieldEnergyBall() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.tryBuild(NAMESPACE, path);
    }

    static boolean eligible(ResourceLocation ammoId, ResourceLocation gunId) {
        return AMMO.equals(ammoId) && gunId != null && NAMESPACE.equals(gunId.getNamespace())
            && GUNS.contains(gunId.getPath());
    }

    public static String profileKey(ResourceLocation gun, ResourceLocation display) {
        if (!eligible(AMMO, gun)) return "";
        for (String skin : SKINS) {
            if (!skin.equals("base") && id(gun.getPath() + "_" + skin + "_display").equals(display)) {
                return gun.getPath() + "_" + skin;
            }
        }
        return gun.getPath() + "_base";
    }

    public static boolean hasProfile(ResourceLocation gun, ResourceLocation display) {
        return profiles.containsKey(profileKey(gun, display));
    }

    @SubscribeEvent
    public static void register(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) ShieldEnergyBall::reload);
    }

    private static void reload(ResourceManager manager) {
        try {
            Art art = read(manager, id("effects/projectile-art.json"), Art.class);
            for (var entry : art.atlases().entrySet()) {
                var atlas = entry.getValue();
                if (atlas.columns < 1 || atlas.rows < 1 || atlas.width < atlas.columns * 2 || atlas.height < atlas.rows * 2) {
                    throw new IllegalArgumentException("Invalid projectile sprite grid " + entry.getKey());
                }
            }
            var loaded = new LinkedHashMap<String, List<Track>>();
            for (String gun : GUNS) {
                for (String skin : SKINS) {
                    var key = gun + "_" + skin;
                    var data = read(manager, id(DIRECTORY + "/" + key + ".json"), DimensionParticles.Data.class);
                    DimensionParticles.validate(data, NAMESPACE + ":" + gun, "shield_projectile", TEXTURES);
                    for (var emitter : data.emitters) {
                        if (manager.getResource(ResourceLocation.tryParse(emitter.texture)).isEmpty()) {
                            throw new IllegalArgumentException("Missing native projectile texture " + emitter.texture);
                        }
                    }
                    loaded.put(key, tracks(data, art.loops().getOrDefault(key, Map.of())));
                }
            }
            atlases = Map.copyOf(art.atlases());
            profiles = Map.copyOf(loaded);
            LogUtils.getLogger().info("Loaded {} original Shield Cannon projectile profiles", profiles.size());
        } catch (Exception failure) {
            atlases = Map.of();
            profiles = Map.of();
            LogUtils.getLogger().error("Cannot load original Shield Cannon projectiles", failure);
        }
    }

    private static <T> T read(ResourceManager manager, ResourceLocation id, Class<T> type) throws java.io.IOException {
        try (var reader = new InputStreamReader(manager.open(id), StandardCharsets.UTF_8)) {
            return GSON.fromJson(reader, type);
        }
    }

    private static List<Track> tracks(DimensionParticles.Data data, Map<String, Loop> loops) {
        var result = new ArrayList<Track>();
        // The Rock and Starship moving prefabs start with a short electric ring,
        // then introduce two bright center emitters at 0.15 seconds. The
        // Minecraft projectile begins visible at the muzzle, so start the
        // original effect at the source time when its central light is born.
        float startPhase = 0;
        for (var emitter : data.emitters) {
            if ("xiaoshi".equals(emitter.name) && emitter.particles.length > 0
                && emitter.particles[0].birth > 0.1f) {
                startPhase = emitter.particles[0].birth;
                break;
            }
        }
        for (var emitter : data.emitters) {
            Loop loop = loops.get(emitter.name);
            if (loop == null) {
                result.add(new Track(singleEmitter(emitter), startPhase));
                continue;
            }
            // Each source particle recurs at its own lifetime and repeat interval.
            // Its configured initial birth and prewarm are independent from the common carrier.
            for (var particle : emitter.particles) {
                var track = new DimensionParticles.Emitter();
                track.name = emitter.name;
                track.texture = emitter.texture;
                track.render = emitter.render;
                track.mode = emitter.mode;
                track.geometry = emitter.geometry;
                track.billboard_axis = emitter.billboard_axis;
                track.duration = particle.life + Math.max(0, loop.delay);
                var instance = new DimensionParticles.Particle();
                instance.birth = 0;
                instance.life = particle.life;
                instance.frames = particle.frames;
                track.particles = new DimensionParticles.Particle[]{instance};
                result.add(new Track(singleEmitter(track), startPhase + loop.prewarm - particle.birth));
            }
        }
        return List.copyOf(result);
    }

    private static DimensionParticles.Data singleEmitter(DimensionParticles.Emitter emitter) {
        var data = new DimensionParticles.Data();
        data.emitters = new DimensionParticles.Emitter[]{emitter};
        return data;
    }

    public static boolean render(EntityKineticBullet bullet, float partialTick, PoseStack pose, MultiBufferSource buffers) {
        var gun = bullet.getGunId();
        if (!eligible(bullet.getAmmoId(), gun)) return false;
        var tracks = profiles.get(profileKey(gun, bullet.getGunDisplayId()));
        if (tracks == null) return false;
        if (HeldPhoton.dropShadowBody()) return true;
        Vec3 velocity = bullet.getDeltaMovement().normalize();
        if (velocity.lengthSqr() < 1e-8) velocity = bullet.getLookAngle();
        var orientation = new Quaternionf().rotationTo(0, 0, 1,
            (float) velocity.x, (float) velocity.y, (float) velocity.z);
        var localCamera = new Quaternionf(orientation).invert()
            .mul(Minecraft.getInstance().getEntityRenderDispatcher().cameraOrientation());
        var right = localCamera.transform(new Vector3f(1, 0, 0));
        var up = localCamera.transform(new Vector3f(0, 1, 0));
        float age = (bullet.tickCount + partialTick) / 20f;
        var groups = new LinkedHashMap<Material, List<DimensionParticles.Batch>>();
        for (var track : tracks) {
            for (var batch : DimensionParticles.sample(track.effect, age + track.offset, right, up)) {
                var material = new Material(batch.texture(), "additive".equals(batch.render()));
                groups.computeIfAbsent(material, ignored -> new ArrayList<>()).add(batch);
            }
        }
        pose.pushPose();
        try {
            pose.mulPose(orientation);
            for (var entry : groups.entrySet()) {
                var material = entry.getKey();
                var texture = ResourceLocation.tryParse(material.texture);
                var buffer = buffers.getBuffer(material.additive ? ShieldWorldEffects.glow(texture)
                    : DimensionEffectRenderType.of(texture, false));
                for (var batch : entry.getValue()) emit(buffer, pose.last(), batch, atlases.get(material.texture));
            }
        } finally {
            pose.popPose();
        }
        return true;
    }

    private static void emit(VertexConsumer target, PoseStack.Pose pose, DimensionParticles.Batch batch, Atlas atlas) {
        var mesh = batch.mesh();
        var color = batch.color();
        var key = batch.uvST();
        var uv = atlas == null ? new float[]{key[0], key[1], key[2], -key[3]} : atlas.rect(key);
        for (int[] face : mesh.triangles) {
            for (int corner = 0; corner < 4; corner++) {
                int index = face[Math.min(corner, 2)];
                var point = mesh.positions[index];
                var coordinate = mesh.uv[index];
                float u = atlas == null ? coordinate[0] : Math.max(0, Math.min(1, coordinate[0]));
                float v = atlas == null ? coordinate[1] : Math.max(0, Math.min(1, coordinate[1]));
                target.vertex(pose.pose(), point[0], point[1], point[2])
                    .color(color[0], color[1], color[2], color[3])
                    .uv(u * uv[0] + uv[2], v * uv[1] + uv[3])
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                    .normal(pose.normal(), 0, 0, 1).endVertex();
            }
        }
    }
}
