package cn.ssjjrebirth.client;

import cn.ssjjrebirth.Agent;
import cn.ssjjrebirth.AttackPattern;
import cn.ssjjrebirth.Move;
import cn.ssjjrebirth.Rebirth;
import cn.ssjjrebirth.RebirthMap;
import cn.ssjjrebirth.Security;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;

import static cn.ssjjrebirth.AttackPattern.*;
import static cn.ssjjrebirth.client.Draw.*;

final class Effects {
    private final Draw d;
    private final float partial;
    private final double clock;
    private Effects(RenderLevelStageEvent event,ClientLevel level) {
        d=new Draw(event);
        partial=event.getPartialTick();
        clock=level.getGameTime() + (double)partial;
    }

    static void clear() { Draw.clear(); Prefabs.clear(); }

    static void draw(RenderLevelStageEvent event,ClientLevel level) {
        var fx=new Effects(event,level);
        fx.gate(level,RebirthMap.ONE);
        fx.gate(level,RebirthMap.TWO);
        if (!level.getBlockState(new BlockPos(RebirthMap.ONE.x(),65,-41)).is(Rebirth.gate))
            fx.corridor();
        for (var e:level.entitiesForRendering()) {
            if (e instanceof Agent a) {
                fx.actor(a);
                if (a.doors()!=0) TrialEffects.portals(fx.d,a.doors(),fx.clock);
            } else if (e instanceof cn.ssjjrebirth.OrbShot shot) {
                var p=shot.getPosition(fx.partial);
                if (shot.impacted())
                    Prefabs.at(fx.d,"3/skill2_nengliangdanbaozha",shot.position(),shot.age()+fx.partial,1);
                else Prefabs.place(fx.d,"3/skill2_nengliangdan",p,shot.age()+fx.partial,shot.getDeltaMovement(),Y,1);
            } else if (e instanceof cn.ssjjrebirth.ArenaTarget target)
                TrialEffects.target(fx.d,target,fx.partial,fx.clock);
        }
        TrialEffects.drawBursts(fx.d,fx.clock);
        fx.d.finish();
    }

    private void gate(ClientLevel level,RebirthMap.Gate gate) {
        int x=gate.x();
        if (!level.getBlockState(new BlockPos(x,65,gate.z0())).is(Rebirth.gate)) return;
        double side=d.eye.x<x+.5 ? -.016 : 1.016;
        var p=new Vec3(x+side,65.95,(gate.z0()+gate.z1())*.5);
        if (!d.visible(p,4.2)) return;
        double half=(gate.z1()-gate.z0())*.5;
        d.strip(p.add(0,-1.95,0),p.add(0,2,0),Z.scale(half),0xc9121c,.37);
        for (int sign:new int[]{-1,1}) {
            for (var delta:new Vec3[]{Y.scale(sign*1.94),Z.scale(sign*half)}) {
                var edge=delta.y==0?Y:Z;
                Vec3 end=p.add(delta);
                d.solid(p.add(edge.scale(.064)),p.subtract(edge.scale(.064)),
                    end.subtract(edge.scale(.17)),end.add(edge.scale(.17)),0xe60508,.65);
                d.ray("ray",p,end,.34,0xff1308,.74);
            }
        }
        d.hoop(p,Z,Y,.34,.02,1,0x242529,1);
        d.hoop(p,Z,Y,.32,.085,1,0xb4b9b9,1);
        for (int i=0;i<4;i++) {
            Vec3 dot=p.add(Z.scale(.28).xRot(.7854f+i*Mth.HALF_PI));
            d.hoop(dot,Z,Y,.022,.022,1,0xb9141c,1);
        }
        d.hoop(p,Z,Y,.248,.248,1,0x191c1f,1);
        d.hoop(p,Z,Y,.16,.035,1,0xf03118,1);
        d.hoop(p,Z,Y,.064,.064,1,0xff4036,1);
        d.face("soft",p,Z.scale(.25),Y.scale(.25),0xff2311,.55+.25*Math.sin(clock*.15),0,1,1);
    }

    private void corridor() {
        if (d.eye.z<-78 || d.eye.z>34 || d.eye.x>2) return;
        for (var emitter:Security.LASERS) {
            Vec3 a=emitter.lens(),b=emitter.wall();
            if (a.distanceToSqr(d.eye)>56*56) continue;
            float cycle=(float)emitter.cycle(clock);
            if (cycle>=34) {
                if (cycle>=60) Prefabs.place(d,"2/changjing_xuli",a,cycle-60,b.subtract(a),Y,1);
                continue;
            }
            float alpha=Mth.clamp(Math.min(cycle+1,34-cycle)*.7f,0,1);
            Prefabs.line(d,"2/changjing_jiguang",a,b,cycle,alpha);
        }
    }

    private Vec3 joint(Agent a,int index) { return AgentRenderer.anchor(a,index,partial); }

    private void swords(Agent a,float age) {
        if (a.mode()==Agent.Mode.FALL) return;
        if (a.phase()==1) for (int i=0;i<2;i++) {
            var h=joint(a,7+i);
            // The sword model extends along local Y, the attachment's +Z
            // axis follows the hilt. Both hands have independent rotations.
            Vec3 up=joint(a,15+2*i).subtract(h).normalize();
            Vec3 front=joint(a,16+2*i).subtract(h).normalize();
            Prefabs.place(d,"1/2jiguangjian_jianshen",h,(a.tickCount+partial)%100,front,up,1);
        }
        if (a.phase()==3 && (a.move()==Move.CLEAVE || a.move()==Move.SPEARS)) {
            Vec3 h=joint(a,11);
            Vec3 dir=joint(a,19).subtract(h).normalize();
            Vec3 top=joint(a,20).subtract(h).normalize();
            Prefabs.place(d,a.move()==Move.CLEAVE?"3/zhan_jiguangjian":"3/zhan_pizhan_jian",
                h,a.move()==Move.SPEARS?age+62:age,dir,top,1);
        }
    }

    private void actor(Agent a) {
        var p=a.getPosition(partial);
        if (p.distanceToSqr(d.eye)>102*102) return;
        float age=a.age()+partial;
        if (d.visible(p,6)) swords(a,age);
        var move=a.move();
        if (a.mode()!=Agent.Mode.FIGHT || !move.skill()) return;
        Vec3 front=direction(a.origin(),a.aim());
        switch (move) {
            case VAULT -> {
                if (age>=19 && age<move.impact)
                    Prefabs.place(d,"1/4tiaopi_tuidong",joint(a,10),age-19,front,Y,1);
            }
            case VERTICAL -> {
                if (age<move.impact) Prefabs.place(d,"1/5cuihuidaji_xuli",p,age,front,Y,1);
            }
            case LINK -> {
                if (age>=move.impact-22 && age<move.impact)
                    Prefabs.at(d,"2/skill1_juneng",joint(a,5),age-move.impact+22,1);
            }
            case SHIELD,SHATTER -> {
                var at=p.add(front.scale(.95));
                if (a.shield()>0) {
                    Prefabs.place(d,"2/skill4_hudun",at,age,front,Y,1);
                    float hit=(float)(clock-a.blockedAt());
                    if (hit<12) Prefabs.place(d,"2/skill4_hd_shouji",at.add(0,1.55,0),hit,front,Y,1);
                } else if (move==Move.SHATTER) {
                    Prefabs.place(d,"2/skill4_hd_posui",at.add(0,1.55,0),age,front,Y,1);
                }
            }
            case PRISM -> columns(a.origin(),age);
            case SPEARS -> {
                float swing=age>=40?age-40:age;
                if (swing>=19 && swing<40)
                    Prefabs.place(d,"3/skill4_zadi",p.add(0,.05,0),swing-19,front,Y,1);
            }
            default -> {}
        }
        var zones=a.zones();
        for (int i=0;i<zones.size();i++) {
            Zone z=zones.get(i);
            if (age>=z.launch() && !a.stuck(i)) effect(a,z,age);
        }
    }

    private void effect(Agent a,Zone zone,float age) {
        Vec3 from=zone.start(),to=zone.end(),p=zone.current(age);
        Vec3 motion=to.subtract(from);
        float live=age-zone.launch(),after=age-zone.impact();
        switch (zone.kind()) {
            case RAIN -> rain(from,live,a.seed());
            case WAVE,BLADE -> {
                if (after>=0) return;
                boolean horizontal=zone.kind()==Kind.BLADE;
                // The daopo prefab contains its own 90-degree parent rotation.
                // Use local +X as the motion axis in both cases.
                Prefabs.place(d,horizontal?"1/5cuihuidaji_daopo":"1/2jiguangjian_daoguang",p,live,motion,Y,1);
            }
            case LINK -> {
                if (age>zone.last()) return;
                to=a.beam();
                Prefabs.at(d,"2/skill1_qiu",from,live,1);
                Prefabs.line(d,"2/skill1_shexian",from,to,live,1);
                Prefabs.at(d,"2/skill1_huohua",to,live,1);
            }
            case RING -> {
                if (age<=zone.last()) Prefabs.ring(d,from.add(0,.31,0),zone.ringRadius(age),after);
            }
            case DISC -> {
                if (after<0) Prefabs.place(d,"2/skill4_dandao",p,live,motion,Y,1);
            }
            case CANNON,FIREBALL -> {
                boolean cannon=zone.kind()==Kind.CANNON;
                if (after<0)
                    Prefabs.place(d,cannon?"2/pugong_dandao":"3/skill3_dandao",p,live,motion,Y,1);
                else if (after<18)
                    Prefabs.at(d,cannon?"2/pugong_dandaobaozha":"3/skill3_dandaobaozha",to,after,1);
            }
            case SPEAR -> {
                if (after<0) Prefabs.place(d,"3/skill4_dandao",p,live,motion,Y,1);
                else {
                    if (after<11) Prefabs.at(d,"3/skill4_baodian",to.add(0,.04,0),after,1);
                    Prefabs.place(d,"3/skill4_dimian",to.add(0,.035,0),after,direction(from,to),Y,1);
                }
            }
            default -> {}
        }
    }

    private void columns(Vec3 centre,float age) {
        // The clip translates Box001 vertically by 20.85 m. The ground
        // hides its lower part as it rises, so the texture is never stretched.
        if (age>=8 && age<Move.PRISM.impact) for (int i=0;i<3;i++) {
            Vec3 v=AttackPattern.column(centre,i);
            if (age<158) Prefabs.at(d,"3/skill2_nengliangzhu",v,age-8,1);
            else Prefabs.at(d,"3/skill2_nengliangzhuxiaosan",v,age-158,1);
        }
        if (age<ORB_RISE) return;
        var orb=AttackPattern.orb(centre,age);
        if (age<Move.PRISM.impact) {
            Prefabs.at(d,"3/skill2_nengliangqiu",orb,age-ORB_RISE,1);
        } else if (age<ORB_GONE) {
            float t=age-Move.PRISM.impact;
            Prefabs.at(d,"3/skill2_nengliangqiu_yaohuang",orb,t,Mth.clamp((t+2)/5,.12f,1));
        } else Prefabs.at(d,"3/skill2_nengliangqiubaozha",orb,age-ORB_GONE,1);
    }

    private void rain(Vec3 origin,float age,int seed) {
        if (age>41 || !d.visible(origin,11)) return;
        // 10141, scale .5. Use the exported cone's radius, initial burst,
        // four-tick blade lifetime and 75/s rate with stable disk sampling.
        int last=Math.min(142,30+(int)(age*3.75));
        for (int i=0;i<last;i++) {
            float tick=age-Math.max(0,(i-29)/3.75f);
            if (tick<0 || tick>11) continue;
            double angle=i*2.399963229728653+seed;
            double radius=7.5*Math.sqrt(((i*73+19)%143)/143.0);
            var pos=origin.add(radius*Math.cos(angle),.025,radius*Math.sin(angle));
            if (!d.visible(pos,4.5)) continue;
            if (tick<4) {
                float tilt=(float)(Math.sin(angle*7)*.63);
                Prefabs.basis(d,"1/4tiaopi_jiguangzheng",pos,tick,X.zRot(tilt).scale(.5),
                    Y.zRot(tilt).scale(.5),Z.scale(.5),1,false,0);
            } else {
                // The subemitter planes and smoke originate at impact.
                for (int layer=3;layer<=6;layer++) {
                    Prefabs.basis(d,"1/4tiaopi_jiguangzheng",pos,tick-4,X.scale(.5),
                        Y.scale(.5),Z.scale(.5),1,false,layer);
                }
            }
        }
    }
}
