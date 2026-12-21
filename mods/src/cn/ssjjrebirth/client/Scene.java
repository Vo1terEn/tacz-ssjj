package cn.ssjjrebirth.client;

import cn.ssjjrebirth.Lifts;
import cn.ssjjrebirth.Rebirth;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/** One uploaded surface for each SCE material. All positions are in the same
 * coordinate system as the chunk templates, including the incline to room 03. */
final class Scene {
    static ShaderInstance shader;
    private static final List<Surface> HALL=new ArrayList<>(), SKY=new ArrayList<>(),PROPS=new ArrayList<>();
    private static final String ROOT="textures/rebirth/scene/";
    record Surface(VertexBuffer mesh,ResourceLocation colour,ResourceLocation light) {
        void draw(Matrix4f view,Matrix4f projection) {
            RenderSystem.setShaderTexture(0,colour);
            RenderSystem.setShaderTexture(2,light);
            mesh.bind();
            mesh.drawWithShader(view,projection,shader);
        }
    }

    private static boolean requested;
    private static java.util.concurrent.CompletableFuture<byte[]> geometry;
    private static java.util.concurrent.CompletableFuture<?> images;
    private static int warmed;
    private static final ResourceLocation[] MATERIALS=new ResourceLocation[32];
    // Queue PNG decoding while the player holds the pass. TextureManager
    // performs the OpenGL uploads on its own render-thread continuation.
    static void warm() {
        if (requested || !HALL.isEmpty()) return;
        requested=true;
        var manager=Minecraft.getInstance().getTextureManager();
        var workers=net.minecraft.Util.backgroundExecutor();
        var resources=Minecraft.getInstance().getResourceManager();
        geometry=java.util.concurrent.CompletableFuture.supplyAsync(()->{
            try (var input=resources.open(Rebirth.id("rebirth/scene.bin"))) {
                return input.readAllBytes();
            } catch (IOException e) { throw new java.io.UncheckedIOException(e); }
        },workers);
        var ready=new java.util.concurrent.CompletableFuture<?>[31];
        for (int i=1;i<=31;i++) ready[i-1]=manager.preload(Rebirth.id(ROOT+"m"+i+".png"),workers);
        images=java.util.concurrent.CompletableFuture.allOf(ready);
        for (int i=0;i<6;i++) {
            manager.preload(Rebirth.id(ROOT+"lightmap"+i+".png"),workers);
            manager.preload(Rebirth.id(ROOT+"skybox"+i+".png"),workers);
        }
        manager.preload(Rebirth.id(ROOT+"b_106004_qiang_3.png"),workers);
        manager.preload(Rebirth.id("textures/rebirth/actor/guard.png"),workers);
        for (int i=1;i<=2;i++) manager.preload(Rebirth.id(ROOT+"b_106004_taizi_"+i+".png"),workers);
    }

    static void prefilter() {
        if (images==null || !images.isDone() || !HALL.isEmpty() || warmed>=31) return;
        int limit=Math.min(31,warmed+4);
        while (warmed<limit) {
            int i=++warmed;
            MATERIALS[i]=material(ROOT+"m"+i);
        }
    }

    static void clear() {
        RoomSurfaces.clear();
        requested=false;
        geometry=null;
        images=null;
        warmed=0;
        java.util.Arrays.fill(MATERIALS,null);
        for (var group:List.of(HALL,SKY,PROPS)) {
            for (var surface:group) surface.mesh.close();
            group.clear();
        }
    }

    static ResourceLocation texture(String path) {
        var id=Rebirth.id(path+".png");
        Minecraft.getInstance().getTextureManager().getTexture(id).setFilter(true,false);
        return id;
    }

    // These tileable materials cover up to 60 repeats per face. Have the GPU
    // build their mip chains once per resource load, never the light atlases.
    static ResourceLocation material(String name) {
        var id=Rebirth.id(name+".png");
        var texture=Minecraft.getInstance().getTextureManager().getTexture(id);
        texture.bind();
        org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,
            org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LEVEL,6);
        org.lwjgl.opengl.GL30.glGenerateMipmap(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
        texture.setFilter(true,true);
        return id;
    }

    static DataInputStream data(String name) throws IOException {
        return new DataInputStream(new BufferedInputStream(Minecraft.getInstance()
            .getResourceManager().open(Rebirth.id("rebirth/"+name+".bin"))));
    }

    static int size(DataInputStream in,int limit) throws IOException {
        int n=in.readInt();
        if (n<1 || n>limit) throw new IOException("Invalid rebirth mesh count "+n);
        return n;
    }

    static Surface upload(BufferBuilder b,ResourceLocation texture,ResourceLocation light) {
        var mesh=new VertexBuffer(VertexBuffer.Usage.STATIC);
        mesh.bind();
        mesh.upload(b.end());
        VertexBuffer.unbind();
        return new Surface(mesh,texture,light);
    }

    private static void load() throws IOException {
        var b=new BufferBuilder(256*1024);
        try (var in=geometry==null?data("scene"):new DataInputStream(new java.io.ByteArrayInputStream(geometry.join()))) {
            geometry=null;
            if (in.readInt()!=0x53434532 || DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP.getVertexSize()!=28)
                throw new IOException("Bad SCE format");
            int count=size(in,64);
            for (int m=0;m<count;m++) {
                int id=in.readUnsignedByte();
                var tex=MATERIALS[id]!=null?MATERIALS[id]:material(ROOT+"m"+id);
                var light=texture(ROOT+"lightmap"+in.readUnsignedByte());
                int n=size(in,200000);
                byte[] data=new byte[n*28];
                in.readFully(data);
                b.begin(VertexFormat.Mode.TRIANGLES,DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
                // Oculus may extend this format with additional shader attributes.
                // Let its vertex writer emit those fields when a pack is active.
                var src=java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
                if (cn.ssjjcompat.photon.RebirthShader.deferred()) {
                    for (int i=0;i<n;i++) {
                        float x=src.getFloat(),y=src.getFloat(),z=src.getFloat();
                        src.getInt();
                        b.vertex(x,y,z).color(255,255,255,255).uv(src.getFloat(),src.getFloat())
                            .uv2(src.getShort(),src.getShort()).endVertex();
                    }
                } else b.putBulkData(src);
                HALL.add(upload(b,tex,light));
            }
        }
        // The source cubemap has a blank lower half below the storm horizon.
        // Sample the authored horizon down to the walls rather than that matte.
        Vec3 up=new Vec3(0,1,0),east=new Vec3(1,0,0),south=new Vec3(0,0,1);
        Vec3[] normals={east,east.reverse(),up,up.reverse(),south,south.reverse()};
        Vec3[] right={south.reverse(),south,east,east,east,east.reverse()};
        for (int i=0;i<6;i++) {
            var tex=texture(ROOT+"skybox"+i);
            Vec3 vertical=i==2?south.reverse():i==3?south:up;
            b.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
            if (i==2 || i==3) skyStrip(b,normals[i],right[i],vertical,1,-1,0,1);
            else {
                skyStrip(b,normals[i],right[i],vertical,1,0,0,.495f);
                skyStrip(b,normals[i],right[i],vertical,0,-1,.495f,.46f);
            }
            SKY.add(upload(b,tex,tex));
        }
    }

    static float[] floats(DataInputStream in,int count) throws IOException {
        byte[] bytes=new byte[count*4];
        in.readFully(bytes);
        float[] values=new float[count];
        java.nio.ByteBuffer.wrap(bytes).asFloatBuffer().get(values);
        return values;
    }

    // All five platforms share the same vertical motion. Bake horizontal
    // placements once so that the decks and posts need only two draw calls.
    private static Surface prop(int number) throws IOException {
        String name="b_106004_taizi_"+number;
        var texture=material(ROOT+name);
        var b=new BufferBuilder(256*1024);
        try (var in=data(name)) {
            if (in.readInt()!=0x50525031) throw new IOException("Invalid lift mesh");
            float[] data=floats(in,size(in,12000)*6);
            b.begin(VertexFormat.Mode.TRIANGLES,DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
            for (var centre:Lifts.CENTRES) for (int i=0;i<(number==1?1:4);i++) {
                double x=centre.x,z=centre.z;
                if (number==2) {
                    x+=Lifts.LEG*((i&1)==0?1:-1);
                    z+=Lifts.LEG*(i<2?1:-1);
                }
                for (int j=0;j<data.length;j+=6) {
                    int light=(int)(255*data[j+5]);
                    b.vertex(x+data[j],data[j+1],z+data[j+2]).color(light,light,light,128)
                        .uv(data[j+3],data[j+4]).uv2(light*128,0).endVertex();
                }
            }
        }
        return upload(b,texture,texture);
    }

    private static void lifts(Matrix4f view,Matrix4f projection) {
        float height=Lifts.height(Minecraft.getInstance().level)*.25f;
        if (height<=0) return;
        if (PROPS.isEmpty()) {
            try { PROPS.add(prop(1)); PROPS.add(prop(2)); }
            catch (IOException error) { clear(); throw new IllegalStateException("Cannot load lift",error); }
        }
        var transform=new Matrix4f(view);
        RenderSystem.disableCull();
        PROPS.get(0).draw(transform.translate(0,64+height-1.925f,0),projection);
        PROPS.get(1).draw(transform.set(view).translate(0,64+height*.5f-1.875f,0),projection);
        RenderSystem.enableCull();
    }

    private static void skyStrip(BufferBuilder b,Vec3 n,Vec3 r,Vec3 up,float hi,float lo,float v0,float v1) {
        for (int j=0;j<4;j++) {
            boolean left=j==0 || j==3,top=j<2;
            var p=n.add(r.scale(left?-1:1)).add(up.scale(top?hi:lo)).scale(20);
            b.vertex(p.x,p.y,p.z).color(255,255,255,0).uv(left?.001f:.999f,v0+(top?0:v1-v0))
                .uv2(0,0).endVertex();
        }
    }

    static void draw(RenderLevelStageEvent event) {
        if (shader==null) return;
        if (HALL.isEmpty()) {
            try { load(); }
            catch (IOException e) { clear(); throw new IllegalStateException("Cannot load map 106004",e); }
        }
        var camera=event.getCamera().getPosition();
        var view=new Matrix4f(event.getPoseStack().last().pose());
        var projection=event.getProjectionMatrix();
        int previous=RenderSystem.getShaderTexture(2);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(515);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        RenderSystem.depthMask(false);
        try {
            // The first hall and service tunnel have opaque ceilings.
            if (camera.z>14 || camera.x>0) for (var sky:SKY) sky.draw(view,projection);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            view.translate(-(float)camera.x,-(float)camera.y,-(float)camera.z);
            for (var surface:HALL) surface.draw(view,projection);
            lifts(view,projection);
            RoomSurfaces.draw(view,projection,event);
        } finally {
            VertexBuffer.unbind();
            RenderSystem.setShaderTexture(2,previous);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
        }
    }
}
