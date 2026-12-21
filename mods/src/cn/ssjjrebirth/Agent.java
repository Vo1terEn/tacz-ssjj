package cn.ssjjrebirth;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** A real LivingEntity for TaCZ, with a single logical life across the first two retreats. */
public final class Agent extends PathfinderMob implements Enemy {
    public static final float UNITS=1000f;
    public enum Mode { WAIT, FIGHT, FALL, TRANSFER }
    private static final EntityDataAccessor<Integer> PHASE = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MODE = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MOVE = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> BEGIN = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Vector3f> ORIGIN = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Vector3f> AIM = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Vector3f> BEAM = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Integer> SEED = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> SHIELD = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> VITALITY = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DOORS = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> IMPACTS = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> LIFT = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.INT);
    private static final Move[] MOVES=Move.values();
    private static final Mode[] MODES=Mode.values();
    private static final Map<String,float[]> HULLS=readFrames("hit",0x48495431,3);
    private static final Map<String,float[]> SOCKETS=readFrames("tips",0x54495031,9);
    private static final EntityDataAccessor<Long> BLOCKED_AT = SynchedEntityData.defineId(Agent.class,EntityDataSerializers.LONG);
    private long cachedAt=Long.MIN_VALUE;
    private Move cachedMove;
    private List<AttackPattern.Zone> pattern=List.of();
    private boolean exhausted;
    private double stride,lastStride;
    private long gaitStart=Long.MIN_VALUE;

    public Agent(EntityType<? extends Agent> type, Level level) {
        super(type,level);
        setNoAi(true);
        setNoGravity(true);
        setPersistenceRequired();
        xpReward=0;
    }

    @Override protected void defineSynchedData() {
        super.defineSynchedData();
        entityData.define(PHASE,1);
        entityData.define(MODE,Mode.WAIT.ordinal());
        entityData.define(MOVE,Move.IDLE.ordinal());
        entityData.define(BEGIN,0L);
        entityData.define(ORIGIN,new Vector3f());
        entityData.define(AIM,new Vector3f());
        entityData.define(BEAM,new Vector3f());
        entityData.define(SEED,0);
        entityData.define(SHIELD,0f);
        entityData.define(VITALITY,UNITS);
        entityData.define(LIFT,0);
        entityData.define(DOORS,0);
        entityData.define(IMPACTS,0);
        entityData.define(BLOCKED_AT,-100L);
    }

    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key==LIFT && level().isClientSide) Lifts.move(level(),lift());
    }

    @Override public void onRemovedFromWorld() {
        if (level().isClientSide && lift()>0) Lifts.move(level(),0);
        super.onRemovedFromWorld();
    }

    public int phase() { return entityData.get(PHASE); }
    public Mode mode() { return MODES[entityData.get(MODE)]; }
    public Move move() { return MOVES[entityData.get(MOVE)]; }
    public long started() { return entityData.get(BEGIN); }
    public int age() { return (int)Math.max(0,level().getGameTime()-started()); }
    public Vec3 aim() { return new Vec3(entityData.get(AIM)); }
    public Vec3 beam() { return new Vec3(entityData.get(BEAM)); }
    void beam(Vec3 end) { entityData.set(BEAM,end.toVector3f()); }
    public Vec3 origin() { return new Vec3(entityData.get(ORIGIN)); }
    public int seed() { return entityData.get(SEED); }
    public float shield() { return entityData.get(SHIELD); }
    public float vitality() { return entityData.get(VITALITY); }
    public int doors() { return entityData.get(DOORS); }
    void doors(int mask) { entityData.set(DOORS,mask); }
    public int layers() { return Integer.bitCount(doors()&15); }
    private float incoming() { return 1f/(1<<layers()); }
    public String reduction() {
        float n=(1-incoming())*100;
        return (n==(int)n?Integer.toString((int)n):Float.toString(n))+"%";
    }
    public boolean orbProtected() {
        return phase()==3 && mode()==Mode.FIGHT && move()==Move.PRISM &&
            age()>=AttackPattern.ORB_RISE && age()<AttackPattern.ORB_GONE;
    }
    public boolean stuck(int slot) { return (entityData.get(IMPACTS)&(1<<slot))!=0; }
    void intercept(int slot) { entityData.set(IMPACTS,entityData.get(IMPACTS)|(1<<slot)); }
    public int lift() { return entityData.get(LIFT); }
    void lift(int step) { entityData.set(LIFT,step); }
    // All three GLBs use the same centimetre unit as the SCE building.
    // The second form already has hover height baked into its leg animation.
    public float scaleFactor() { return .01f; }
    boolean exhausted() { return exhausted || getHealth()<=0 || isDeadOrDying(); }

    void form(int phase,float budget,float hp) {
        entityData.set(PHASE,phase);
        entityData.set(VITALITY,budget);
        lift(0);
        doors(0);
        entityData.set(BLOCKED_AT,-100L);
        entityData.set(SHIELD,0f);
        exhausted=false;
        dead=false;
        deathTime=0;
        invulnerableTime=0;
        setHealth(Mth.clamp(hp,1f,UNITS));
        refreshDimensions();
        mode(Mode.WAIT);
        cast(Move.IDLE,position(),0);
    }

    void mode(Mode mode) {
        entityData.set(MODE,mode.ordinal());
        setInvulnerable(mode!=Mode.FIGHT);
        noPhysics=mode==Mode.TRANSFER;
        if (mode!=Mode.FIGHT) entityData.set(SHIELD,0f);
    }

    void cast(Move move,Vec3 aim,int seed) {
        entityData.set(ORIGIN,position().toVector3f());
        entityData.set(AIM,aim.toVector3f());
        if (move==Move.LINK) beam(aim.add(0,.92,0));
        entityData.set(SEED,seed);
        entityData.set(MOVE,move.ordinal());
        entityData.set(IMPACTS,0);
        entityData.set(BEGIN,level().getGameTime());
        entityData.set(SHIELD,move==Move.SHIELD ? 1f : 0f);
        cachedAt=Long.MIN_VALUE;
    }

    public List<AttackPattern.Zone> zones() {
        if (started()!=cachedAt || move()!=cachedMove) {
            cachedAt=started();
            cachedMove=move();
            pattern=AttackPattern.describe(move(),origin(),aim(),seed());
        }
        return pattern;
    }

    void lookAtPoint(Vec3 where) {
        var d=where.subtract(position());
        if (d.horizontalDistanceSqr()<.0001) return;
        float yaw=(float)Math.toDegrees(Math.atan2(-d.x,d.z));
        if (mode()!=Mode.WAIT) yaw=Mth.approachDegrees(getYRot(),yaw,26f);
        setYRot(yaw);
        setYBodyRot(yaw);
        setYHeadRot(yaw);
    }

    private boolean accepts(DamageSource source) {
        if (!(level() instanceof ServerLevel level) || mode()!=Mode.FIGHT || exhausted() || isRemoved()) return false;
        if (source.getEntity() instanceof ServerPlayer sp && (sp.level()!=level || !sp.isAlive()
                || !RebirthMap.room(phase()).contains(sp.position()) || sp.isSpectator())) return false;
        return source.getEntity()!=this && Raid.get(level).acceptsHit(this);
    }

    @Override public boolean hurt(DamageSource source,float amount) {
        if (!(amount>0) || !accepts(source)) return false;
        if (orbProtected() && !(source instanceof cn.ssjjares.AresMissileDamage)
                && !cn.fusionarsenal.CreativeDamage.eligible(this,source)) return false;
        invulnerableTime=0;
        return super.hurt(source,amount);
    }

    // The stone and shoulder cannon normally commit a direct native-health
    // write and mark their victim permanently dead. This actor is reused.
    // Consume their final amount here so only the current form can end.
    public static float routeDirect(float amount,net.minecraft.world.entity.LivingEntity target,DamageSource source) {
        if (!(target instanceof Agent actor)) return amount;
        if (amount>0 && actor.accepts(source)) {
            float hp=actor.getHealth()-amount*actor.incoming();
            actor.exhausted=hp<=0;
            actor.setHealth(actor.exhausted?1:hp);
            actor.level().broadcastEntityEvent(actor,(byte)2);
        }
        return 0;
    }

    @Override protected void actuallyHurt(DamageSource source,float amount) {
        if (mode()!=Mode.FIGHT || exhausted) return;
        // Attribute.MAX_HEALTH is capped at 1024 in this Forge line. Use a
        // normalized native pool and scale incoming damage, never a global cap patch.

        if (shield()>0) {
            entityData.set(BLOCKED_AT,level().getGameTime());
            float shieldHp=vitality()*.095f;
            float absorbed=Math.min(amount,shield()*shieldHp);
            entityData.set(SHIELD,Math.max(0,shield()-absorbed/shieldHp));
            if (shield()<.00001f) {
                entityData.set(SHIELD,0f);
                Raid.get((ServerLevel)level()).shieldBroken(this);
            }
            amount-=absorbed;
        }
        if (amount>0) super.actuallyHurt(source,amount*incoming()*(UNITS/vitality()));
    }

    @Override public void die(DamageSource source) {
        // No vanilla removal, loot, or advancement between forms. The raid owns
        // the defeat animation and the hand-off to the following room.
        if (mode()==Mode.FIGHT) exhausted=true;
        setHealth(1f);
    }

    // Drive the run cycle by distance, including client interpolation and
    // deceleration at corridor corners. A hovering form uses its timed loop.
    public Move.Frame animation(float partial) {
        Move m=move();
        if (phase()!=2 && (m==Move.RUN || m==Move.TRANSFER) && started()==gaitStart)
            return new Move.Frame("run",(float)(Mth.lerp(partial,lastStride,stride)%1.0));
        return m.frame(age()+partial,phase());
    }

    @Override public void aiStep() {
        setDeltaMovement(Vec3.ZERO);
        super.aiStep();
        setDeltaMovement(Vec3.ZERO);
        fallDistance=0;
        if (gaitStart!=started()) {
            gaitStart=started();
            stride=0;
        }
        lastStride=stride;
        if (move()==Move.RUN || move()==Move.TRANSFER) {
            double dx=getX()-xo,dz=getZ()-zo;
            stride+=Math.min(.7,Math.sqrt(dx*dx+dz*dz))/(phase()==1?3.22:3.0);
        }
        var frame=animation(0);
        float[] data=HULLS.get(phase()+frame.clip());
        if (data==null) return;
        int idx=3*Math.round(frame.fraction()*(data.length/3-1));
        double radius=Mth.clamp(data[idx]*scaleFactor(),.69,phase()==3 ? 1.67 : 1.33);
        double bottom=Math.max(0,data[idx+1]*scaleFactor()-.21);
        double top=Math.max(bottom+.8,data[idx+2]*scaleFactor()+.23);
        setBoundingBox(new AABB(getX()-radius,getY()+bottom,getZ()-radius,
                                getX()+radius,getY()+top,getZ()+radius));
    }

    @Override public EntityDimensions getDimensions(Pose pose) {
        return switch (phase()) {
            case 2 -> EntityDimensions.scalable(1.55f,3.34f);
            case 3 -> EntityDimensions.scalable(1.38f,2.58f);
            default -> EntityDimensions.scalable(1.17f,2.43f);
        };
    }

    @Override public boolean isPickable() { return mode()==Mode.FIGHT && !exhausted && super.isPickable(); }
    @Override public boolean isAttackable() { return mode()==Mode.FIGHT && !exhausted; }
    @Override public boolean isPushable() { return false; }
    @Override protected void pushEntities() {}
    @Override public boolean canBeAffected(MobEffectInstance effect) { return false; }
    @Override public boolean canChangeDimensions() { return false; }
    @Override public void checkDespawn() {}
    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public boolean shouldRenderAtSqrDistance(double squared) { return squared < 160*160; }

    public long blockedAt() { return entityData.get(BLOCKED_AT); }

    static Vec3 socket(Move move,int tick,int index) {
        var frame=move.frame(tick,move.form);
        float[] samples=SOCKETS.get(move.form+frame.clip());
        if (samples==null) throw new IllegalStateException(frame.clip());
        float f=frame.fraction()*(samples.length/9-1);
        int j=(int)f*9+index*3, k=Math.min(j+9,samples.length-9+index*3);
        float a=f-(int)f;
        return new Vec3(Mth.lerp(a,samples[j],samples[k]),Mth.lerp(a,samples[j+1],samples[k+1]),
                        Mth.lerp(a,samples[j+2],samples[k+2]));
    }

    private static Map<String,float[]> readFrames(String table,int expected,int stride) {
        Map<String,float[]> result=new HashMap<>();
        for (int phase=1;phase<=3;phase++) {
            String path="/data/ssjjrpg/rebirth/"+table+phase+".bin";
            try (var stream=Agent.class.getResourceAsStream(path)) {
                if (stream==null) throw new IOException("Missing "+path);
                var in=new DataInputStream(new BufferedInputStream(stream));
                if (in.readInt()!=expected) throw new IOException(path);
                int count=in.readInt();
                for (int c=0;c<count;c++) {
                    String name=in.readUTF();
                    int length=in.readInt();
                    if (length<=0 || length>1000) throw new IOException(name);
                    float[] frames=new float[length*stride];
                    for (int j=0;j<frames.length;j++) frames[j]=in.readFloat();
                    result.put(phase+name,frames);
                }
            } catch (IOException e) { throw new IllegalStateException(e); }
        }
        return Map.copyOf(result);
    }
}
