package cn.ssjjrebirth;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Horizontal visibility paths for the first hall. The import builds each
 * footprint from the same SCE clips used to fill the physical NBT columns. */
final class Pillars {
    private record Rect(double x0,double z0,double x1,double z1) {
        boolean blocks(Vec3 a,Vec3 b) {
            double ax=Math.min(a.x,b.x),bx=Math.max(a.x,b.x);
            double az=Math.min(a.z,b.z),bz=Math.max(a.z,b.z);
            if (bx<x0 || ax>x1 || bz<z0 || az>z1) return false;
            if (ax==bx || az==bz) return true;
            double dx=b.x-a.x,dz=b.z-a.z;
            double t0=(x0-a.x)/dx,t1=(x1-a.x)/dx,s0=(z0-a.z)/dz,s1=(z1-a.z)/dz;
            return Math.max(Math.min(t0,t1),Math.min(s0,s1))<=Math.min(Math.max(t0,t1),Math.max(s0,s1));
        }
    }
    private static final List<Rect> BOXES=new ArrayList<>();
    private static final List<Vec3> NODES=new ArrayList<>();
    private static final double[][] EDGES;
    static {
        try (var in=new DataInputStream(Pillars.class.getResourceAsStream("/data/ssjjrpg/rebirth/columns.bin"))) {
            for (int i=0;i<12;i++)
                BOXES.add(new Rect(in.readInt()-.65,in.readInt()-.65,in.readInt()+.65,in.readInt()+.65));
        } catch (IOException error) { throw new IllegalStateException(error); }
        var room=RebirthMap.room(1);
        for (var box:BOXES) for (var x:new double[]{box.x0-.15,box.x1+.15})
            for (var z:new double[]{box.z0-.15,box.z1+.15}) {
                var corner=new Vec3(x,64,z);
                if (corner.distanceToSqr(room.clamp(corner,1))<.001 && clear(corner,corner)) NODES.add(corner);
            }
        int n=NODES.size();
        EDGES=new double[n][n];
        for (int i=0;i<n;i++) for (int j=0;j<i;j++) {
            var a=NODES.get(i);
            var b=NODES.get(j);
            if (clear(a,b)) EDGES[i][j]=EDGES[j][i]=a.distanceTo(b);
        }
    }

    static boolean clear(Vec3 a,Vec3 b) {
        for (var box:BOXES) if (box.blocks(a,b)) return false;
        return true;
    }

    /** Only needed if a pillar obstructs the direct segment. A player can
     * hug the wall more tightly than the agent, so stand just clear of it. */
    static List<Vec3> path(Vec3 from,Vec3 to) {
        if (!clear(to,to)) {
            double nearest=Double.POSITIVE_INFINITY;
            Vec3 goal=from;
            for (var corner:NODES) {
                double cost=corner.distanceToSqr(to);
                if (cost<nearest) { goal=corner; nearest=cost; }
            }
            to=goal;
        }
        if (clear(from,to)) return List.of(to);
        int n=NODES.size();
        var cost=new double[n];
        var previous=new int[n];
        var visited=new boolean[n];
        Arrays.fill(previous,-1);
        for (int i=0;i<n;i++) {
            var v=NODES.get(i);
            cost[i]=clear(from,v) ? from.distanceTo(v) : Double.POSITIVE_INFINITY;
        }
        int tail=-1;
        double best=Double.POSITIVE_INFINITY;
        for (;;) {
            int next=-1;
            double low=best;
            for (int j=0;j<n;j++) if (!visited[j] && cost[j]<low) { low=cost[j]; next=j; }
            if (next==-1) break;
            visited[next]=true;
            var v=NODES.get(next);
            if (low+v.distanceTo(to)<best && clear(v,to)) {
                best=low+v.distanceTo(to);
                tail=next;
            }
            for (int j=0;j<n;j++) {
                double d=EDGES[next][j];
                if (!visited[j] && d>0 && low+d<cost[j]) { cost[j]=low+d; previous[j]=next; }
            }
        }
        if (tail==-1) return List.of(from);
        var path=new ArrayList<Vec3>();
        for (int i=tail;i!=-1;i=previous[i]) path.add(NODES.get(i));
        java.util.Collections.reverse(path);
        path.add(to);
        return path;
    }
    private Pillars() {}
}
