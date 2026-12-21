package cn.ssjjrebirth;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** 106004's numbered pads. Origins are the centres of the inner 3.41 m discs,
 * not the taller machinery behind them. All positions are world coordinates. */
public enum Chamber {
    WHITE(1,6,108.13,66.85,132.3,89.5,180,"blue"),
    GREEN(2,5,108.12,17.84,132.35,-5.51,180,"green"),
    PURPLE(3,20,59.12,17.85,36.25,2.8,180,"purple"),
    RED(4,20,59.12,66.85,36.32,89.4,180,"red");

    public static final int LIMIT=1200;
    public static final double FLOOR=68.8125, CENTRE_X=36.25;
    public static final double[] COLUMN_X={124.33,129.70,135.05,140.45};
    public static final double[] COLUMN_Z={-13.56,-8.23,-2.89,2.47};
    public static final Vec3[] CANNONS={
        new Vec3(121.24,73.93,81.03),new Vec3(121.24,73.93,89.22),new Vec3(121.24,73.93,97.66),
        new Vec3(123.94,73.93,77.83),new Vec3(132.40,73.93,77.83),new Vec3(140.56,73.93,77.83),
        new Vec3(143.55,73.93,81.05),new Vec3(143.55,73.93,89.20),new Vec3(143.55,73.93,97.66),
        new Vec3(140.54,73.93,101.0),new Vec3(132.4,73.93,101.0),new Vec3(123.94,73.93,101.0)
    };
    public final Vec3 portal,spawn,back;
    public final int flag,goal,number;
    public final float yaw;
    public final String colour;

    Chamber(int n,int goal,double x,double z,double sx,double sz,float yaw,String colour) {
        this.number=n;
        this.flag=1<<(n-1);
        this.goal=goal;
        this.colour=colour;
        portal=new Vec3(x,68.84,z);
        spawn=new Vec3(sx,68.8125,sz);
        back=new Vec3(x+(x<83?4:-4),68.94,z+(z<42?4:-4));
        this.yaw=yaw;
    }

    public boolean inside(Vec3 p) {
        double x=(this==WHITE || this==GREEN)?120:24;
        double z=(this==WHITE || this==RED)?77:-18;
        return p.x>=x+.26 && p.x<=x+24-.26 && p.z>=z+.26 && p.z<=z+25-.26 &&
            p.y>=68.5 && p.y<74.25;
    }

    boolean entered(Vec3 p) {
        return Math.abs(p.y-portal.y)<1.45 && AttackPattern.flatDistance(p,portal)<=1.71;
    }

    // Facing the targets, the counter is 7.18 m north of the centre line.
    // The touching surface is shared by the renderer and server test.
    public static double clearance(double age) {
        return .55+11.60*(1-Mth.clamp(age/LIMIT,0,1));
    }
}
