package cn.ssjjrebirth;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Same set of SCE player-clip planes for generation, room checks and edge blocks.
 * Rebuild the NBT with tools/rebirth/scene.py when changing geometry.json. */
final class Layout {
    record Area(int section,double x0,double x1,double z0,double z1,double ceiling) {
        boolean contains(Vec3 p) {
            return p.x>=x0 && p.x<x1 && p.z>=z0 && p.z<z1 && p.y>=62 && p.y<ceiling;
        }
        boolean overlaps(int x,int z) {
            return x+1>x0 && x<x1 && z+1>z0 && z<z1;
        }
    }
    static final Map<String,Area> AREAS=read();

    private static double grid(double value) { return Math.floor(value*16+.5)/16; }

    private static Map<String,Area> read() {
        var areas=new LinkedHashMap<String,Area>();
        try (var in=Layout.class.getResourceAsStream("/data/ssjjrpg/rebirth/geometry.json")) {
            if (in==null) throw new IllegalStateException("Missing 106004 walkable areas");
            var root=JsonParser.parseReader(new InputStreamReader(in,StandardCharsets.UTF_8)).getAsJsonObject();
            for (var entry:root.getAsJsonObject("areas").entrySet()) {
                var v=entry.getValue().getAsJsonArray();
                areas.put(entry.getKey(),new Area(v.get(0).getAsInt(),grid(v.get(1).getAsDouble()),
                    grid(v.get(2).getAsDouble()),grid(v.get(3).getAsDouble()),
                    grid(v.get(4).getAsDouble()),v.get(5).getAsDouble()));
            }
        } catch (java.io.IOException e) { throw new IllegalStateException(e); }
        return areas;
    }

    static int section(Vec3 at) {
        if (at.y<62 || at.y>=79) return 0;
        for (var area:AREAS.values()) if (area.contains(at)) return area.section;
        return 0;
    }

    private static final class Edges {
        static final int WEST=-92,NORTH=-123,WIDTH=216,DEPTH=206;
        static final VoxelShape[] SHAPES=create();
        private static VoxelShape[] create() {
            var result=new VoxelShape[WIDTH*DEPTH];
            for (var a:AREAS.values()) {
                for (int x=Mth.floor(a.x0);x<a.x1;x++) for (int z=Mth.floor(a.z0);z<a.z1;z++) {
                    int idx=(z-NORTH)*WIDTH+x-WEST;
                    if (result[idx]!=null) continue;
                    if (x>=a.x0 && x+1<=a.x1 && z>=a.z0 && z+1<=a.z1) {
                        result[idx]=Shapes.empty();
                        continue;
                    }
                    var solid=Shapes.block();
                    for (var other:AREAS.values()) if (other.overlaps(x,z)) {
                        var cut=Shapes.box(Math.max(0,other.x0-x),0,Math.max(0,other.z0-z),
                            Math.min(1,other.x1-x),1,Math.min(1,other.z1-z));
                        solid=Shapes.join(solid,cut,BooleanOp.ONLY_FIRST);
                    }
                    result[idx]=solid;
                }
            }
            return result;
        }
    }

    static VoxelShape boundary(int x,int z) {
        x-=Edges.WEST;
        z-=Edges.NORTH;
        if (x<0 || z<0 || x>=Edges.WIDTH || z>=Edges.DEPTH) return Shapes.block();
        var shape=Edges.SHAPES[z*Edges.WIDTH+x];
        return shape==null?Shapes.block():shape;
    }

    private Layout() {}
}
