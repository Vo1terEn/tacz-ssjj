package cn.ssjjrebirth.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import cn.ssjjcompat.photon.RebirthShader;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/** Batches the encounter's translucent surfaces and additive effect sheets by texture. */
final class Draw {
    static final Vec3 X=new Vec3(1,0,0),Y=new Vec3(0,1,0),Z=new Vec3(0,0,1);
    final Vec3 eye,right,up;
    private final Matrix4f view;
    private boolean dirty;
    private final Matrix4f world=new Matrix4f();
    private final net.minecraft.client.renderer.culling.Frustum frustum;
    boolean visible(Vec3 p,double radius) {
        if (p.distanceToSqr(eye)>100*100) return false;
        return frustum.isVisible(new net.minecraft.world.phys.AABB(p.x-radius,p.y-radius,p.z-radius,
            p.x+radius,p.y+radius,p.z+radius));
    }
    private static final class Batch {
        final ResourceLocation texture;
        final boolean glow;
        final BufferBuilder b=new BufferBuilder(32768);
        Batch(String name) {
            glow=!(name.startsWith("-"));
            texture=Scene.texture("textures/rebirth/fx/"+(glow?name:name.substring(1)));
        }
    }
    static RebirthShader shader;
    private static final Map<String,Batch> BATCHES=new LinkedHashMap<>();
    static void clear() { BATCHES.clear(); }

    Draw(RenderLevelStageEvent event) {
        var camera=event.getCamera();
        frustum=event.getFrustum();
        eye=camera.getPosition();
        up=new Vec3(camera.getUpVector());
        right=new Vec3(camera.getLeftVector()).reverse();
        view=new Matrix4f(event.getPoseStack().last().pose()).translate(-(float)eye.x,-(float)eye.y,-(float)eye.z);
    }

    void finish() {
        if (!dirty) return;
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(1,1,1,1);
        var savedShader=RenderSystem.getShader();
        RenderSystem.setShader(() -> shader);
        try {
            for (int pass=0;pass<2;pass++) {
                shader.effectBlend(pass==1);
                if (pass==0) RenderSystem.defaultBlendFunc();
                else RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA,GlStateManager.DestFactor.ONE,
                    GlStateManager.SourceFactor.ZERO,GlStateManager.DestFactor.ONE);
                for (var batch:BATCHES.values()) {
                    if (batch.glow!=(pass==1) || !batch.b.building()) continue;
                    RenderSystem.setShaderTexture(0,batch.texture);
                    BufferUploader.drawWithShader(batch.b.end());
                }
            }
        } finally {
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.setShader(() -> savedShader);
        }
    }

    // The imported triangles share texture batches with sprites. Transform
    // packed vertex arrays directly, avoiding Vec3 objects per triangle.
    void mesh(String sheet,float[] data,Vec3 at,Vec3 x,Vec3 y,Vec3 z,int colour,float opacity,
              int tile,int cols,int rows,float sx,float sy,float tx,float ty) {
        if (opacity<=.002f || data.length==0) return;
        dirty=true;
        var b=BATCHES.computeIfAbsent(sheet,Batch::new).b;
        if (!b.building()) b.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR_TEX);
        world.set((float)x.x,(float)x.y,(float)x.z,0,(float)y.x,(float)y.y,(float)y.z,0,
            (float)z.x,(float)z.y,(float)z.z,0,(float)at.x,(float)at.y,(float)at.z,1);
        view.mul(world,world);
        int r=colour>>16&255,g=colour>>8&255,blue=colour&255,a=Mth.clamp((int)(opacity*255),0,255);
        float du=1f/cols,dv=1f/rows,u=(tile%cols)*du,v=(tile/cols)*dv;
        u+=du*tx;
        v+=dv*(1-sy-ty);
        du*=sx;
        dv*=sy;
        for (int j=0;j<data.length;j+=15) for (int k=0;k<4;k++) {
            int i=j+Math.min(2,k)*5;
            b.vertex(world,data[i],data[i+1],data[i+2]).color(r,g,blue,a)
                .uv(data[i+3]*du+u,data[i+4]*dv+v).endVertex();
        }
    }

    private void point(BufferBuilder b,Vec3 p,int rgb,int alpha,float u,float v) {
        b.vertex(view,(float)p.x,(float)p.y,(float)p.z).color(rgb>>16&255,rgb>>8&255,rgb&255,alpha).uv(u,v).endVertex();
    }

    private void quad(String sheet,Vec3 a,Vec3 b,Vec3 c,Vec3 d,int rgb,double opacity,
                      float u,float v,float w,float h) {
        if (opacity<=0) return;
        dirty=true;
        var out=BATCHES.computeIfAbsent(sheet,Batch::new).b;
        if (!out.building()) out.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR_TEX);
        int alpha=Mth.clamp((int)(255*opacity),0,255);
        point(out,a,rgb,alpha,u,v);
        point(out,b,rgb,alpha,u+w,v);
        point(out,c,rgb,alpha,u+w,v+h);
        point(out,d,rgb,alpha,u,v+h);
    }

    void solid(Vec3 a,Vec3 b,Vec3 c,Vec3 d,int rgb,double opacity) {
        quad("-soft",a,b,c,d,rgb,opacity,.5f,.5f,0,0);
    }

    void face(String name,Vec3 p,Vec3 r,Vec3 t,int rgb,double alpha,int frame,int cols,int rows) {
        float w=1f/cols,h=1f/rows;
        quad(name,p.subtract(r).add(t),p.add(r).add(t),p.add(r).subtract(t),p.subtract(r).subtract(t),
            rgb,alpha,(frame%cols)*w,(frame/cols)*h,w,h);
    }

    void ray(String name,Vec3 a,Vec3 b,double width,int rgb,double opacity) {
        var d=b.subtract(a);
        var offset=d.cross(eye.subtract(a)).normalize().scale(width*.5);
        quad(name,a.add(offset),b.add(offset),b.subtract(offset),a.subtract(offset),rgb,opacity,0,0,1,1);
    }

    void strip(Vec3 a,Vec3 b,Vec3 lateral,int rgb,double alpha) {
        solid(a.add(lateral),b.add(lateral),b.subtract(lateral),a.subtract(lateral),rgb,alpha);
    }

    void hoop(Vec3 p,Vec3 right,Vec3 up,double radius,double thickness,double sweep,int rgb,double alpha) {
        int count=radius>6?72:36;
        var first=right.scale(radius);
        var prev=first;
        double s=1-thickness/Math.max(.001,radius);
        for (int i=1;i<=count;i++) {
            double turn=2*Math.PI*i*sweep/count;
            var next=right.scale(radius*Math.cos(turn)).add(up.scale(radius*Math.sin(turn)));
            solid(p.add(prev),p.add(next),p.add(next.scale(s)),p.add(prev.scale(s)),rgb,alpha);
            prev=next;
        }
    }
}
