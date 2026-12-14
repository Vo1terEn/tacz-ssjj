package cn.ssjjshield.skill;

import cn.judgfire.BurstStun;
import cn.ssjjshield.ShieldScopes;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

public final class ShieldBarrier extends Entity {
    public static final float HALF_WIDTH = 2.5f;
    public static final float HEIGHT = 3;
    public static final double PROTECTION_DEPTH = HEIGHT;
    private static final double SHAPE_MARGIN = 1e-6;
    private static final double TRACKING_MARGIN = 7;
    private static final int STUN_TICKS = 40;
    private static final EntityDataAccessor<Optional<UUID>> OWNER =
        SynchedEntityData.defineId(ShieldBarrier.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Integer> END_TICK =
        SynchedEntityData.defineId(ShieldBarrier.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> SKIN =
        SynchedEntityData.defineId(ShieldBarrier.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> TIER =
        SynchedEntityData.defineId(ShieldBarrier.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> ENHANCED =
        SynchedEntityData.defineId(ShieldBarrier.class, EntityDataSerializers.BOOLEAN);
    private String ownerName = "";
    private long expiresAt;
    private Map<UUID, Vec3> positions = new HashMap<>();

    public ShieldBarrier(EntityType<? extends ShieldBarrier> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    static boolean deploy(ServerLevel level, UUID owner, String name, Vec3 base, float yaw, int tier,
                          String skin, boolean enhanced) {
        var barrier = new ShieldBarrier(ShieldDeployment.BARRIER.get(), level);
        barrier.entityData.set(OWNER, Optional.of(owner));
        barrier.entityData.set(SKIN, validSkin(skin));
        barrier.entityData.set(TIER, tier);
        barrier.entityData.set(ENHANCED, enhanced);
        barrier.ownerName = name;
        barrier.setPos(base);
        barrier.setYRot(yaw);
        barrier.setOldPosAndRot();
        barrier.setExpiry(level.getGameTime() + (tier == 2 || enhanced ? 1200 : 600));
        if (!level.addFreshEntity(barrier)) return false;
        ShieldBarrierIndex.get(level.getServer()).add(level.getServer(), owner, barrier);
        return true;
    }

    public boolean isOwnedBy(UUID uuid) {
        return entityData.get(OWNER).filter(uuid::equals).isPresent();
    }

    public String skin() { return entityData.get(SKIN); }
    public int tier() { return entityData.get(TIER); }
    public boolean enhanced() { return entityData.get(ENHANCED); }

    static String validSkin(String skin) { return ShieldScopes.SKINS.contains(skin) ? skin : "base"; }

    public int lifetimeTicks() {
        // Wrapping subtraction remains valid for this short lifetime in long-running worlds.
        return Math.max(0, entityData.get(END_TICK) - (int) level().getGameTime());
    }

    long expiresAt() {
        return expiresAt;
    }

    private void setExpiry(long end) {
        expiresAt = end;
        entityData.set(END_TICK, (int) end);
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(OWNER, Optional.empty());
        entityData.define(END_TICK, 0);
        entityData.define(SKIN, "base");
        entityData.define(TIER, 1);
        entityData.define(ENHANCED, false);
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel server)) return;
        var owner = entityData.get(OWNER).orElse(null);
        var barriers = ShieldBarrierIndex.get(server.getServer());
        if (owner == null || !barriers.contains(owner, getUUID(), server.getGameTime())) {
            if (owner != null) barriers.expire(owner, getUUID());
            discard();
            return;
        }
        checkCrossings(server, owner);
    }

    private void checkCrossings(ServerLevel level, UUID owner) {
        var normal = Vec3.directionFromRotation(0, getYRot());
        var tangent = new Vec3(normal.z, 0, -normal.x);
        var team = level.getScoreboard().getPlayersTeam(ownerName);
        var nearby = getBoundingBox().inflate(TRACKING_MARGIN + HALF_WIDTH, 2, TRACKING_MARGIN + HALF_WIDTH);
        Map<UUID, Vec3> updated = new HashMap<>();
        for (var target : level.getEntitiesOfClass(LivingEntity.class, nearby, LivingEntity::isAlive)) {
            if (target.getUUID().equals(owner) || (team != null && team.equals(target.getTeam()))
                || (target instanceof OwnableEntity pet && owner.equals(pet.getOwnerUUID()))
                || (target instanceof Player player && (player.isSpectator() || player.isCreative()
                    || !level.getServer().isPvpAllowed()))) continue;
            // Do not count movement that happened before a newly placed shield existed.
            var current = target.position();
            var previous = positions.get(target.getUUID());
            updated.put(target.getUUID(), current);
            if (previous != null && current.distanceToSqr(previous) <= TRACKING_MARGIN * TRACKING_MARGIN
                && crosses(previous, current, target, normal, tangent)) BurstStun.refresh(target, STUN_TICKS);
        }
        positions = updated;
    }

    private boolean crosses(Vec3 previous, Vec3 current, LivingEntity target, Vec3 normal, Vec3 tangent) {
        var from = previous.subtract(position());
        var to = current.subtract(position());
        double startSide = from.dot(normal);
        double endSide = to.dot(normal);
        if ((startSide < 0) == (endSide < 0)) return false;
        var crossing = from.lerp(to, startSide / (startSide - endSide));
        return Math.abs(crossing.dot(tangent)) <= HALF_WIDTH + target.getBbWidth() * .5
            && crossing.y <= HEIGHT && crossing.y + target.getBbHeight() >= 0;
    }

    /** True when the segment traverses the finite vertical shield face in either direction. */
    public boolean crossesLine(Vec3 from, Vec3 to) {
        double angle = Math.toRadians(getYRot());
        var normal = new Vec3(-Math.sin(angle), 0, Math.cos(angle));
        var tangent = new Vec3(normal.z, 0, -normal.x);
        var localFrom = from.subtract(position());
        var localTo = to.subtract(position());
        double startSide = localFrom.dot(normal);
        double endSide = localTo.dot(normal);
        if (!((startSide < -SHAPE_MARGIN && endSide > SHAPE_MARGIN)
            || (startSide > SHAPE_MARGIN && endSide < -SHAPE_MARGIN))) return false;
        var intersection = localFrom.lerp(localTo, startSide / (startSide - endSide));
        return Math.abs(intersection.dot(tangent)) <= HALF_WIDTH + SHAPE_MARGIN
            && intersection.y >= -SHAPE_MARGIN && intersection.y <= HEIGHT + SHAPE_MARGIN;
    }

    boolean contains(Vec3 point) {
        return intersects(new AABB(point, point));
    }

    /** Intersection of the complete entity box with the horizontal shadow rectangle. */
    boolean intersects(AABB bounds) {
        double planeY = getY();
        if (bounds.minY > planeY + SHAPE_MARGIN || bounds.maxY < planeY - SHAPE_MARGIN) return false;
        double angle = Math.toRadians(getYRot());
        var normal = new Vec3(-Math.sin(angle), 0, Math.cos(angle));
        var tangent = new Vec3(normal.z, 0, -normal.x);
        double halfDepth = PROTECTION_DEPTH / 2;
        var center = position().subtract(normal.scale(halfDepth));
        var delta = bounds.getCenter().subtract(center);
        double halfX = (bounds.maxX - bounds.minX) / 2;
        double halfZ = (bounds.maxZ - bounds.minZ) / 2;
        // Separating axes of the axis-aligned player box and rotated shadow rectangle.
        // Checking only the shield-local axes can falsely include rotated corner gaps.
        double normalExtent = halfDepth + halfX * Math.abs(normal.x) + halfZ * Math.abs(normal.z);
        double tangentExtent = HALF_WIDTH + halfX * Math.abs(tangent.x) + halfZ * Math.abs(tangent.z);
        double xExtent = halfX + halfDepth * Math.abs(normal.x) + HALF_WIDTH * Math.abs(tangent.x);
        double zExtent = halfZ + halfDepth * Math.abs(normal.z) + HALF_WIDTH * Math.abs(tangent.z);
        return Math.abs(delta.dot(normal)) <= normalExtent + SHAPE_MARGIN
            && Math.abs(delta.dot(tangent)) <= tangentExtent + SHAPE_MARGIN
            && Math.abs(delta.x) <= xExtent + SHAPE_MARGIN
            && Math.abs(delta.z) <= zExtent + SHAPE_MARGIN;
    }

    /** The horizontal projection is fixed to the barrier base, independently of terrain. */
    public double projectionSurface(Vec3 column) {
        return getY();
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        var rear = Vec3.directionFromRotation(0, getYRot()).scale(-PROTECTION_DEPTH);
        return getBoundingBox().inflate(HALF_WIDTH + .2, 0, HALF_WIDTH + .2)
            .expandTowards(rear);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distanceSquared) {
        return distanceSquared < 128 * 128;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.hasUUID("shield_owner")) entityData.set(OWNER, Optional.of(tag.getUUID("shield_owner")));
        entityData.set(SKIN, validSkin(tag.getString("shield_skin")));
        entityData.set(TIER, tag.getInt("shield_tier") == 2 ? 2 : 1);
        entityData.set(ENHANCED, tag.getBoolean("shield_stock"));
        ownerName = tag.getString("shield_owner_name");
        setExpiry(tag.getLong("shield_until"));
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        entityData.get(OWNER).ifPresent(owner -> tag.putUUID("shield_owner", owner));
        tag.putString("shield_skin", skin());
        tag.putInt("shield_tier", tier());
        tag.putBoolean("shield_stock", enhanced());
        tag.putString("shield_owner_name", ownerName);
        tag.putLong("shield_until", expiresAt);
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
