package cn.judgfire;

import java.lang.reflect.Field;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.function.ToIntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Predicts whether the original pre-effect scene copy will be sampled this frame. */
public final class WorldScenePlan {
    private static final Set<String> NATIVE_CROWN = Set.of("E011", "E012", "E013");
    private static final Set<String> SKIN_CROWN = Set.of(
        "qinglong:crown_level_1", "qinglong:crown_level_2", "qinglong:crown_level_3",
        "frozen:crown_level_1", "frozen:crown_level_2", "frozen:crown_level_3");
    private static long seen = Long.MIN_VALUE, capturedFrame = Long.MIN_VALUE;
    private static boolean wanted;
    private static float partialTick;
    private static Boolean safeLayout;

    private WorldScenePlan() {}

    static void capturePartialTick(float value) {
        capturedFrame = WorldFlameRenderType.frame();
        partialTick = value;
    }

    static boolean needsHead(boolean alive, boolean crown, boolean localFirstPerson, int skin) {
        return alive && crown && !localFirstPerson && skin >= 0 && skin <= 2;
    }

    static boolean withinCopyRange(boolean knownFrame, Vec3 camera, Vec3 mount) {
        return !knownFrame || FireSkillFxBudget.within(camera, mount);
    }

    public static void begin() {
        long frame = WorldFlameRenderType.frame();
        if (frame != seen) {
            seen = frame;
            wanted = false;
            var mc = Minecraft.getInstance();
            if (mc.level != null && WorldMeshReuse.enabled()) {
                boolean knownFrame = frame == capturedFrame && Float.isFinite(partialTick);
                boolean sawDistantCandidate = false;
                var camera = knownFrame ? mc.gameRenderer.getMainCamera().getPosition() : null;
                for (var entity : mc.level.entitiesForRendering()) {
                    if (!(entity instanceof LivingEntity actor) || !actor.isAlive()) continue;
                    var stack = actor.getMainHandItem();
                    if (!JudgmentFlame.crown(stack)) continue;
                    if (entity == mc.player && mc.options.getCameraType().isFirstPerson()) continue;
                    if (!needsHead(true, true, false, WeaponSkins.skin(stack))) continue;
                    Vec3 mount = knownFrame ? actor.getPosition(partialTick) : null;
                    if (withinCopyRange(knownFrame, camera, mount)) {
                        wanted = true;
                        break;
                    }
                    sawDistantCandidate = true;
                }
                if (!wanted && sawDistantCandidate) wanted = !crownOnlyResources();
            }
        }
        if (wanted) WorldFlameRenderType.copyScene();
    }

    public static void clear() {
        seen = capturedFrame = Long.MIN_VALUE;
        wanted = false;
        safeLayout = null;
    }

    private static boolean crownOnlyResources() {
        if (safeLayout == null) {
            try {
                // Inspect the same parsed data the renderers use, including resource-pack overrides.
                var nativeData = (NativeWorldFlames.Data) read(NativeWorldFlames.class, "data");
                var skinData = (SkinWorldFlames.Data) read(SkinWorldFlames.class, "current");
                if (nativeData == null || skinData == null) return false;
                safeLayout = crownOnly(nativeData, skinData);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                safeLayout = false;
            }
        }
        return safeLayout;
    }

    private static Object read(Class<?> owner, String name) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        if (!field.trySetAccessible()) return null;
        return field.get(null);
    }

    static boolean crownOnly(NativeWorldFlames.Data nativeData, SkinWorldFlames.Data skinData) {
        if (nativeData == null || skinData == null) return false;
        IntPredicate nativeDistortion = id -> isDistortion(nativeData.materials[id].params);
        for (var entry : nativeData.effects.entrySet()) {
            if (NATIVE_CROWN.contains(entry.getKey())) continue;
            var effect = entry.getValue();
            if (hasDistortion(effect.groups, nativeDistortion, layer -> layer.material)
                || hasDistortion(effect.emitters, nativeDistortion, layer -> layer.material)
                || hasDistortion(effect.trails, nativeDistortion, layer -> layer.material)) return false;
        }
        IntPredicate skinDistortion = id -> isDistortion(skinData.materials[id].params);
        for (var entry : skinData.effects.entrySet()) {
            if (SKIN_CROWN.contains(entry.getKey())) continue;
            var effect = entry.getValue();
            if (hasDistortion(effect.groups, skinDistortion, layer -> layer.material)
                || hasDistortion(effect.emitters, skinDistortion, layer -> layer.material)
                || hasDistortion(effect.trails, skinDistortion, layer -> layer.material)) return false;
        }
        return true;
    }

    private static boolean isDistortion(float[] params) {
        return params[0] > 4.5f && params[0] < 5.5f;
    }

    private static <T> boolean hasDistortion(T[] layers, IntPredicate distortion, ToIntFunction<T> material) {
        if (layers != null) {
            for (var layer : layers) if (distortion.test(material.applyAsInt(layer))) return true;
        }
        return false;
    }
}
