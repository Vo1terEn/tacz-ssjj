package cn.ssjjrebirth;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;

/** A room-local rifleman. Navigation and target checks are staggered across
 * the squad and never reference players in the boss arena. */
public final class Guard extends PathfinderMob implements Enemy {
    private static final EntityDataAccessor<Long> FIRE=SynchedEntityData.defineId(Guard.class,EntityDataSerializers.LONG);
    private int nextShot;
    private ServerPlayer victim;
    public Guard(EntityType<? extends Guard> type,Level level) {
        super(type,level);
        setPersistenceRequired();
        xpReward=0;
    }

    @Override protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(FIRE,-100L);
    }
    public long fired() { return entityData.get(FIRE); }

    @Override public boolean canChangeDimensions() { return false; }
    @Override protected boolean shouldDropLoot() { return false; }
    @Override public boolean isSunBurnTick() { return false; }
    @Override public boolean hurt(DamageSource source,float damage) {
        if (source.getEntity() instanceof Guard || source.getEntity() instanceof Agent) return false;
        if (source.getEntity() instanceof ServerPlayer p && !Chamber.RED.inside(p.position())) return false;
        return super.hurt(source,damage);
    }

    @Override protected void customServerAiStep() {
        if (tickCount==1) nextShot=26+getId()%36;
        if ((tickCount+getId())%12==0) {
            victim=null;
            double nearest=40*40;
            for (var p:level().players()) {
                if (!(p instanceof ServerPlayer sp) || p.isSpectator() || !p.isAlive()
                        || !Chamber.RED.inside(p.position())) continue;
                double d=distanceToSqr(p);
                if (d<nearest) { nearest=d; victim=sp; }
            }
            if (victim==null || nearest<16 && hasLineOfSight(victim)) getNavigation().stop();
            else getNavigation().moveTo(victim,1.0);
        }
        if (victim==null || !victim.isAlive() || victim.level()!=level() || !Chamber.RED.inside(victim.position())) return;
        getLookControl().setLookAt(victim,30,30);
        if (tickCount<nextShot || !hasLineOfSight(victim)) return;
        nextShot=tickCount+62+getId()%25;
        entityData.set(FIRE,level().getGameTime());
        victim.hurt(damageSources().mobAttack(this),1.0f);
    }
}
