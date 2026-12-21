package cn.ssjjrebirth;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Five moving covers match SCE objects 1776..1780. The walkable top is two
 * quarters thick. Only its corner legs continue down, leaving cover underneath. */
public final class Lifts {
    public static final List<Vec3> CENTRES=List.of(new Vec3(-27.30,64,42.35),
        new Vec3(-14.34,64,29.39),new Vec3(-14.34,64,55.30),
        new Vec3(-40.25,64,55.30),new Vec3(-40.25,64,29.39));
    public static final double LEG=3.116;
    public static final int MAX=15;
    private static final double HALF=3.855;
    private static final Map<Long,Cell> CELLS=new HashMap<>();
    // Each logical level owns a single lift step. The collision blocks are in
    // the template already. Moving a lift does not invalidate any chunk mesh.
    private static final Map<Level,Integer> HEIGHTS=java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    private record Cell(VoxelShape[] shapes) {}

    private static VoxelShape square(double x,double z,double radius,double bottom,double top) {
        double minX=Math.max(0,x-radius),maxX=Math.min(1,x+radius);
        double minZ=Math.max(0,z-radius),maxZ=Math.min(1,z+radius);
        return maxX<=minX || maxZ<=minZ || top<=bottom ? Shapes.empty() :
            Shapes.box(minX,bottom,minZ,maxX,top,maxZ);
    }

    static {
        for (var p:CENTRES) for (int x=Mth.floor(p.x-HALF);x<p.x+HALF;x++)
            for (int z=Mth.floor(p.z-HALF);z<p.z+HALF;z++) {
                var shapes=new VoxelShape[7];
                shapes[0]=Shapes.empty();
                for (int q=1;q<=6;q++) {
                    double y=q*.25;
                    var s=square(p.x-x,p.z-z,HALF,Math.max(0,y-.50),Math.min(1,y));
                    for (int i:new int[]{-1,1}) for (int j:new int[]{-1,1})
                        s=Shapes.or(s,square(p.x-x+i*LEG,p.z-z+j*LEG,.348,0,Math.min(1,y)));
                    shapes[q]=s;
                }
                CELLS.put(BlockPos.asLong(x,0,z),new Cell(shapes));
            }
    }

    static final class Cover extends Block {
        Cover(BlockBehaviour.Properties settings) { super(settings.dynamicShape()); }
        @Override public VoxelShape getShape(BlockState s,BlockGetter access,BlockPos p,CollisionContext ctx) {
            if (!(access instanceof Level level)) return Shapes.empty();
            int height=HEIGHTS.getOrDefault(level,0);
            if (height==0) return Shapes.empty();
            int q=height-4*(p.getY()-64);
            if (q<=0) return Shapes.empty();
            var cell=CELLS.get(BlockPos.asLong(p.getX(),0,p.getZ()));
            return cell==null?Shapes.empty():cell.shapes[Math.min(q,6)];
        }

        @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
    }

    public static int height(Level level) { return HEIGHTS.getOrDefault(level,0); }

    static void move(Level level,int height) {
        if (level==null) return;
        int old=HEIGHTS.getOrDefault(level,0);
        if (old==height) return;
        if (height>0) for (var p:level.players()) {
            if (!level.isClientSide || p.isLocalPlayer()) carry(p,old,height);
        }
        if (height==0) HEIGHTS.remove(level);
        else HEIGHTS.put(level,height);
    }

    private static void carry(Player player,int old,int height) {
        if (!player.isAlive() || player.isSpectator()) return;
        var at=player.position();
        for (var centre:CENTRES) {
            double x=at.x-centre.x,z=at.z-centre.z;
            if (Math.max(Math.abs(x),Math.abs(z))>HALF+.295) continue;
            double prev=64+old*.25,top=64+height*.25;
            if (at.y>=prev-.08 && at.y<=top+.01 && height>old) {
                // The client receives the step through synced entity data.
                // Apply the same vertical delta locally without forcing a camera teleport.
                player.setPos(at.x,top,at.z);
                player.setOnGround(true);
                player.fallDistance=0;
            } else if (height<old && at.y<prev-.4 && at.y+player.getBbHeight()>top-.53) {
                // A descending deck must not trap a player sheltering under it.
                var edge=Math.abs(x)>Math.abs(z)?
                    new Vec3(centre.x+Math.copySign(4.4,x),64,at.z):
                    new Vec3(at.x,64,centre.z+Math.copySign(4.4,z));
                if (player instanceof ServerPlayer p) put(p,edge);
            }
            break;
        }
    }

    private static void put(ServerPlayer p,Vec3 at) {
        p.fallDistance=0;
        p.connection.teleport(at.x,at.y,at.z,p.getYRot(),p.getXRot());
    }

    private Lifts() {}
}
