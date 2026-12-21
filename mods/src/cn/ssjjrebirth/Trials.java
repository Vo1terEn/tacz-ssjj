package cn.ssjjrebirth;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import static cn.ssjjrebirth.ArenaTarget.*;

/** The four pockets are independent. Teammates entering the same door see
 * the same targets, score and deadline. A late join never restarts a timer. */
final class Trials {
    private final Map<Chamber,Run> rooms=new EnumMap<>(Chamber.class);
    private static final int PERIOD=60*20;
    private static final int ALL=(1<<Chamber.values().length)-1;
    private int open,elapsed;

    void read(CompoundTag tag) {
        open=tag.getInt("portals")&ALL;
        elapsed=Math.max(0,Math.min(PERIOD-1,tag.getInt("portalTicks")));
    }

    void save(CompoundTag tag) {
        tag.putInt("portals",open);
        tag.putInt("portalTicks",elapsed);
    }

    int mask() { return open; }

    // Combat time advances while the whole team is in the side chambers too.
    // Sampling only free pads avoids invisible stacks and duplicate rooms.
    void advance(ServerLevel level,Agent boss,List<ServerPlayer> fighters) {
        if (++elapsed<PERIOD) return;
        elapsed=0;
        if (open==ALL) return;
        int free=ALL&~open;
        int choice=level.random.nextInt(Integer.bitCount(free));
        for (var room:Chamber.values()) if ((free&room.flag)!=0 && choice--==0) {
            open|=room.flag;
            boss.doors(open);
            var line=Component.translatable("rebirth.trials.open",room.number,
                Component.translatable("rebirth.chamber."+room.number),boss.reduction())
                .withStyle(ChatFormatting.AQUA);
            for (var p:fighters) p.displayClientMessage(line,true);
            return;
        }
    }

    boolean visiting(ServerPlayer p) {
        for (var run:rooms.values()) if (run.members.containsKey(p.getUUID())) return true;
        return false;
    }

    boolean occupied() { return !rooms.isEmpty(); }

    void remove(ServerPlayer p) {
        for (var run:rooms.values()) run.members.remove(p.getUUID());
    }

    void stopRuns(boolean sendBack) {
        for (var run:rooms.values()) run.close(sendBack,false);
        rooms.clear();
    }

    void finish() {
        stopRuns(true);
        open=elapsed=0;
    }

    boolean strike(ArenaTarget object,ServerPlayer p) {
        for (var run:rooms.values()) if (run.members.containsKey(p.getUUID()))
            return run.hit(object,p);
        return false;
    }

    void tick(ServerLevel level,Agent boss) {
        if (open==0 && rooms.isEmpty()) return;
        for (var p:level.players()) {
            if (!p.isAlive() || p.isSpectator() || visiting(p) || Pins.active(p)) continue;
            for (var room:Chamber.values()) if ((open&room.flag)!=0 && room.entered(p.position())) {
                rooms.computeIfAbsent(room,k -> new Run(level,k)).enter(p);
                break;
            }
        }
        var it=rooms.values().iterator();
        while (it.hasNext()) {
            var run=it.next();
            if (!run.tick()) continue;
            it.remove();
            boolean cleared=run.score>=run.room.goal;
            if (cleared) open &= ~run.room.flag;
            run.close(true,cleared);
        }
        boss.doors(open);
    }

    private static void warp(ServerPlayer p,Vec3 to,float yaw) {
        p.stopRiding();
        p.stopUsingItem();
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance=0;
        p.connection.teleport(to.x,to.y+.02,to.z,yaw,0);
    }

    private static final class Run {
        final Chamber room;
        final ServerLevel level;
        final long start;
        final Map<UUID,ServerPlayer> members=new LinkedHashMap<>();
        final List<ArenaTarget> targets=new ArrayList<>();
        final List<Guard> soldiers=new ArrayList<>();
        int score;
        long nextChange;
        Vec3 velocity;

        Run(ServerLevel level,Chamber room) {
            this.room=room;
            this.level=level;
            start=level.getGameTime();
            // On first entry the tower can still be outside simulation distance.
            // Load only the chunks its own 24 x 25 footprint intersects.
            int x=room==Chamber.GREEN || room==Chamber.WHITE?120:24;
            int z=room==Chamber.RED || room==Chamber.WHITE?77:-18;
            for (int i=x>>4;i<=(x+23)>>4;i++) for (int j=z>>4;j<=(z+24)>>4;j++) level.getChunk(i,j);
            switch (room) {
                case GREEN -> {
                    for (double cx:Chamber.COLUMN_X) for (double cz:Chamber.COLUMN_Z)
                        place(Kind.PILLAR,new Vec3(cx,Chamber.FLOOR,cz));
                    change();
                }
                case PURPLE -> {
                    // Two ranks of 2 + 6 + 2, separated by the two wall rails.
                    for (int row=0;row<2;row++)
                        for (double dx:new double[]{-10.0,-7.85,-4.92,-2.96,-.98,.98,2.96,4.92,7.85,10.0})
                            place(Kind.MARK,new Vec3(36.25+dx,70.92+row*1.55,-17.34));
                    change();
                }
                case RED -> {
                    // Two lines on either side of the central console pair.
                    for (int i=0;i<20;i++) spawnSoldier(i);
                }
                case WHITE -> nextChange=start+16;
            }
        }

        void place(Kind kind,Vec3 at) {
            targets.add(ArenaTarget.add(level,kind,at,targets.size(),start,0));
        }

        void spawnSoldier(int index) {
            double x=27+index%5*4.55,z=89.45+(index<10?-1:1)*(7+index%10/5*3);
            Guard mob=new Guard(Rebirth.guard,level);
            mob.moveTo(x,Chamber.FLOOR+.02,z,index<10?0:180,0);
            if (!level.addFreshEntity(mob)) throw new IllegalStateException("Cannot place gunman");
            soldiers.add(mob);
        }

        void enter(ServerPlayer p) {
            members.put(p.getUUID(),p);
            warp(p,room.spawn,room.yaw);
            message();
        }

        void message() {
            long seconds=Math.max(0,(start+Chamber.LIMIT-level.getGameTime()+19)/20);
            var line=Component.translatable("rebirth.trials."+room.number,score,room.goal,seconds)
                .withStyle(seconds<=10?ChatFormatting.RED:ChatFormatting.AQUA);
            for (var player:members.values()) player.displayClientMessage(line,true);
        }

        void close(boolean sendBack,boolean cleared) {
            targets.forEach(Entity::discard);
            soldiers.forEach(Entity::discard);
            if (sendBack) for (var p:members.values()) {
                if (p.isRemoved() || !p.isAlive() || p.level()!=level) continue;
                Vec3 dir=RebirthMap.room(3).centre().subtract(room.back);
                warp(p,room.back,(float)Math.toDegrees(Math.atan2(-dir.x,dir.z)));
                p.displayClientMessage(Component.translatable(cleared?"rebirth.trials.success":"rebirth.trials.return")
                    .withStyle(cleared?ChatFormatting.GREEN:ChatFormatting.YELLOW),true);
            }
            members.clear();
        }

        void damage(ServerPlayer p) {
            p.hurt(level.damageSources().magic(),3);
        }

        boolean hit(ArenaTarget obj,ServerPlayer shooter) {
            if (score>=room.goal || !room.inside(shooter.position()) || !targets.contains(obj)
                    || level.getGameTime()>=start+Chamber.LIMIT) return false;
            switch (room) {
                case GREEN -> {
                    int light=obj.light();
                    if (light==OFF) return false;
                    obj.light(OFF);
                    if (light==RED) damage(shooter);
                    if (light==GREEN) {
                        score++;
                        nextChange=Math.min(nextChange,level.getGameTime()+8);
                    }
                }
                case PURPLE -> {
                    if (obj.light()!=GREEN) return false;
                    level.broadcastEntityEvent(obj,(byte)62);
                    obj.light(OFF);
                    score++;
                    choose(GREEN,obj);
                }
                case WHITE -> {
                    score++;
                    burst(obj);
                }
                default -> { return false; }
            }
            message();
            return true;
        }

        void choose(int light,ArenaTarget excluded) {
            int i=level.random.nextInt(targets.size());
            for (int j=0;j<targets.size();j++) {
                var t=targets.get((i+j)%targets.size());
                if (t!=excluded && t.light()==OFF) { t.light(light); break; }
            }
        }

        void change() {
            for (var t:targets) t.light(OFF);
            if (room==Chamber.GREEN) {
                choose(GREEN,null);
                choose(RED,null);
                choose(YELLOW,null);
            } else {
                for (int i=0;i<4;i++) choose(GREEN,null);
            }
            nextChange=level.getGameTime()+(room==Chamber.GREEN?53:39);
        }

        void burst(ArenaTarget bubble) {
            level.broadcastEntityEvent(bubble,(byte)62);
            targets.remove(bubble);
            bubble.discard();
            nextChange=Math.max(level.getGameTime()+10,nextChange);
        }

        void bubbles(long now) {
            if (targets.isEmpty()) {
                if (now<nextChange) return;
                var mouth=Chamber.CANNONS[level.random.nextInt(Chamber.CANNONS.length)];
                Vec3 aim=room.spawn.add((level.random.nextDouble()-.5)*14,0,(level.random.nextDouble()-.5)*14);
                Vec3 dir=AttackPattern.direction(mouth,aim);
                velocity=dir.scale(.18+.14*level.random.nextDouble()).add(0,.011,0);
                var bubble=ArenaTarget.add(level,Kind.BUBBLE,mouth.add(dir.scale(.39)).add(0,-.375,0),0,now,0);
                targets.add(bubble);
                nextChange=now+51;
                return;
            }
            var bubble=targets.get(0);
            Vec3 origin=bubble.position(),dest=origin.add(velocity);
            velocity=velocity.add(0,-.00158,0);
            boolean impact=dest.y<=Chamber.FLOOR || dest.x<120.38 || dest.x>143.62 || dest.z<77.38 || dest.z>101.62;
            if (!impact) {
                Vec3 eye=origin.add(0,.375,0);
                impact=level.clip(new ClipContext(eye,eye.add(velocity),ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,bubble)).getType()!=HitResult.Type.MISS;
            }
            if (!impact) bubble.setPos(dest);
            else {
                burst(bubble);
                for (var p:List.copyOf(members.values())) damage(p);
            }
        }

        boolean tick() {
            long now=level.getGameTime(),age=now-start;
            if (age>=Chamber.LIMIT || score>=room.goal) return true;
            for (var p:List.copyOf(members.values())) {
                if (!p.isAlive() || p.isRemoved() || p.level()!=level || p.isSpectator()) {
                    members.remove(p.getUUID());
                    continue;
                }
                if (room==Chamber.PURPLE) {
                    if (Math.abs(p.getX()-Chamber.CENTRE_X)+p.getBbWidth()*.5>=Chamber.clearance(age)) {
                        // Same face as the visible warning panels. Kill bypasses
                        // armour, totems and ordinary damage immunity frames.
                        p.kill();
                        members.remove(p.getUUID());
                        continue;
                    }
                    if (p.getZ()<-6.87) warp(p,new Vec3(p.getX(),Chamber.FLOOR,-6.81),p.getYRot());
                }
                if (!room.inside(p.position())) warp(p,room.spawn,room.yaw);
            }
            if (members.isEmpty()) return true;
            int before=score;
            switch (room) {
                case GREEN,PURPLE -> { if (now>=nextChange) change(); }
                case WHITE -> bubbles(now);
                case RED -> {
                    // Discard/unload is not a kill.
                    for (int i=soldiers.size()-1;i>=0;i--) {
                        var mob=soldiers.get(i);
                        if (mob.isDeadOrDying()) {
                            score++;
                            soldiers.remove(i);
                        } else if (mob.isRemoved()) {
                            soldiers.remove(i);
                            spawnSoldier(i);
                        } else if (!room.inside(mob.position())) mob.setPos(room.spawn);
                    }
                }
            }
            if (score!=before || age%20==0) message();
            return score>=room.goal;
        }
    }
}
