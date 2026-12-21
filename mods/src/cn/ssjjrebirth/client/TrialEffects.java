package cn.ssjjrebirth.client;

import cn.ssjjrebirth.ArenaTarget;
import cn.ssjjrebirth.Chamber;
import java.util.ArrayList;
import net.minecraft.world.phys.Vec3;
import static cn.ssjjrebirth.client.Draw.*;

final class TrialEffects {
    private record Burst(Vec3 at,boolean bubble,long started) {}
    private static final ArrayList<Burst> impacts=new ArrayList<>();
    private static final Chamber[] ROOMS=Chamber.values();
    static void clear() { impacts.clear(); }
    static void burst(ArenaTarget e) {
        if (impacts.size()>32) impacts.remove(0);
        impacts.add(new Burst(e.getBoundingBox().getCenter(),e.kind()==ArenaTarget.Kind.BUBBLE,e.level().getGameTime()));
    }
    static void drawBursts(Draw d,double clock) {
        for (int i=impacts.size()-1;i>=0;i--) {
            Burst b=impacts.get(i);
            float age=(float)(clock-b.started);
            if (age>20 || age< -1) impacts.remove(i);
            else if (b.bubble) Prefabs.at(d,"3/qipaobaozha",b.at,age,1);
            else Prefabs.place(d,"3/bazi_baozha",b.at,age,Z,Y,1);
        }
    }

    static void portals(Draw d,int mask,double clock) {
        float age=(float)(clock%1200+60);
        for (var room:ROOMS) {
            Vec3 p=room.portal;
            if ((mask&room.flag)==0 || !d.visible(p,3.8)) continue;
            String key="3/zhuzi_"+room.colour;
            // Authored in metres, unlike the boss rig's centimetre clips.
            // Use the disk, halo and moving rim. The other nested particle
            // transforms are bound to the distant top of the tower.
            int tint=room==Chamber.WHITE?0xd8faff:-1;
            Prefabs.tinted(d,key,p,age,X.scale(100),Y,Z.scale(100),3.1f,false,0,tint);
            Prefabs.tinted(d,key,p.add(0,.015,0),age,X.scale(71),Y,Z.scale(71),1.8f,false,1,tint);
            Prefabs.tinted(d,key,p.add(0,.32,0),age,X.scale(116),Y.scale(37),Z.scale(116),.65f,false,5,tint);
        }
    }

    static void target(Draw d,ArenaTarget e,float partial,double clock) {
        Vec3 at=e.getPosition(partial);
        if (!d.visible(at,3.6)) return;
        float age=(float)Math.max(0,clock-e.began());
        switch (e.kind()) {
            case SPEAR -> {
                Vec3 dir=e.shaftAxis();
                Vec3 side=dir.cross(Y).normalize();
                Prefabs.basis(d,"3/skill4_dandao",at.add(0,.64,0),age,dir,side.cross(dir),side,1,false,0);
            }
            case BUBBLE -> Prefabs.basis(d,"3/qipao",at.add(0,.375,0),age%20,
                    X.scale(1.35),Y.scale(1.35),Z.scale(1.35),2.05f,false,0);
            case MARK -> {
                Vec3 p=at.add(0,.385,-.62);
                boolean green=e.light()==ArenaTarget.GREEN;
                Prefabs.basis(d,"3/bazi",p,age,Z.scale(2),Y.scale(1.83),X.scale(-1.66),3.6f,false,0);
                if (green) Prefabs.tinted(d,"3/bazi",p.add(0,0,.025),age,Z.scale(2),Y.scale(1.65),X.scale(-1.55),
                        1.4f,false,1,0x28ff68);
            }
            case PILLAR -> {
                if (e.light()==ArenaTarget.OFF) return;
                boolean red=e.light()==ArenaTarget.RED;
                int tint=e.light()==ArenaTarget.YELLOW?0xffcf24:-1;
                Prefabs.tinted(d,red?"3/dishu_red":"3/dishu_green",at.add(0,.84,0),age,
                    X.scale(1.12),Y.scale(1.04),Z.scale(1.12),.96f,false,-1,tint);
            }
        }
    }
    private TrialEffects() {}
}
