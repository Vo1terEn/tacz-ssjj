package cn.ssjjshield;

import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.util.EntityUtil;
import com.tacz.guns.util.block.BlockRayTrace;
import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector2d;

public final class ShieldMuzzle {
    // The beacon flies 1.3 blocks per tick without air or water drag.
    public static final float FLIGHT_SPEED = 1.3f;
    // Nominal held muzzle anchor relative to the view origin, in blocks.
    private static final double RIGHT = 0.1555831;
    private static final double UP = -0.1360291;
    private static final double FORWARD = 0.607659;
    private static final double TRACE_DISTANCE = 72;
    private static final double CLEARANCE = 0.02;

    private ShieldMuzzle() {
    }

    public static boolean launch(Projectile projectile, LivingEntity shooter, float speed, float pitch, float yaw) {
        if (!(projectile instanceof EntityKineticBullet bullet) || !(bullet.level() instanceof ServerLevel level)
            || !isShieldRound(bullet)) return false;

        Vec3 eye = shooter.getEyePosition();
        Vec3 forward = Vec3.directionFromRotation(pitch, yaw);
        Vec3 offset = muzzleOffset(pitch, yaw, shooter.getMainArm());
        Vec3 target = crosshairTarget(level, bullet, eye, forward);
        // A target directly in front of the player may be nearer than the nominal barrel tip.
        double targetDepth = target.subtract(eye).dot(forward);
        double reach = Mth.clamp((targetDepth - CLEARANCE) / FORWARD, 0, 1);
        Vec3 origin = eye.add(offset.scale(reach));

        if (reach > 0) {
            var obstruction = traceBlocks(level, bullet, eye, origin);
            if (obstruction.getType() == HitResult.Type.BLOCK) {
                target = obstruction.getLocation();
                origin = eye.add(offset.normalize().scale(Math.max(0, eye.distanceTo(target) - CLEARANCE)));
            }
        }

        Vec3 path = target.subtract(origin);
        if (path.lengthSqr() < 1e-8) path = forward;
        double correctedPitch = Math.toDegrees(-Math.atan2(path.y, Math.hypot(path.x, path.z)));
        double correctedYaw = Math.toDegrees(Math.atan2(-path.x, path.z));
        bullet.setPos(origin);
        bullet.shoot(correctedPitch, correctedYaw, FLIGHT_SPEED, new Vector2d());
        bullet.setOldPosAndRot();
        return true;
    }

    public static Vec3 muzzleOffset(float pitch, float yaw, HumanoidArm hand) {
        Vec3 forward = Vec3.directionFromRotation(pitch, yaw);
        Vec3 right = Vec3.directionFromRotation(0, yaw + 90);
        Vec3 up = right.cross(forward);
        return forward.scale(FORWARD).add(right.scale(hand == HumanoidArm.LEFT ? -RIGHT : RIGHT)).add(up.scale(UP));
    }

    /** A native ray clip tests entry faces. At launch the muzzle may already overlap a target. */
    public static Optional<Vec3> clipInitial(AABB bounds, Vec3 start, Vec3 end, Projectile projectile) {
        if (projectile instanceof EntityKineticBullet bullet && bullet.tickCount <= 1 && isShieldRound(bullet)
            && start.distanceToSqr(end) > 1e-8 && bounds.contains(start)) {
            return Optional.of(start);
        }
        return bounds.clip(start, end);
    }

    /** TaCZ substitutes its water drag even when the gunpack sets friction to zero. */
    public static double flightDrag(double nativeFactor, Projectile projectile) {
        return projectile instanceof EntityKineticBullet bullet && isShieldRound(bullet) ? 1.0 : nativeFactor;
    }

    private static Vec3 crosshairTarget(ServerLevel level, EntityKineticBullet bullet, Vec3 eye, Vec3 forward) {
        Vec3 end = eye.add(forward.scale(TRACE_DISTANCE));
        Vec3 unobstructed = traceBlocks(level, bullet, eye, end).getLocation();
        // TaCZ uses projectile motion to find candidates, then tests its native hitboxes against the supplied segment.
        Vec3 priorMotion = bullet.getDeltaMovement();
        bullet.setDeltaMovement(unobstructed.subtract(eye));
        try {
            var hit = EntityUtil.findEntityOnPath(bullet, eye, unobstructed);
            return hit == null ? unobstructed : hit.getHitPos();
        } finally {
            bullet.setDeltaMovement(priorMotion);
        }
    }

    private static BlockHitResult traceBlocks(ServerLevel level, EntityKineticBullet bullet, Vec3 start, Vec3 end) {
        return BlockRayTrace.rayTraceBlocks(level,
            new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, bullet));
    }

    private static boolean isShieldRound(EntityKineticBullet bullet) {
        var ammo = bullet.getAmmoId();
        var gun = bullet.getGunId();
        if (ammo == null || gun == null || !ammo.getNamespace().equals("ssjj_shield")
            || !ammo.getPath().equals("shield_energy_cell") || !gun.getNamespace().equals("ssjj_shield")) return false;
        return switch (gun.getPath()) {
            case "shield_cannon", "shield_cannon1", "shield_cannon2" -> true;
            default -> false;
        };
    }
}
