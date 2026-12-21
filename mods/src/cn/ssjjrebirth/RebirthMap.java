package cn.ssjjrebirth;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Map 106004. See tools/rebirth/scene.py for the matching NBT tiles. */
public final class RebirthMap {
    public static final Vec3 START = new Vec3(-65.85,64,-116.5);

    public record Room(double x0, double x1, double z0, double z1, double floor, Vec3 centre) {
        public boolean contains(Vec3 pos) {
            return pos.x >= x0 && pos.x < x1 && pos.z >= z0 && pos.z < z1
                && pos.y >= floor-.75 && pos.y < floor+10;
        }

        public Vec3 clamp(Vec3 p, double margin) {
            return new Vec3(Mth.clamp(p.x,x0+margin,x1-margin), floor,
                            Mth.clamp(p.z,z0+margin,z1-margin));
        }
    }

    private static Room roomBounds(String id,double x,double y,double z) {
        var a=Layout.AREAS.get(id);
        return new Room(a.x0(),a.x1(),a.z0(),a.z1(),y,new Vec3(x,y,z));
    }

    private static final Room[] ROOMS = {
        roomBounds("room1",-65.85,64,-40.5),
        roomBounds("room2",-27.30,64,42.35),
        roomBounds("room3",83.55,68.5,42.35)
    };

    public static Room room(int phase) {
        return ROOMS[Mth.clamp(phase,1,3)-1];
    }

    public static Vec3 checkpoint(int phase) {
        return switch (phase) {
            case 2 -> new Vec3(-27.35,64.05,12);
            case 3 -> new Vec3(40,68.25,42.35);
            default -> START;
        };
    }

    public static int section(Vec3 p) {
        return Layout.section(p);
    }

    public static boolean allowed(int phase, Vec3 p) {
        int section=section(p);
        return section>0 && section<=phase;
    }

    public static final List<Vec3> SERVICE = List.of(
        new Vec3(-43.2,64,-40.5), new Vec3(-32.1,64,-40.5),
        new Vec3(-32.1,64,-10.5), new Vec3(-52.5,64,-10.5),
        new Vec3(-52.5,64,6.25), new Vec3(-27.3,64,6.25),
        new Vec3(-27.3,64,20.5), ROOMS[1].centre);
    public static final List<Vec3> ASCENT = List.of(
        new Vec3(-4.5,64,42.35),new Vec3(-2.1,64,42.35),
        new Vec3(45.15,68.5,42.35),ROOMS[2].centre);

    public static List<Vec3> route(int completed) {
        return completed==1 ? SERVICE : ASCENT;
    }

    public record Gate(int x,int z0,int z1,int top) {
        void set(ServerLevel level, boolean closed) {
            for (BlockPos pos : BlockPos.betweenClosed(x,64,z0,x,top-1,z1-1)) {
                var desired=closed ? Rebirth.gate.defaultBlockState() :
                    (Layout.boundary(x,pos.getZ()).isEmpty()?Blocks.AIR:Rebirth.trim).defaultBlockState();
                if (level.getBlockState(pos) != desired)
                    level.setBlock(pos,desired,Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }

    public static final Gate ONE = new Gate(-42,-42,-39,68);
    public static final Gate TWO = new Gate(-3,39,45,68);

    public static void gates(ServerLevel level,int phase) {
        ONE.set(level,phase==1);
        TWO.set(level,phase<=2);
    }

    private RebirthMap() {}
}
