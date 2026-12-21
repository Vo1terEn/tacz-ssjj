package cn.ssjjrebirth;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A party shares one encounter per server level. The checkpoint includes
 * difficulty, vitality and open portals. Actors are reconstituted on entry,
 * so neither a save in the middle of a dash nor a chunk unload duplicates them.
 */
public final class Raid extends SavedData {
    private static final TicketType<Integer> ACTOR = TicketType.create("ssjj_rebirth_actor",Integer::compare,40);
    private final ServerBossEvent bar=new ServerBossEvent(Component.empty(),
        BossEvent.BossBarColor.RED,BossEvent.BossBarOverlay.PROGRESS);
    private final Map<UUID,Vec3> lastSafe=new HashMap<>();
    private final Map<AttackPattern.Zone,Set<UUID>> struck=new HashMap<>();
    private final Trials trials=new Trials();
    private final Pins pins=new Pins();
    private ArenaDifficulty difficulty=ArenaDifficulty.NORMAL;
    private boolean started;
    private int phase=1;
    private float remaining=Agent.UNITS;
    private Agent boss;
    private boolean prepared;
    private BattleRules rules;
    private int nextAttack,sequence,leg;
    private List<Vec3> retreat=List.of();
    private Vec3 chase;
    private int liftHeight;
    private boolean raising,holdDeck;
    private UUID linked;
    private final Map<UUID,Integer> beamHits=new HashMap<>();
    private List<ServerPlayer> fighters=List.of();
    private boolean transitioning;

    public static Raid get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Raid::read,Raid::new,"ssjj_rebirth_106004");
    }

    private static Raid read(CompoundTag tag) {
        var raid=new Raid();
        raid.phase=Mth.clamp(tag.getInt("phase"),1,4);
        float hp=tag.getFloat("remaining");
        raid.remaining=Float.isFinite(hp) && hp>0 ? Math.min(hp,Agent.UNITS) : Agent.UNITS;
        raid.difficulty=ArenaDifficulty.byId(tag.getInt("difficulty"));
        raid.started=tag.getBoolean("started") || raid.phase>1 || raid.remaining<Agent.UNITS;
        if (raid.phase==3) raid.trials.read(tag);
        return raid;
    }

    @Override public CompoundTag save(CompoundTag tag) {
        tag.putInt("phase",phase);
        tag.putFloat("remaining",remaining);
        tag.putInt("difficulty",difficulty.id);
        tag.putBoolean("started",started);
        if (phase==3) trials.save(tag);
        return tag;
    }

    public int phase() { return phase; }
    private BattleRules.Form form() { return rules.forms().get(phase-1); }

    private float budget() { return form().hp()*difficulty.health; }
    private float attack() { return form().damage()*difficulty.attack; }
    public ArenaDifficulty difficulty() { return difficulty; }
    public boolean canSelectDifficulty() { return phase==1 && !started && !transitioning; }

    boolean select(ArenaDifficulty option) {
        if (!canSelectDifficulty()) return false;
        difficulty=option;
        if (boss!=null && !boss.isRemoved()) boss.form(phase,budget(),remaining);
        setDirty();
        return true;
    }

    void prepare(ServerLevel level) {
        if (prepared) return;
        rules=BattleRules.read(level);
        if (phase==2) Lifts.move(level,0);
        if (phase==4) {
            phase=1;
            started=false;
            remaining=Agent.UNITS;
            setDirty();
        }
        RebirthMap.gates(level,phase);
        prepared=true;
        transitioning=false;
    }

    boolean pinned(ServerPlayer p) { return pins.contains(p); }

    boolean strike(ArenaTarget object,ServerPlayer attacker) {
        return object.kind()==ArenaTarget.Kind.SPEAR ? pins.strike(object,attacker) : trials.strike(object,attacker);
    }

    void remove(ServerPlayer p) {
        pins.release(p);
        trials.remove(p);
        lastSafe.remove(p.getUUID());
        bar.removePlayer(p);
    }

    public void tick(ServerLevel level) {
        // Resolve a lethal health write or Entity.kill() before the usual
        // respawn path. A chunk unload / discard must never advance a room.
        if (boss!=null && !transitioning && boss.mode()==Agent.Mode.FIGHT &&
                (boss.exhausted() || boss.getRemovalReason()==net.minecraft.world.entity.Entity.RemovalReason.KILLED)) {
            cleared(level);
            return;
        }
        var players=level.players();
        if (players.isEmpty()) {
            if (prepared) {
                pins.clear();
                trials.stopRuns(false);
                resetLift(level);

                bar.removeAllPlayers();
                if (boss!=null && !boss.isRemoved()) boss.discard();
                boss=null;
                lastSafe.clear();
                fighters=List.of();
                prepared=false;
            }
            return;
        }
        prepare(level);
        pins.tick(level);
        if (phase==3 && boss!=null && !boss.isRemoved() && !transitioning && boss.mode()==Agent.Mode.FIGHT)
            trials.tick(level,boss);
        for (var p:players) {
            if (trials.visiting(p)) continue;
            if (p.hasEffect(Rebirth.pinned) && !pinned(p)) p.removeEffect(Rebirth.pinned);
            guard(p);
            if (phase>=2) Security.test(p);
        }
        if (phase==4 && !transitioning) return;
        if (boss==null || boss.isRemoved()) {
            resetLift(level);
            if (transitioning) {
                transitioning=false;
                if (phase==4) return;
            }
            spawn(level);
        }
        if (boss==null) return;
        if (level.getGameTime()%12==0 || transitioning) {
            level.getChunkSource().addRegionTicket(ACTOR,boss.chunkPosition(),2,0);
        }
        if (transitioning) {
            retire(level);
            return;
        }
        var room=RebirthMap.room(phase);
        fighters=players.stream().filter(p -> p.isAlive() && !p.isSpectator() && !trials.visiting(p) && room.contains(p.position())).toList();
        if (phase==3 && boss.mode()==Agent.Mode.FIGHT && (!fighters.isEmpty() || trials.occupied())) {
            trials.advance(level,boss,fighters);
            setDirty();
        }
        for (var p:List.copyOf(bar.getPlayers())) if (!fighters.contains(p) && !trials.visiting(p)) bar.removePlayer(p);
        if (remaining!=boss.getHealth()) {
            remaining=boss.getHealth();
            setDirty();
        }
        bar.setProgress(Mth.clamp(remaining/Agent.UNITS,0,1));
        if (fighters.isEmpty()) {
            if (trials.occupied()) {
                // Nobody left to target. Preserve the current cycle and the
                // portal mask until the team returns from the side chambers.
                if (boss.move()!=Move.IDLE) {
                    boss.cast(Move.IDLE,boss.position(),sequence);
                    nextAttack=form().rest();
                }
                return;
            }
            if (boss.mode()==Agent.Mode.FIGHT) {
                resetLift(level);
                trials.stopRuns(false);
                boss.doors(trials.mask());
                boss.mode(Agent.Mode.WAIT);
                boss.setPos(room.centre());
                boss.cast(Move.IDLE,boss.position(),0);
                faceEntry();
            }
            return;
        }
        if (boss.mode()==Agent.Mode.WAIT) {
            started=true;
            setDirty();
            boss.mode(Agent.Mode.FIGHT);
            boss.cast(Move.IDLE,boss.position(),0);
            nextAttack=phase==1?51:38;
            sequence=0;
            for (var p:fighters) p.displayClientMessage(Component.translatable("rebirth.form."+phase)
                .withStyle(ChatFormatting.RED),true);
        }
        for (var p:fighters) if (!bar.getPlayers().contains(p)) bar.addPlayer(p);
        fight(level);
    }

    private void guard(ServerPlayer p) {
        if (!p.isAlive()) return;
        var at=p.position();
        if (RebirthMap.allowed(phase,at)) {
            if (p.onGround()) lastSafe.put(p.getUUID(),at);
            return;
        }
        var back=lastSafe.get(p.getUUID());
        if (back==null || !RebirthMap.allowed(phase,back)) back=RebirthMap.checkpoint(Math.min(3,phase));
        p.stopRiding();
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance=0;
        p.connection.teleport(back.x,back.y+.02,back.z,p.getYRot(),p.getXRot());
        p.displayClientMessage(Component.translatable("rebirth.locked").withStyle(ChatFormatting.RED),true);
    }

    private void spawn(ServerLevel level) {

        Vec3 centre=RebirthMap.room(phase).centre();
        ChunkPos chunk=new ChunkPos(BlockPos.containing(centre));
        level.getChunkSource().addRegionTicket(ACTOR,chunk,2,0);
        level.getChunk(chunk.x,chunk.z);
        boss=Rebirth.agent.create(level);
        if (boss==null) throw new IllegalStateException("Cannot create rebirth agent");
        boss.setPos(centre);
        boss.form(phase,budget(),remaining);
        boss.doors(trials.mask());
        faceEntry();
        bar.setName(Component.translatable("rebirth.form."+phase));
        if (!level.addFreshEntity(boss)) boss=null;
    }

    private void faceEntry() {
        boss.lookAtPoint(phase==3 ? RebirthMap.checkpoint(3) : boss.position().add(0,0,-3));
    }

    boolean acceptsHit(Agent actor) {
        return actor==boss && !transitioning && !fighters.isEmpty() && actor.mode()==Agent.Mode.FIGHT;
    }

    private void resetLift(ServerLevel level) {
        raising=holdDeck=false;
        linked=null;
        beamHits.clear();
        if (liftHeight==0) return;
        Lifts.move(level,0);
        liftHeight=0;
        if (boss!=null) boss.lift(0);
    }

    private void animateLift(ServerLevel level) {
        if (phase!=2 || (level.getGameTime()&1)!=0) return;
        int goal=raising?Lifts.MAX:0;
        int next=liftHeight+Integer.signum(goal-liftHeight);
        if (next==liftHeight) return;
        Lifts.move(level,next);
        liftHeight=next;
        boss.lift(next);
    }

    private void fight(ServerLevel level) {
        animateLift(level);
        var target=fighters.stream().min(Comparator.comparingDouble(p -> p.distanceToSqr(boss))).orElseThrow();
        var here=boss.position();
        var move=boss.move();
        var room=RebirthMap.room(phase);
        var tuning=form();
        if (!move.skill()) {
            var destination=room.clamp(target.position(),1.3);
            if (phase==1 && nextAttack>6 && !Pillars.clear(here,destination)) {
                if (chase==null || here.distanceToSqr(chase)<.02 || !Pillars.clear(here,chase))
                    chase=Pillars.path(here,destination).get(0);
            } else chase=null;
            var heading=chase!=null?chase:destination;

            Move attack=tuning.attacks().get(sequence%tuning.attacks().size());
            double distance=AttackPattern.flatDistance(here,target.position());
            boolean central=attack==Move.PRISM || attack==Move.RING;
            if (central && here.distanceToSqr(room.centre())>.00001) {
                // Both the expanding wave and the three columns are centred on the room.
                Vec3 centre=room.centre();
                Vec3 delta=centre.subtract(here);
                boss.lookAtPoint(centre);
                if (boss.move()!=Move.RUN) boss.cast(Move.RUN,centre,sequence);
                double step=Math.min(delta.length(),tuning.moveSpeed());
                boss.setPos(here.add(delta.normalize().scale(step)));
                nextAttack=Math.max(7,nextAttack-1);
                return;
            }
            boss.lookAtPoint(heading);
            boolean closing=attack==Move.CLEAVE && distance>3.3 && nextAttack>-66;
            if (--nextAttack<=0 && !closing) {
                if (attack==Move.VAULT) destination=landing(level,room,here,destination);
                // Preserve altitude if the player has ridden one of the covers.
                if (phase==2) destination=new Vec3(destination.x,Mth.clamp(target.getY(),64,67.75),destination.z);
                cast(attack,destination);
                if (attack==Move.LINK) linked=target.getUUID();
            } else if (!central && (closing || nextAttack>5 && nextAttack<(sequence==0?42:phase==1?48:25))) {
                Vec3 dir=AttackPattern.direction(here,heading);
                boolean strafe=phase==2 && distance<14;
                if (strafe) dir=dir.yRot(sequence%2==0?1.55f:-1.55f);
                if (phase!=2 && distance<(phase==3?3.3:3.1)) {
                    idle(here);
                    return;
                }
                double speed=tuning.moveSpeed()*(strafe?.53:1);
                if (chase!=null) speed=Math.min(speed,here.distanceTo(chase));
                var pos=room.clamp(here.add(dir.scale(speed)),phase==3?10:1.25);
                if (here.distanceToSqr(pos)>.00001 && standable(level,pos) && (phase!=1 || Pillars.clear(here,pos))) {
                    boss.setPos(pos);
                    Move walk=strafe?Move.WALK:Move.RUN;
                    if (boss.move()!=walk) boss.cast(walk,pos,sequence);
                } else idle(here);
            } else idle(here);
            return;
        }

        int t=boss.age();
        if (move==Move.PRISM && t>=122 && t<move.impact && (t-122)%7==0) {
            int index=((t-122)/7)%fighters.size();
            OrbShot.launch(level,boss,fighters.get(index),attack());
        }
        if (phase==2) {
            raising=switch (move) {
                case LINK -> t>=19 && t<move.length-33;
                case RING -> t>=5;
                case SHIELD -> holdDeck && t<move.length-31;
                default -> false;
            };
        }
        Vec3 position=AttackPattern.travel(move,boss.origin(),boss.aim(),t);
        if (position.distanceToSqr(here)>.0001 && (phase==2 || standable(level,position))) boss.setPos(position);
        var zones=boss.zones();
        for (int slot=0;slot<zones.size();slot++) {
            var zone=zones.get(slot);
            if (boss.stuck(slot)) continue;
            if (!zone.damaging(t)) continue;
            if (zone.kind()==AttackPattern.Kind.LINK) {
                trackBeam(level,target,zone,t);
                continue;
            }
            if (zone.kind()==AttackPattern.Kind.SPEAR) {
                ServerPlayer victim=null;
                for (var p:fighters) {
                    if (p.isCreative() || !zone.hits(p.position(),t)) continue;
                    if (victim==null || p.distanceToSqr(zone.start())<victim.distanceToSqr(zone.start())) victim=p;
                }
                if (victim!=null && !blocked(level,zone.start(),victim.getBoundingBox().getCenter())) {
                    boss.intercept(slot);
                    pins.hit(victim,zone.start(),slot);
                    victim.hurt(level.damageSources().mobAttack(boss),attack());
                }
                continue;
            }
            var seen=struck.computeIfAbsent(zone,z -> new HashSet<>());
            for (var p:fighters) {
                if (seen.contains(p.getUUID()) || !zone.hits(p.position(),t)) continue;
                Vec3 start=zone.start();
                if (zone.kind()==AttackPattern.Kind.RAIN || zone.kind()==AttackPattern.Kind.LAND)
                    start=zone.end().add(0,1,0);
                if (zone.kind()!=AttackPattern.Kind.RING && blocked(level,start,p.position().add(0,.91,0))) continue;
                if (p.hurt(level.damageSources().mobAttack(boss),attack())) seen.add(p.getUUID());
            }
        }
        if (t>=move.length) {
            if (move==Move.RING && tuning.attacks().get(sequence%tuning.attacks().size())==Move.SHIELD) {
                // At 01:49 the shield opens over the still-raised centre deck.
                holdDeck=true;
                cast(Move.SHIELD,target.position());
                return;
            }
            if (move==Move.RING) boss.setPos(room.centre());
            holdDeck=raising=false;
            boss.cast(Move.IDLE,boss.position(),sequence);
            nextAttack=tuning.rest();
        }
    }

    private void trackBeam(ServerLevel level,ServerPlayer fallback,AttackPattern.Zone beam,int age) {
        ServerPlayer tracked=fallback;
        for (var p:fighters) if (p.getUUID().equals(linked)) { tracked=p; break; }
        linked=tracked.getUUID();
        Vec3 start=beam.start(),aim=tracked.getBoundingBox().getCenter();
        // One server ray against the actual rising deck and posts, shared by
        // the visible end spark and the hit test for everybody in its path.
        var hit=level.clip(new ClipContext(start,aim,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,boss));
        Vec3 end=hit.getLocation();
        boss.beam(end);
        for (var p:fighters) {
            if (age<beamHits.getOrDefault(p.getUUID(),0)) continue;
            var body=p.getBoundingBox().inflate(beam.radius());
            if (!body.contains(end) && body.clip(start,end).isEmpty()) continue;
            if (p.hurt(level.damageSources().mobAttack(boss),attack()))
                beamHits.put(p.getUUID(),age+20);
        }
    }

    private void idle(Vec3 here) {
        if (boss.move()!=Move.IDLE) boss.cast(Move.IDLE,here,sequence);
    }

    // Keep a gap in front of the camera. Test the landing before takeoff,
    // including a target standing by a pillar or backed into a corner.
    private Vec3 landing(ServerLevel level,RebirthMap.Room room,Vec3 from,Vec3 target) {
        var dir=AttackPattern.direction(target,from);
        double gap=phase==3?3.15:2.45;
        for (int i=0;i<12;i++) {
            var offset=dir.yRot((i%2==0?1:-1)*((i+1)/2)*Mth.PI/6);
            var at=room.clamp(target.add(offset.scale(gap)),phase==3?5:2.3);
            if (AttackPattern.flatDistance(at,target)<gap-.15 || !standable(level,at) ||
                    (phase==1 && !Pillars.clear(from,at))) continue;
            boolean clear=true;
            for (var p:fighters) if (AttackPattern.flatDistance(p.position(),at)<gap-.3) clear=false;
            if (clear) return at;
        }
        return room.clamp(from,2.3);
    }

    private static boolean standable(ServerLevel level,Vec3 at) {
        var b=BlockPos.containing(at.add(0,.65,0));
        return level.getBlockState(b).getCollisionShape(level,b).isEmpty()
            && level.getBlockState(b.above()).getCollisionShape(level,b.above()).isEmpty();
    }

    private boolean blocked(ServerLevel level,Vec3 from,Vec3 to) {
        return level.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,boss))
            .getType()==HitResult.Type.BLOCK;
    }

    private void cast(Move move,Vec3 aim) {
        chase=null;
        struck.clear();
        beamHits.clear();
        linked=null;
        boss.cast(move,aim,++sequence);
    }

    void shieldBroken(Agent actor) {
        if (actor!=boss || boss.move()!=Move.SHIELD) return;
        struck.clear();
        holdDeck=raising=false;
        boss.cast(Move.SHATTER,boss.aim(),sequence);
    }

    private void cleared(ServerLevel level) {
        trials.finish();
        pins.clear();
        boss.doors(0);
        resetLift(level);
        boss.mode(Agent.Mode.FALL);
        chase=null;
        if (boss.isRemoved()) {
            retreat=List.of();
        } else if (phase==3) boss.cast(Move.DEFEAT,boss.position(),0);
        else {
            // In the recording the first two agents turn and leave on their
            // feet. The death animation belongs only to the last form.
            var path=RebirthMap.route(phase);
            var first=path.get(0);
            var approach=phase==1 ? Pillars.path(boss.position(),first) : List.of(first);
            retreat=new ArrayList<>(approach);
            retreat.addAll(path.subList(1,path.size()));
            boss.cast(Move.IDLE,boss.position(),0);
        }
        if (!boss.isRemoved()) boss.setHealth(1f);
        bar.setProgress(0);
        bar.removeAllPlayers();

        transitioning=!boss.isRemoved();
        if (!transitioning) boss=null;
        leg=0;
        remaining=Agent.UNITS;
        phase++;
        setDirty();
        RebirthMap.gates(level,phase);
        for (var p:level.players()) {
            boolean win=phase==4;
            p.connection.send(new ClientboundSetTitlesAnimationPacket(6,37,12));
            p.connection.send(new ClientboundSetSubtitleTextPacket(Component.translatable(
                win ? "rebirth.pass.leave" : "rebirth.pursue",phase).withStyle(ChatFormatting.AQUA)));
            p.connection.send(new ClientboundSetTitleTextPacket(Component.translatable(
                win ? "rebirth.victory" : "rebirth.cleared",phase-1).withStyle(ChatFormatting.GOLD)));
            if (win) {
                p.sendSystemMessage(Component.translatable("rebirth.finish").withStyle(ChatFormatting.GOLD));
                p.playNotifySound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE,SoundSource.PLAYERS,.7f,1);
            }
        }
    }

    private void retire(ServerLevel level) {
        if (boss.mode()==Agent.Mode.FALL) {
            if (phase!=4) {
                boss.lookAtPoint(retreat.get(0));
                var at=boss.position();
                if (at.y>64) boss.setPos(at.x,Math.max(64,at.y-.28),at.z);
                if (boss.age()<6 || at.y>64.01) return;
            } else if (boss.age()<Move.DEFEAT.length) return;
            if (phase==4) {
                boss.discard();
                boss=null;
                transitioning=false;
                return;
            }
            boss.mode(Agent.Mode.TRANSFER);
            boss.cast(Move.TRANSFER,RebirthMap.room(phase).centre(),0);
        }
        var path=retreat;
        Vec3 next=path.get(leg);
        Vec3 delta=next.subtract(boss.position());
        // Keep the stride tied to ground speed and ease off before the right-angle turns.
        double speed=phase==2 ? .43 : .54;
        if (delta.length()<2) speed*=.68;
        Vec3 look=next;
        if (leg+1<path.size() && delta.length()<1.45) {
            var ahead=path.get(leg+1).subtract(next).normalize();
            look=next.add(ahead.scale((1.45-delta.length())*.70));
        }
        boss.lookAtPoint(look);
        boss.setPos(delta.length()<=speed ? next : boss.position().add(delta.normalize().scale(speed)));

        if (delta.length()<=speed && ++leg==path.size()) {
            boss.form(phase,budget(),remaining);
            faceEntry();
            bar.setName(Component.translatable("rebirth.form."+phase));
            transitioning=false;
        }
    }
}
