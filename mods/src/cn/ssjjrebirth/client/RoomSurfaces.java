package cn.ssjjrebirth.client;

import cn.ssjjrebirth.ArenaTarget;
import cn.ssjjrebirth.Chamber;
import cn.ssjjrebirth.Guard;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/** Instanced poses. The largest group is twenty soldiers, sharing one buffer
 * per distinct sampled animation frame, uploaded only on first use. */
final class RoomSurfaces {
    private static Scene.Surface wall;
    private static PoseBank guards;
    private static final class PoseBank {
        final float[] uv;
        final int[] faces;
        final short[][][] frames=new short[4][][];
        final Scene.Surface[][] cache=new Scene.Surface[4][];
        final ResourceLocation tex=Scene.material("textures/rebirth/actor/guard");
        final BufferBuilder scratch=new BufferBuilder(384*1024);

        PoseBank() throws IOException {
            try (var in=Scene.data("guard")) {
                if (in.readInt()!=0x47524431) throw new IOException("04 riflemen");
                int n=Scene.size(in,8192);
                faces=new int[Scene.size(in,24000)];
                uv=Scene.floats(in,2*n);
                for (int j=0;j<faces.length;j++) {
                    faces[j]=in.readUnsignedShort();
                    if (faces[j]>=n) throw new IOException("04 index");
                }
                byte[] raw=new byte[n*8];
                for (int j=0;j<frames.length;j++) {
                    int len=Scene.size(in,80);
                    frames[j]=new short[len][n*4];
                    cache[j]=new Scene.Surface[len];
                    for (short[] frame:frames[j]) {
                        in.readFully(raw);
                        ByteBuffer.wrap(raw).asShortBuffer().get(frame);
                    }
                }
            }
        }

        Scene.Surface pose(Guard e,float partial,double now) {
            double shot=now-e.fired();
            int clip;
            double fraction;
            if (e.deathTime>0) {
                clip=3;
                fraction=(e.deathTime+partial)/20;
            } else if (shot>=0 && shot<10) {
                clip=2;
                fraction=shot/10;
            } else {
                clip=e.walkAnimation.isMoving()?1:0;
                double period=clip==1?14.67:40;
                fraction=((e.tickCount+partial+3*e.getId())%period)/period;
            }
            int index=Mth.clamp((int)(fraction*frames[clip].length),0,frames[clip].length-1);
            if (cache[clip][index]!=null) return cache[clip][index];
            scratch.begin(VertexFormat.Mode.TRIANGLES,DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
            var data=frames[clip][index];
            for (int j:faces) {
                int i=j*4;
                scratch.vertex(data[i]*.001,data[i+1]*.001,data[i+2]*.001).color(255,255,255,128)
                    .uv(uv[j*2],uv[j*2+1]).uv2(data[i+3],0).endVertex();
            }
            return cache[clip][index]=Scene.upload(scratch,tex,tex);
        }

        void close() {
            for (var clip:cache) for (var surface:clip) if (surface!=null) surface.mesh().close();
        }
    }

    private static Scene.Surface wall() {
        var tex=Scene.material("textures/rebirth/scene/b_106004_qiang_3");
        var b=new BufferBuilder(4096);
        b.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
        for (int i=0;i<4;i++) {
            boolean left=i==0 || i==3,top=i<2;
            b.vertex(0,top?6.1:0,left?-7.16:7.16).color(255,255,255,128)
                .uv(left?0:1,top?0:1).uv2(30300,0).endVertex();
        }
        return Scene.upload(b,tex,tex);
    }

    static void clear() {
        if (wall!=null) wall.mesh().close();
        if (guards!=null) guards.close();
        wall=null;
        guards=null;
    }

    static void draw(Matrix4f view,Matrix4f projection,RenderLevelStageEvent event) {
        var eye=event.getCamera().getPosition();
        if (eye.x<19 || eye.x>54 || (eye.z>12 && eye.z<72)) return;
        var level=Minecraft.getInstance().level;
        float partial=event.getPartialTick();
        double now=level.getGameTime()+(double)partial;
        var local=new Matrix4f();
        RenderSystem.disableCull();
        try {
            for (var e:level.entitiesForRendering()) {
                if (e instanceof Guard g && !g.isRemoved() && event.getFrustum().isVisible(g.getBoundingBox().inflate(.7))) {
                    if (guards==null) guards=new PoseBank();
                    var p=g.getPosition(partial);
                    float angle=-Mth.rotLerp(partial,g.yBodyRotO,g.yBodyRot)*Mth.DEG_TO_RAD;
                    guards.pose(g,partial,now).draw(local.set(view).translate((float)p.x,(float)p.y,(float)p.z)
                        .rotateY(angle),projection);
                }
                if (e instanceof ArenaTarget a && a.kind()==ArenaTarget.Kind.MARK && eye.z<13) {
                    if (wall==null) wall=wall();
                    float gap=(float)Chamber.clearance(now-a.began());
                    for (int sign=-1;sign<=1;sign+=2)
                        wall.draw(local.set(view).translate((float)Chamber.CENTRE_X+sign*gap,(float)Chamber.FLOOR,0)
                            .rotateY(sign<0?Mth.PI:0),projection);
                    break;
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException("04 gunman",ex);
        } finally {
            RenderSystem.enableCull();
        }
    }
    private RoomSurfaces() {}
}
