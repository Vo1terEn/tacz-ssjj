package cn.ssjjrebirth;

import com.tacz.guns.api.entity.ITargetEntity;
import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Physical hit receivers. They have no health, aggro, creature type or loot.
 * TaCZ dispatches its actual ray intersection through ITargetEntity before
 * damage modifiers and elemental effects. A proximity proc isn't a hit. */
public final class ArenaTarget extends Entity implements ITargetEntity {
    public enum Kind { PILLAR, MARK, BUBBLE, SPEAR }
    public static final int OFF=0, GREEN=1, RED=2, YELLOW=3;
    private static final Kind[] KINDS=Kind.values();
    private static final EntityDataAccessor<Integer> TYPE=SynchedEntityData.defineId(ArenaTarget.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LIGHT=SynchedEntityData.defineId(ArenaTarget.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> BEGIN=SynchedEntityData.defineId(ArenaTarget.class,EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> SLOT=SynchedEntityData.defineId(ArenaTarget.class,EntityDataSerializers.INT);

    public ArenaTarget(EntityType<? extends ArenaTarget> type,Level level) {
        super(type,level);
        noPhysics=true;
        setNoGravity(true);
    }

    @Override protected void defineSynchedData() {
        entityData.define(TYPE,0);
        entityData.define(LIGHT,0);
        entityData.define(BEGIN,0L);
        entityData.define(SLOT,0);
    }
    @Override protected void readAdditionalSaveData(CompoundTag data) {}
    @Override protected void addAdditionalSaveData(CompoundTag data) {}

    @Override public void handleEntityEvent(byte event) {
        if (event==62 && level().isClientSide) cn.ssjjrebirth.client.ClientEvents.burst(this);
        else super.handleEntityEvent(event);
    }

    public Kind kind() { return KINDS[entityData.get(TYPE)]; }
    public int light() { return entityData.get(LIGHT); }
    public long began() { return entityData.get(BEGIN); }
    public int slot() { return entityData.get(SLOT); }
    void light(int id) { entityData.set(LIGHT,id); }

    static ArenaTarget add(Level level,Kind kind,Vec3 feet,int slot,long start,float yaw) {
        var e=new ArenaTarget(Rebirth.target,level);
        e.entityData.set(TYPE,kind.ordinal());
        e.entityData.set(BEGIN,start);
        e.entityData.set(SLOT,slot);
        e.moveTo(feet.x,feet.y,feet.z,yaw,0);
        if (kind==Kind.SPEAR) e.setBoundingBox(e.makeBoundingBox());
        if (!level.addFreshEntity(e)) throw new IllegalStateException("Cannot place "+kind);
        return e;
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key==TYPE) refreshDimensions();
    }

    @Override public EntityDimensions getDimensions(Pose pose) {
        return switch (kind()) {
            // The shootable sleeves extend beyond the original solid collision
            // cells, so a ray clipped by the column can still reach its light.
            case PILLAR -> EntityDimensions.fixed(2.26f,2.58f);
            case MARK -> EntityDimensions.fixed(.77f,.77f);
            case BUBBLE -> EntityDimensions.fixed(.75f,.75f);
            case SPEAR -> EntityDimensions.fixed(.55f,1.30f);
        };
    }

    public Vec3 shaftAxis() {
        return Vec3.directionFromRotation(0,getYRot()).add(0,.44,0).normalize();
    }

    @Override protected AABB makeBoundingBox() {
        if (entityData==null || kind()!=Kind.SPEAR) return super.makeBoundingBox();
        // Include the exposed tip: team-mates can aim beyond the victim's
        // own hit box even on a server with player damage disabled.
        Vec3 centre=position().add(0,.64,0),axis=shaftAxis();
        return new AABB(centre.add(axis.scale(-.37)),centre.add(axis.scale(1.53))).inflate(.15,.21,.15);
    }

    @Override public boolean isPickable() { return !isRemoved(); }
    @Override public boolean isAttackable() { return !isRemoved(); }
    @Override public boolean canBeHitByProjectile() { return !isRemoved(); }
    @Override public boolean canChangeDimensions() { return false; }

    private boolean strike(Entity attacker) {
        if (isRemoved() || !(attacker instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator()
                || p.level()!=level() || !Rebirth.inside(level()) || Pins.active(p)) return false;
        return Raid.get(p.serverLevel()).strike(this,p);
    }

    @Override public void onProjectileHit(Entity shot,EntityHitResult hit,DamageSource source,float ignored) {
        if (hit.getEntity()!=this || !(source.getDirectEntity() instanceof EntityKineticBullet bullet)) return;
        // The left-click instant laser is a TaCZ bullet. Reject synthetic
        // area damage (including ParasiteShockwave.NativeWave).
        String name=bullet.getClass().getName();
        if (name.equals("cn.ssjjzeus.ZeusThunder$NativeBlast")) {
            // A native Zeus blast also calls this method on splash targets.
            if (!getBoundingBox().inflate(cn.ssjjzeus.ZeusThunder.contactRadius()+.0001)
                    .contains(bullet.position())) return;
        } else if (bullet.getClass()!=EntityKineticBullet.class &&
                   !name.equals("cn.judgfire.JudgmentFlame$InstantShot") &&
                   !name.equals("cn.ssjjhyper.HyperRays$Damage")) return;
        strike(bullet.getOwner());
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        Entity direct=source.getDirectEntity();
        if ((direct instanceof ServerPlayer && source.is(DamageTypes.PLAYER_ATTACK)) ||
            direct instanceof AbstractArrow || direct instanceof ThrowableProjectile)
            return strike(source.getEntity());
        return false;
    }
}
