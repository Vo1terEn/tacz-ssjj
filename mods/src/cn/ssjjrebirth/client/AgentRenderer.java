package cn.ssjjrebirth.client;

import cn.ssjjrebirth.Agent;
import cn.ssjjrebirth.Move;
import cn.ssjjrebirth.Rebirth;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Original weighted meshes. Each vertex is deformed once, not for every
 * triangle corner. Keep the previous pose across the short move crossfade. */
final class AgentRenderer extends EntityRenderer<Agent> {
    private static final Rig[] FORMS=new Rig[3];
    private static final String ROOT="textures/rebirth/actor/";
    private static final Vec3[] markers=new Vec3[21];
    private static Agent rendered;
    private static float sampled;
    private static int sampledTick;
    private static int sampledForm;
    private static Vec3 centre;
    private static float angle;

    AgentRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius=0;
    }

    static void clear() {
        java.util.Arrays.fill(FORMS,null);
        rendered=null;
    }

    private record Clip(int frames,float[] bones,float[] anchors) {
        void sample(float f,float[] pose,float[] points) {
            float frame=f*(frames-1);
            int a=(int)frame,b=Math.min(frames-1,a+1);
            lerp(bones,pose,a,b,frame-a);
            lerp(anchors,points,a,b,frame-a);
        }

        private static void lerp(float[] source,float[] out,int a,int b,float f) {
            a*=out.length;
            b*=out.length;
            for (int j=0;j<out.length;j++) out[j]=Mth.lerp(f,source[a+j],source[b+j]);
        }
    }

    private record Part(ResourceLocation skin,int[] faces) {}
    private static final class Rig {
        final int count;
        final float[] vertices,deformed,matrix,previous,points,oldPoints;
        final byte[] joints;
        final Part[] parts;
        final Map<String,Clip> clips=new HashMap<>();
        long lastStart=Long.MIN_VALUE;
        int owner=-1;

        Rig(int phase) throws IOException {
            try (var in=Scene.data("p"+phase)) {
                if (in.readInt()!=0x52494731) throw new IOException("Bad rig header");
                count=Scene.size(in,65536);
                int bones=Scene.size(in,256);
                matrix=new float[bones*12];
                previous=new float[matrix.length];
                vertices=Scene.floats(in,count*12);
                deformed=new float[count*6];
                joints=new byte[count*4];
                in.readFully(joints);
                for (byte j:joints) if ((j&255)>=bones) throw new IOException("Invalid joint");
                parts=new Part[Scene.size(in,16)];
                for (int i=0;i<parts.length;i++) {
                    int[] faces=new int[Scene.size(in,500000)];
                    for (int j=0;j<faces.length;j++) faces[j]=in.readUnsignedShort();
                    parts[i]=new Part(Scene.texture(ROOT+"p"+phase+"_"+i),faces);
                }
                if (in.readInt()!=markers.length) throw new IOException("Attachment count");
                for (int i=0;i<markers.length;i++) in.readUTF();
                points=new float[markers.length*3];
                oldPoints=new float[points.length];
                int n=Scene.size(in,80);
                for (int i=0;i<n;i++) {
                    String name=in.readUTF();
                    int length=Scene.size(in,500);
                    clips.put(name,new Clip(length,Scene.floats(in,length*matrix.length),Scene.floats(in,length*points.length)));
                }
            }
        }

        void pose(Agent actor,float partial) {
            float age=actor.age()+partial;
            Move.Frame frame=actor.animation(partial);
            var clip=clips.get(frame.clip());
            if (clip==null) clip=clips.get("idle1");
            if (lastStart!=actor.started() && owner==actor.getId()) {
                System.arraycopy(matrix,0,previous,0,matrix.length);
                System.arraycopy(points,0,oldPoints,0,points.length);
            }
            clip.sample(frame.fraction(),matrix,points);
            if (age<3 && owner==actor.getId()) {
                float f=Mth.clamp(age/3,0,1);
                for (int i=0;i<matrix.length;i++) matrix[i]=Mth.lerp(f,previous[i],matrix[i]);
                for (int i=0;i<points.length;i++) points[i]=Mth.lerp(f,oldPoints[i],points[i]);
            } else if (owner!=actor.getId()) {
                System.arraycopy(matrix,0,previous,0,matrix.length);
                System.arraycopy(points,0,oldPoints,0,points.length);
            }
            owner=actor.getId();
            lastStart=actor.started();
            float scale=actor.scaleFactor();
            for (int i=0;i<markers.length;i++) {
                var v=new Vec3(points[i*3],points[i*3+1],points[i*3+2]);
                markers[i]=centre.add(v.scale(scale).yRot(angle));
            }
        }

        void skin(float scale) {
            for (int i=0;i<count;i++) {
                int p=i*12,d=i*6;
                float x=vertices[p],y=vertices[p+1],z=vertices[p+2];
                float nx=vertices[p+3],ny=vertices[p+4],nz=vertices[p+5];
                float dx=0,dy=0,dz=0,ax=0,ay=0,az=0;
                for (int j=0;j<4;j++) {
                    float w=vertices[p+8+j];
                    if (w<=0) continue;
                    int k=(joints[i*4+j]&255)*12;
                    dx+=w*(matrix[k]*x+matrix[k+1]*y+matrix[k+2]*z+matrix[k+3]);
                    dy+=w*(matrix[k+4]*x+matrix[k+5]*y+matrix[k+6]*z+matrix[k+7]);
                    dz+=w*(matrix[k+8]*x+matrix[k+9]*y+matrix[k+10]*z+matrix[k+11]);
                    ax+=w*(matrix[k]*nx+matrix[k+1]*ny+matrix[k+2]*nz);
                    ay+=w*(matrix[k+4]*nx+matrix[k+5]*ny+matrix[k+6]*nz);
                    az+=w*(matrix[k+8]*nx+matrix[k+9]*ny+matrix[k+10]*nz);
                }
                deformed[d]=dx*scale; deformed[d+1]=dy*scale; deformed[d+2]=dz*scale;
                float unit=1/Math.max(.0001f,Mth.sqrt(ax*ax+ay*ay+az*az));
                deformed[d+3]=ax*unit; deformed[d+4]=ay*unit; deformed[d+5]=az*unit;
            }
        }

        void vertex(VertexConsumer v,PoseStack.Pose pose,int id,int overlay) {
            int p=id*6,u=id*12+6;
            v.vertex(pose.pose(),deformed[p],deformed[p+1],deformed[p+2]).color(255,255,255,255)
                .uv(vertices[u],vertices[u+1]).overlayCoords(overlay).uv2(LightTexture.FULL_BRIGHT)
                .normal(pose.normal(),deformed[p+3],deformed[p+4],deformed[p+5]).endVertex();
        }
    }

    private static Rig pose(Agent actor,float partial) {
        int phase=actor.phase(),index=phase-1;
        if (FORMS[index]==null) {
            try { FORMS[index]=new Rig(phase); }
            catch (IOException e) { throw new IllegalStateException("Cannot read agent form "+phase,e); }
        }
        if (rendered!=actor || sampled!=partial || actor.tickCount!=sampledTick || sampledForm!=phase) {
            rendered=actor;
            sampled=partial;
            sampledForm=phase;
            sampledTick=actor.tickCount;
            centre=actor.getPosition(partial);
            angle=-Mth.rotLerp(partial,actor.yRotO,actor.getYRot())*Mth.DEG_TO_RAD;
            FORMS[index].pose(actor,partial);
        }
        return FORMS[index];
    }

    static Vec3 anchor(Agent agent,int joint,float partial) {
        // A muzzle can be outside the view frustum while its beam is visible.
        pose(agent,partial);
        return markers[joint];
    }

    @Override public ResourceLocation getTextureLocation(Agent agent) {
        return Rebirth.id(ROOT+"p"+agent.phase()+"_0.png");
    }

    @Override public void render(Agent actor,float yaw,float partial,PoseStack stack,MultiBufferSource buffers,int light) {
        Rig rig=pose(actor,partial);
        rig.skin(actor.scaleFactor());
        stack.pushPose();
        stack.mulPose(Axis.YP.rotation(angle));
        var pose=stack.last();
        int overlay=OverlayTexture.NO_OVERLAY;
        for (var part:rig.parts) {
            var v=buffers.getBuffer(RenderType.entityCutoutNoCull(part.skin));
            var f=part.faces;
            for (int i=0;i<f.length;i+=3) {
                rig.vertex(v,pose,f[i],overlay);
                rig.vertex(v,pose,f[i+1],overlay);
                rig.vertex(v,pose,f[i+2],overlay);
                rig.vertex(v,pose,f[i+2],overlay);
            }
        }
        stack.popPose();
    }
}
