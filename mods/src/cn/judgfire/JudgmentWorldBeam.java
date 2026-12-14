package cn.judgfire;

import cn.ssjjcompat.photon.HeldPhoton;
import com.mojang.logging.LogUtils;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Draw the original link when a third-person or remote model omits its body delegate. */
@Mod.EventBusSubscriber(modid="eye_judgment_arsenal",value=Dist.CLIENT)
public final class JudgmentWorldBeam {
    private record Flash(JudgmentFlame.Shot shot, long born) {}
    private static final Map<Integer, Flash> flashes = new LinkedHashMap<>();
    private static final Set<Integer> drawn = new HashSet<>();
    private static final OriginalMotion.Frame REST = restPose();
    private static ClientLevel level;
    private static DefaultFlameEffects.Definition source, link;

    private JudgmentWorldBeam() {}

    private static OriginalMotion.Frame restPose() {
        float[][] matrices = new float[7][];
        Arrays.setAll(matrices, i -> new float[]{1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1});
        return new OriginalMotion.Frame(null, matrices);
    }

    static boolean stretch(DefaultFlameEffects.Emitter emitter) {
        return emitter.mouthOnly && !"native_line106_glow_0024".equals(emitter.name);
    }

    static void accept(JudgmentFlame.Shot shot, DefaultFlameEffects.Definition data) {
        if (!shot.laser() || data == null || !EffectPerformanceConfig.nativeGeometry()) return;
        double length = shot.start().distanceToSqr(shot.end());
        if (!Double.isFinite(length) || length < .0001) return;
        if (data != source) {
            source = data;
            link = new DefaultFlameEffects.Definition();
            link.materials = data.materials;
            link.groups = new DefaultFlameEffects.Group[0];
            link.emitters = Arrays.stream(data.emitters).filter(e -> e.mouthOnly)
                .toArray(DefaultFlameEffects.Emitter[]::new);
        }
        if (level != Minecraft.getInstance().level) flashes.clear();
        level = Minecraft.getInstance().level;
        flashes.put(shot.shooter(), new Flash(shot, System.nanoTime()));
        if (flashes.size() > 128) flashes.remove(flashes.keySet().iterator().next());
    }

    // A valid model matrix alone is insufficient. During the opaque entity stage
    // Oculus may never submit the translucent material to a world target.
    private static int pendingOwner;
    private static Matrix4f pendingPose;
    private static long routed;

    static int rendered(int owner, Matrix4f pose) {
        if (owner >= 0 && flashes.containsKey(owner) && !HeldPhoton.dropShadowBody()) {
            EndpointProjection.bindRange(pose, flashes.get(owner).shot);
            pendingOwner = owner;
            pendingPose = pose;
            routed = HeldPhoton.judgmentDraws();
        }
        return owner;
    }

    static void finish(Matrix4f pose) {
        if (pose == null || pendingPose != pose) return;
        pendingPose = null;
        if (RenderPoseGuard.usable(pose) && HeldPhoton.judgmentDraws() > routed)
            drawn.add(pendingOwner);
    }

    @SubscribeEvent public static void frame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        drawn.clear();
        pendingPose = null;
        if (level != null && level != Minecraft.getInstance().level) {
            flashes.clear();
            level = null;
            source = link = null;
        }
    }

    @SubscribeEvent public static void world(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || flashes.isEmpty()
                || HeldPhoton.dropShadowBody()) return;
        var mc = Minecraft.getInstance();
        if (level == null || mc.level != level) return;
        long now = System.nanoTime();
        flashes.values().removeIf(f -> now - f.born > 300_000_000L);
        for (var flash : flashes.values()) {
            var shot = flash.shot;
            if (drawn.contains(shot.shooter())) continue;
            var actor = level.getEntity(shot.shooter());
            if (!(actor instanceof net.minecraft.world.entity.LivingEntity living)
                    || !JudgmentFlame.ours(living.getMainHandItem())
                    || WeaponSkins.skin(living.getMainHandItem()) != shot.skin()) continue;
            // A first-person delegate runs later in the frame, including on Photon.
            if (actor == event.getCamera().getEntity() && mc.options.getCameraType().isFirstPerson()
                    && !mc.options.hideGui) continue;
            Vec3 start = shot.start();
            Vec3 direction = shot.end().subtract(start).normalize();
            if (start.distanceToSqr(living.getEyePosition(event.getPartialTick())) < .25) {
                double reach = Math.min(1, start.distanceTo(shot.end()) * .5);
                var side = direction.cross(new Vec3(0,1,0)).normalize();
                start = start.add(direction.scale(.8 * reach)).add(side.scale(.32 * reach)).add(0,-.19 * reach,0);
            }
            Vec3 camera = event.getCamera().getPosition();
            if (start.distanceToSqr(camera) > 192*192) continue;
            var inverse = new Quaternionf(event.getCamera().rotation()).conjugate();
            var origin = view(start.subtract(camera), inverse);
            var forward = view(shot.end().subtract(start), inverse);
            if (!origin.isFinite() || !forward.isFinite() || forward.lengthSquared() < 1e-6f) continue;
            // Model coordinates are in sixteenths, with +Y down. Align the authored
            // rest muzzle to the packet segment; the existing sampler bounds each sheet.
            var pose = new Matrix4f().translation(origin)
                .rotate(new Quaternionf().rotationTo(new Vector3f(0,0,-1), forward.normalize()))
                .scale(.47f);
            if (shot.skin() == 0) {
                if (link.emitters.length == 0) continue;
                var anchor = link.emitters[0].position;
                pose.translate(-anchor[0]/16, anchor[1]/16, -anchor[2]/16);
                DefaultFlameEffects.renderDefinition(link, shot.shooter(), pose, REST, now, List.of());
            } else {
                pose.translate(0, 14.361983f/16, 37.906308f/16);
                SkinEndpointLines.render(shot.shooter(), shot.skin(), pose, REST, shot.end(), flash.born, now);
            }
            if (Boolean.getBoolean("ssjj.photon.debug"))
                LogUtils.getLogger().info("JUDGMENT_QA world skin={}", shot.skin());
        }
    }

    private static Vector3f view(Vec3 delta, Quaternionf inverse) {
        var v = new Vector3f((float)delta.x, (float)delta.y, (float)delta.z).rotate(inverse);
        return v.set(-v.x,v.y,-v.z);
    }
}
