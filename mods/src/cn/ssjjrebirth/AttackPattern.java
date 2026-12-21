package cn.ssjjrebirth;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Shared motion and contact samples. No separately drawn warning areas. */
public final class AttackPattern {
    private AttackPattern() {}
    public enum Kind { RAIN, BLADE, LAND, WAVE, CANNON, LINK, RING, DISC, SWORD, SPEAR, FIREBALL }

    public record Zone(Kind kind,Vec3 start,Vec3 end,double radius,int launch,int impact,int last) {
        public float progress(float age) {
            return Mth.clamp((age-launch)/Math.max(1,impact-launch),0f,1f);
        }
        public Vec3 current(float age) { return start.lerp(end,progress(age)); }
        public boolean moving() {
            return switch(kind) {
                case BLADE,WAVE,CANNON,DISC,SPEAR,FIREBALL -> true;
                default -> false;
            };
        }
        public double ringRadius(float age) {
            return 36*Mth.clamp((age-impact)/Math.max(1,last-impact),0f,1f);
        }
        boolean damaging(int age) { return age>=(moving()?launch:impact) && age<=last; }
        boolean hits(Vec3 feet,int t) {
            Vec3 centre=feet.add(0,.9,0);
            if (kind==Kind.RING) {
                // A low, expanding annulus. It passes below anyone riding a deck.
                double distance=flatDistance(feet,start);
                return feet.y<start.y+1.75 && feet.y>=start.y-.85
                    && Math.abs(distance-ringRadius(t))<=radius+.30;
            }
            if (kind==Kind.LINK || kind==Kind.SWORD) {
                Vec3 delta=end.subtract(start);
                double along=Mth.clamp(centre.subtract(start).dot(delta)/Math.max(.0001,delta.lengthSqr()),0,1);
                Vec3 v=start.add(delta.scale(along)).subtract(centre);
                return v.horizontalDistance()<radius+.3 && Math.abs(v.y)<.94+radius;
            }
            if (kind==Kind.BLADE || kind==Kind.WAVE) {
                Vec3 dir=direction(start,end),delta=centre.subtract(current(t));
                double across=Math.abs(delta.x*dir.z-delta.z*dir.x);
                return Math.abs(delta.dot(dir))<=1.3 && across<=radius+.3 &&
                       Math.abs(delta.y)<(kind==Kind.WAVE?2.85:1.18);
            }
            if (kind==Kind.RAIN || kind==Kind.LAND) return flatDistance(feet,end)<radius+.3;
            // A projectile advances more than a player's width on some ticks.
            // Test the entire swept interval to avoid gaps between samples.
            Vec3 a=current(t-1),delta=current(t).subtract(a);
            double f=Mth.clamp(centre.subtract(a).dot(delta)/Math.max(.00001,delta.lengthSqr()),0,1);
            Vec3 diff=centre.subtract(a.add(delta.scale(f)));
            return diff.horizontalDistance()<=radius+.3 && Math.abs(diff.y)<=radius+.9;
        }
    }

    static double flatDistance(Vec3 a,Vec3 b) { return Math.hypot(a.x-b.x,a.z-b.z); }

    public static Vec3 direction(Vec3 from,Vec3 aim) {
        Vec3 d=new Vec3(aim.x-from.x,0,aim.z-from.z);
        return d.lengthSqr()<.001 ? new Vec3(0,0,1) : d.normalize();
    }

    public static double elevation(Move m,float t) {
        if (m==Move.RING) {
            float f=Mth.clamp((t-5)/31,0,1);
            return 3.75*f*f*(3-2*f);
        }
        if (m!=Move.LINK && m!=Move.SHIELD) return 0;
        float f=Mth.clamp(Math.min((t-12)/31,(m.length-t)/23),0,1);
        return 3.75*f*f*(3-2*f);
    }

    public static Vec3 travel(Move move, Vec3 from, Vec3 aim,float age) {
        if (move==Move.VAULT) {
            double f=Mth.clamp((age-20)/35,0,1);
            return from.lerp(aim,f*f*(3-2*f)).add(0,5.9*4*f*(1-f),0);
        }
        if (move==Move.SHATTER) return new Vec3(from.x,Mth.lerp(Mth.clamp(age/18,0,1),from.y,64),from.z);
        if (move==Move.SHIELD && from.y>64.1)
            return new Vec3(from.x,64+Math.min(from.y-64,3.75)*Mth.clamp((move.length-age)/23,0,1),from.z);
        return from.add(0,elevation(move,age),0);
    }

    // boss3-1, 22..35 s. The blue core, then the red-black shell, are
    // visual cues. Only the shots launched by the blue core can hit players.
    public static final int ORB_RISE=116, ORB_GONE=240;

    public static Vec3 orb(Vec3 centre,float age) {
        return centre.add(0,Mth.lerp(Mth.clamp((age-ORB_RISE)/12,0,1),3.2,9.95),0);
    }

    // The three distinct columns visible at 02:48..02:54 are at different
    // depths. The imported Box001 is 5 x 20 x 5 m before its rise animation.
    public static Vec3 column(Vec3 centre,int i) {
        return centre.add(i==0?0:i==1?8.66:-8.66,0,i==0?10:-5);
    }

    private static Vec3 muzzle(Move move,Vec3 from,Vec3 dir,int t,int socket) {
        var v=Agent.socket(move,t,socket);
        return travel(move,from,from,t).add(dir.scale(v.z)).add(dir.z*v.x,v.y,-dir.x*v.x);
    }

    private static Zone shot(Kind kind,Vec3 from,Vec3 aim,int age,double speed,double radius,int until) {
        int reach=Math.min(until-1,age+Math.max(2,(int)Math.ceil(from.distanceTo(aim)/speed)));
        return new Zone(kind,from,aim,radius,age,reach,reach);
    }

    public static List<Zone> describe(Move move,Vec3 from,Vec3 aim,int seed) {
        if (!move.skill()) return List.of();
        var list=new ArrayList<Zone>();
        int t=move.impact;
        Vec3 dir=direction(from,aim),side=new Vec3(dir.z,0,-dir.x);
        Vec3 torso=aim.add(0,.92,0);
        switch (move) {
            case RAIN -> {
                // Event 10141: cone radius 1500 cm, effectScale .5, length 1.5 s.
                list.add(new Zone(Kind.RAIN,from,from,7.5,t,t+3,t+30));
            }
            case HORIZONTAL,VERTICAL -> {
                boolean vertical=move==Move.VERTICAL;
                for (int sign=vertical?-1:0;sign<=1;sign+=2) {
                    Vec3 p=from.add(0,vertical?1.85:1.22,0).add(side.scale(sign*.69));
                    list.add(new Zone(vertical?Kind.WAVE:Kind.BLADE,p,p.add(dir.scale(35)),
                        vertical?.45:2.18,t,t+19,t+19));
                }
            }
            case VAULT -> list.add(new Zone(Kind.LAND,from,aim,2.7,t,t,t+1));
            case SHELL -> list.add(shot(Kind.CANNON,muzzle(move,from,dir,t,0),torso,t,1.28,1.1,move.length));
            case LINK -> {
                Vec3 orb=muzzle(move,from,dir,t,0);
                list.add(new Zone(Kind.LINK,orb,torso,.2,t,t,move.length-35));
            }
            case RING -> list.add(new Zone(Kind.RING,from,from,.52,t-10,t,move.length-2));
            case SHIELD -> {
                // Repeated orange discs while the front triangle is present (01:40..01:50).
                for (int j=t;j<=move.length-35;j+=51)
                    list.add(shot(Kind.DISC,muzzle(move,from,dir,j,0),torso,j,.96,.88,move.length));
            }
            case CLEAVE -> list.add(new Zone(Kind.SWORD,from.add(0,1,0),
                from.add(dir.scale(4)).add(0,1,0),1.09,t,t,t+6));
            case SPEARS -> {
                // boss3-1 at 02:47 and 02:49: two groups on the same line of
                // fire. A player may dodge some shafts while others stick.
                for (int wave=0;wave<2;wave++) {
                    Vec3 source=muzzle(move,from,dir,t+wave*40,2);
                    for (int i=-1;i<=1;i++) {
                        Vec3 landing=aim.add(side.scale(i*.43+(wave==0?-.08:.08)));
                        list.add(shot(Kind.SPEAR,source,landing,t+wave*40,1.42,.28,move.length-10));
                    }
                }
            }
            case FIREBALL -> {
                for (int j=t;j<move.length-23;j+=54)
                    for (int arm=0;arm<2;arm++)
                        list.add(shot(Kind.FIREBALL,muzzle(move,from,dir,j,arm),
                            torso.add(side.scale(arm==0?-.63:.63)),j,1.19,1.35,move.length));
            }
            default -> {}
        }
        return List.copyOf(list);
    }
}
