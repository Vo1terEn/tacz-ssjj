package cn.ssjjrebirth;

import cn.ssjjshield.skill.ShieldBarrier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** One tracked projectile per discharge, with one short-lived impact effect.
 * Retarget its heading in flight, never a participant in another room. */
public final class OrbShot extends Entity {
    private static final EntityDataAccessor<Long> BEGIN=SynchedEntityData.defineId(OrbShot.class,EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> HIT=SynchedEntityData.defineId(OrbShot.class,EntityDataSerializers.BOOLEAN);
    private static final double SPEED=1.42;
    private Agent owner;
    private ServerPlayer target;
    private long cast;
    private float damage;

    public OrbShot(EntityType<? extends OrbShot> type,Level level) {
        super(type,level);
        noPhysics=true;
        setNoGravity(true);
    }

    static void launch(ServerLevel level,Agent owner,ServerPlayer target,float damage) {
        var shot=Rebirth.orbShot.create(level);
        if (shot==null) return;
        shot.owner=owner;
        shot.target=target;
        shot.damage=damage;
        shot.cast=owner.started();
        shot.entityData.set(BEGIN,level.getGameTime());
        shot.setPos(AttackPattern.orb(owner.origin(),owner.age()));
        shot.setDeltaMovement(target.getBoundingBox().getCenter().subtract(shot.position()).normalize().scale(SPEED));
        level.addFreshEntity(shot);
    }

    @Override protected void defineSynchedData() {
        entityData.define(BEGIN,0L);
        entityData.define(HIT,false);
    }
    @Override protected void readAdditionalSaveData(CompoundTag data) {}
    @Override protected void addAdditionalSaveData(CompoundTag data) {}
    @Override public boolean isAttackable() { return false; }
    public boolean impacted() { return entityData.get(HIT); }
    public int age() { return (int)Math.max(0,level().getGameTime()-entityData.get(BEGIN)); }

    private boolean valid(ServerPlayer p) {
        return p.level()==level() && p.isAlive() && !p.isSpectator() && RebirthMap.room(3).contains(p.position());
    }

    private void impact(Vec3 at) {
        setPos(at);
        setDeltaMovement(Vec3.ZERO);
        entityData.set(BEGIN,level().getGameTime());
        entityData.set(HIT,true);
    }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        if (owner==null || owner.isRemoved() || owner.exhausted() || owner.mode()!=Agent.Mode.FIGHT ||
                owner.move()!=Move.PRISM || owner.started()!=cast) {
            discard();
            return;
        }
        if (impacted()) {
            if (age()>=25) discard();
            return;
        }
        if (age()>=60 || !valid(target)) {
            discard();
            return;
        }
        Vec3 from=position(),aim=target.getBoundingBox().getCenter().subtract(from).normalize();
        Vec3 travel=getDeltaMovement().normalize().lerp(aim,.31).normalize().scale(SPEED);
        setDeltaMovement(travel);
        var wall=level.clip(new ClipContext(from,from.add(travel),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,this));
        Vec3 end=wall.getLocation();
        // Sweep the full segment. The shot can hit a closer player or cover.
        ServerPlayer victim=null;
        for (var p:level.players()) {
            if (!valid(p)) continue;
            var box=p.getBoundingBox().inflate(.12);
            Vec3 contact=box.contains(from)?from:box.clip(from,end).orElse(null);
            if (contact!=null) {
                end=contact;
                victim=p;
            }
        }
        for (var shield:level.getEntitiesOfClass(ShieldBarrier.class,new AABB(from,end).inflate(4))) {
            if (shield.crossesLine(from,end)) {
                impact(from.lerp(end,.5));
                return;
            }
        }
        if (victim!=null) victim.hurt(level.damageSources().mobAttack(owner),damage);
        if (victim!=null || wall.getType()==HitResult.Type.BLOCK) impact(end);
        else setPos(end);
    }
}
