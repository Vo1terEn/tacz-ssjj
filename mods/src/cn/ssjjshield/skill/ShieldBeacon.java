package cn.ssjjshield.skill;

import cn.ssjjshield.ShieldCharge;
import cn.ssjjshield.ShieldMuzzle;
import cn.ssjjshield.ShieldScopes;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.network.NetworkHooks;

public final class ShieldBeacon extends Projectile {
    private static final double SPEED = ShieldMuzzle.FLIGHT_SPEED;
    private static final double MAX_RANGE = 56;
    private static final double MAX_AGE = Math.ceil(MAX_RANGE / SPEED);
    private static final EntityDataAccessor<String> SKIN =
        SynchedEntityData.defineId(ShieldBeacon.class, EntityDataSerializers.STRING);
    private UUID caster;
    private String casterName = "";
    private float planeYaw;
    private int tier;
    private boolean enhanced;
    private int flightTicks;

    public ShieldBeacon(EntityType<? extends ShieldBeacon> type, Level level) {
        super(type, level);
        setNoGravity(true);
    }

    static boolean launch(ServerPlayer owner, int tier) {
        var level = owner.serverLevel();
        var beacon = new ShieldBeacon(ShieldDeployment.BEACON.get(), level);
        beacon.setOwner(owner);
        beacon.caster = owner.getUUID();
        beacon.casterName = owner.getScoreboardName();
        beacon.entityData.set(SKIN, ShieldDeployment.activeSkin(owner));
        beacon.planeYaw = owner.getYRot();
        beacon.tier = tier;
        var stack = owner.getMainHandItem();
        var gun = IGun.getIGunOrNull(stack);
        beacon.enhanced = gun != null && ShieldCharge.tier(stack) == tier
            && gun.allowAttachmentType(stack, AttachmentType.STOCK)
            && ShieldScopes.id("shield_stock").equals(gun.getAttachmentId(stack, AttachmentType.STOCK));
        var eye = owner.getEyePosition();
        var forward = owner.getLookAngle();
        var goal = beacon.trace(level, eye, eye.add(forward.scale(MAX_RANGE))).getLocation();
        var offset = ShieldMuzzle.muzzleOffset(owner.getXRot(), owner.getYRot(), owner.getMainArm());
        double reach = Mth.clamp((goal.subtract(eye).dot(forward) - .03) / .61, 0, 1);
        var muzzle = eye.add(offset.scale(reach));
        if (beacon.traceBlock(eye, muzzle).getType() != HitResult.Type.MISS) muzzle = eye;
        var direction = goal.subtract(muzzle);
        if (direction.lengthSqr() < 1e-8) direction = forward;
        beacon.setPos(muzzle);
        beacon.shoot(direction.x, direction.y, direction.z, (float) SPEED, 0);
        beacon.setOldPosAndRot();
        return level.addFreshEntity(beacon);
    }

    @Override
    protected void defineSynchedData() { entityData.define(SKIN, "base"); }

    public String skin() { return entityData.get(SKIN); }

    @Override
    public void tick() {
        super.tick();
        var start = position();
        var end = start.add(getDeltaMovement());
        if (level() instanceof ServerLevel server) {
            if (caster == null || ++flightTicks > MAX_AGE) {
                discard();
                return;
            }
            var hit = trace(server, start, end);
            if (hit.getType() != HitResult.Type.MISS && !ForgeEventFactory.onProjectileImpact(this, hit)) {
                ShieldBarrier.deploy(server, caster, casterName, base(hit), planeYaw, tier, skin(), enhanced);
                discard();
                return;
            }
        }
        setPos(end);
    }

    private HitResult trace(ServerLevel level, Vec3 start, Vec3 end) {
        var block = traceBlock(start, end);
        var limit = block.getLocation();
        var search = new AABB(start, limit).inflate(.35);
        double distance = start.distanceToSqr(limit);
        EntityHitResult first = null;
        for (var target : level.getEntitiesOfClass(LivingEntity.class, search, this::canContact)) {
            var bounds = target.getBoundingBox().inflate(.14);
            var at = bounds.contains(start) ? start : bounds.clip(start, limit).orElse(null);
            if (at == null) continue;
            double near = at.distanceToSqr(start);
            if (near < distance || first == null && near == distance && block.getType() == HitResult.Type.MISS) {
                first = new EntityHitResult(target, at);
                distance = near;
            }
        }
        return first == null ? block : first;
    }

    private boolean canContact(LivingEntity target) {
        return target.isAlive() && target.isPickable() && !target.isSpectator()
            && !target.getUUID().equals(caster);
    }

    private BlockHitResult traceBlock(Vec3 start, Vec3 end) {
        return level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
    }

    private Vec3 base(HitResult hit) {
        var point = hit.getLocation();
        if (hit instanceof BlockHitResult block) {
            // Keep the wall out of the struck block without searching for a floor.
            return point.add(Vec3.atLowerCornerOf(block.getDirection().getNormal()).scale(.045));
        }
        return point;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        caster = tag.hasUUID("shield_caster") ? tag.getUUID("shield_caster") : null;
        casterName = tag.getString("shield_caster_name");
        entityData.set(SKIN, ShieldBarrier.validSkin(tag.getString("shield_skin")));
        planeYaw = tag.getFloat("shield_yaw");
        tier = tag.getInt("shield_tier");
        enhanced = tag.getBoolean("shield_stock");
        flightTicks = tag.getInt("shield_flight_ticks");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (caster != null) tag.putUUID("shield_caster", caster);
        tag.putString("shield_caster_name", casterName);
        tag.putString("shield_skin", skin());
        tag.putFloat("shield_yaw", planeYaw);
        tag.putInt("shield_tier", tier);
        tag.putBoolean("shield_stock", enhanced);
        tag.putInt("shield_flight_ticks", flightTicks);
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(.85);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distanceSquared) {
        return distanceSquared < MAX_RANGE * MAX_RANGE * 4;
    }
}
