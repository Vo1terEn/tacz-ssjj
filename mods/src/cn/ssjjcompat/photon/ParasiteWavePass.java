package cn.ssjjcompat.photon;

import cn.ssjjparasite2.client.EffectGeometry;
import cn.ssjjparasite2.client.ParasiteEffectsClient;
import cn.ssjjparasite2.client.ParasiteDestructionClient;
import net.minecraft.client.gui.Font;
import cn.ssjjparasite2.client.ParasiteShockwaveClient;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

/** World color, masked Photon fog depth, and the local wave after the hand has actually flushed. */
@Mod.EventBusSubscriber(modid="eye_judgment_arsenal",value=Dist.CLIENT)
public final class ParasiteWavePass {
    private static final boolean DEBUG=Boolean.getBoolean("ssjj.photon.debug");
    private record Layer(List<EffectGeometry.Batch> batches,PoseStack pose) {}
    private static final List<Layer> depthLayers=new ArrayList<>();
    private record Label(int count,PoseStack pose) {}
    private static final List<Label> labels=new ArrayList<>();
    private static final Matrix4f labelProjection=new Matrix4f();
    private static final java.nio.ByteBuffer mask=BufferUtils.createByteBuffer(4);
    private static final Matrix4f projection=new Matrix4f();
    private static MultiBufferSource.BufferSource worldBuffers;
    private static BufferBuilder vertices;
    private static ShaderInstance shader;
    private static PhotonTarget target;
    private static int depth,width,height;
    private static float fogStart,fogEnd;
    private static boolean pending,copied;
    private static PhotonTarget fogTarget;
    private ParasiteWavePass() {}

    @Mod.EventBusSubscriber(modid="eye_judgment_arsenal",value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.MOD)
    public static final class Resources {
        @SubscribeEvent public static void register(RegisterShadersEvent event) throws IOException {
            shader=null;
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                ResourceLocation.tryParse("ssjjparasite2:wave_layers"),DefaultVertexFormat.NEW_ENTITY){
                @Override public void apply() {
                    super.apply();
                    if(fogTarget==null)return;
                    // Iris can lock depth and color again inside apply(). Restore its deferred
                    // state before selecting the depth-only write mask for this material.
                    OculusPhoton.unlockColor();
                    GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,fogTarget.framebuffer());
                    RenderSystem.depthMask(true);
                    RenderSystem.colorMask(false,false,false,false);
                }
            },s->shader=s);
        }
    }

    @SubscribeEvent public static void frame(TickEvent.RenderTickEvent event) {
        if (event.phase==TickEvent.Phase.START) {
            pending=copied=false;
            labels.clear();
            depthLayers.clear();
            target=null;
        }
    }

    public static void impact(List<EffectGeometry.Batch> batches,PoseStack pose,MultiBufferSource.BufferSource ignored) {
        if(!HeldPhoton.dropShadowBody()) world(batches,pose);
    }

    public static void world(List<EffectGeometry.Batch> batches,PoseStack pose) {
        if(batches.isEmpty()) return;
        if(worldBuffers==null)worldBuffers=MultiBufferSource.immediate(new BufferBuilder(65536));
        if(PhotonShader.target()==null) {
            ParasiteEffectsClient.draw(batches,pose,worldBuffers);
            return;
        }
        // Reuse the additive world material shared by the shield and other Photon effects.
        for(var group:groups(batches).entrySet()) {
            var type=ShieldWorldEffects.glow(ResourceLocation.tryParse(group.getKey()));
            var buffer=worldBuffers.getBuffer(type);
            for(var batch:group.getValue())ParasiteEffectsClient.emit(batch,pose,buffer);
            worldBuffers.endBatch(type);
        }
        var copy=new PoseStack();
        copy.last().pose().set(pose.last().pose());
        copy.last().normal().set(pose.last().normal());
        depthLayers.add(new Layer(batches,copy));
    }

    /** Shader packs can blur a tiny stack count into its luminous icon. Keep the native
     * text and camera transform, but composite it after Photon, outside all fog masks. */
    public static void label(Font font,int count,PoseStack pose,MultiBufferSource.BufferSource buffers) {
        if(HeldPhoton.dropShadowBody())return;
        if(PhotonShader.target()==null) {
            ParasiteDestructionClient.drawLabel(font,count,pose,buffers);
            return;
        }
        labelProjection.set(RenderSystem.getProjectionMatrix());
        var copy=new PoseStack();
        copy.last().pose().set(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
        labels.add(new Label(count,copy));
    }

    private static void flushLabels() {
        var mc=Minecraft.getInstance();
        var previous=new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting=RenderSystem.getVertexSorting();
        var stack=RenderSystem.getModelViewStack();
        boolean test=GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        int func=GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        stack.pushPose();
        try {
            stack.last().pose().identity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(labelProjection,sorting);
            for(var label:labels) ParasiteDestructionClient.drawLabel(mc.font,label.count(),label.pose(),mc.renderBuffers().bufferSource());
        } finally {
            labels.clear();
            RenderSystem.depthFunc(func);
            if(!test)RenderSystem.disableDepthTest();
            stack.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(previous,sorting);
        }
    }

    public static void begin(Matrix4f proj) {
        projection.set(proj);
        fogStart=RenderSystem.getShaderFogStart();
        fogEnd=RenderSystem.getShaderFogEnd();
        target=PhotonShader.target();
        pending=true;
    }

    public static Matrix4f inverseProjection() {return new Matrix4f(projection).invert();}

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void stage(RenderLevelStageEvent event) {
        if(HeldPhoton.dropShadowBody())return;
        if(event.getStage()==RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            // Snapshot geometry before luminous particles write fog depth.
            if(pending && target!=null) copyDepth(target.framebuffer(),target.width(),target.height());
            if(!depthLayers.isEmpty()) {
                try {
                    var destination=PhotonShader.target();
                    if(destination!=null && shader!=null) {
                        draw(depthLayers,event.getProjectionMatrix(),destination,-1);
                        if(DEBUG)LogUtils.getLogger().info("WAVE_QA fog layers={}",depthLayers.size());
                    }
                } finally { depthLayers.clear(); }
            }
        } else if(event.getStage()==RenderLevelStageEvent.Stage.AFTER_LEVEL && pending && !copied) {
            // Forge dispatches AFTER_LEVEL just before GameRenderer clears depth for the hand.
            var main=Minecraft.getInstance().getMainRenderTarget();
            copyDepth(main.frameBufferId,main.width,main.height);
        }
    }

    private static void copyDepth(int framebuffer,int w,int h) {
        if(w<=0||h<=0)return;
        int previous=GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int binding=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,framebuffer);
            if(depth==0)depth=GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,depth);
            if(w!=width || h!=height) {
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,GL12.GL_CLAMP_TO_EDGE);
                GL11.glCopyTexImage2D(GL11.GL_TEXTURE_2D,0,GL14.GL_DEPTH_COMPONENT24,0,0,w,h,0);
                width=w; height=h;
            } else GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D,0,0,0,0,0,w,h);
            copied=true;
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D,binding);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,previous);
        }
    }

    /** NativeHandPass calls here with its private hand depth still bound. In plain Forge the
     * GameRenderer tail does the same with main depth. Only the first call can consume a frame. */
    public static void finish() {
        if(pending) {
            pending=false;
            try { ParasiteShockwaveClient.resolve(); }
            finally { copied=false; target=null; }
        }
        if(!labels.isEmpty())flushLabels();
    }

    public static boolean late(List<EffectGeometry.Batch> batches,PoseStack pose,boolean hand) {
        if(batches.isEmpty() || shader==null || !copied)return false;
        boolean emitted=draw(List.of(new Layer(batches,pose)),projection,target,hand?1:0);
        if(DEBUG && emitted)LogUtils.getLogger().info("WAVE_QA route={} origin={} {} {}",
            hand?"hand":"fallback",pose.last().pose().m30(),pose.last().pose().m31(),pose.last().pose().m32());
        return emitted;
    }

    private static boolean draw(List<Layer> layers,Matrix4f proj,PhotonTarget photon,int mode) {
        boolean fog=mode<0;
        var savedShader=RenderSystem.getShader();
        var savedProj=new Matrix4f(RenderSystem.getProjectionMatrix());
        var sorting=RenderSystem.getVertexSorting();
        var mv=RenderSystem.getModelViewStack();
        int tex=RenderSystem.getShaderTexture(0), scene=RenderSystem.getShaderTexture(3);
        int fbo=GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int func=GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        boolean test=GL11.glIsEnabled(GL11.GL_DEPTH_TEST),write=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean cull=GL11.glIsEnabled(GL11.GL_CULL_FACE),blend=GL11.glIsEnabled(GL11.GL_BLEND);
        int sr=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB),dr=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int sa=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA),da=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK,mask);
        mv.pushPose();
        try {
            if(fog) {
                OculusPhoton.unlockColor();
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,photon.framebuffer());
            } else {
                mv.last().pose().identity();
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setShaderTexture(3,depth);
            }
            RenderSystem.setProjectionMatrix(proj,sorting);
            RenderSystem.enableDepthTest();
            // With the HUD hidden Photon has only a scaled scene buffer. In that case
            // the saved scene texture is the sole depth test, with no hand to occlude it.
            RenderSystem.depthFunc(!fog && photon!=null && !NativeHandPass.replaying()?GL11.GL_ALWAYS:GL11.GL_LEQUAL);
            RenderSystem.depthMask(fog);
            RenderSystem.disableCull();
            RenderSystem.colorMask(!fog,!fog,!fog,false);
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE);
            RenderSystem.setShader(()->shader);
            shader.safeGetUniform("DepthUV").set(photon==null?0f:photon.jitterX(),photon==null?0f:photon.jitterY(),
                photon==null?1f:photon.scale(),0f);
            shader.safeGetUniform("WavePass").set((float)mode,fog?photon.width():fogStart,fog?photon.height():fogEnd,
                photon==null || NativeHandPass.replaying()?1f:0f);
            fogTarget=fog?photon:null;
            return emit(layers);
        } finally {
            fogTarget=null;
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,fbo);
            RenderSystem.colorMask(mask.get(0)!=0,mask.get(1)!=0,mask.get(2)!=0,mask.get(3)!=0);
            RenderSystem.depthMask(write);
            RenderSystem.depthFunc(func);
            if(!test)RenderSystem.disableDepthTest();
            if(cull)RenderSystem.enableCull();
            RenderSystem.blendFuncSeparate(sr,dr,sa,da);
            if(!blend)RenderSystem.disableBlend();
            RenderSystem.setShaderTexture(0,tex);
            RenderSystem.setShaderTexture(3,scene);
            RenderSystem.setShader(()->savedShader);
            mv.popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(savedProj,sorting);
        }
    }

    private static LinkedHashMap<String,List<EffectGeometry.Batch>> groups(List<EffectGeometry.Batch> batches) {
        var result=new LinkedHashMap<String,List<EffectGeometry.Batch>>();
        for(var b:batches)if(b.mesh().triangles.length>0 && b.color()[3]>0)
            result.computeIfAbsent(b.material().texture,k->new ArrayList<>()).add(b);
        return result;
    }

    private static boolean emit(List<Layer> layers) {
        if(vertices==null)vertices=new BufferBuilder(65536);
        boolean emitted=false;
        for(var layer:layers) {
            for(var group:groups(layer.batches()).entrySet()) {
                RenderSystem.setShaderTexture(0,ResourceLocation.tryParse(group.getKey()));
                vertices.begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.NEW_ENTITY);
                for(var batch:group.getValue())ParasiteEffectsClient.emit(batch,layer.pose(),vertices);
                BufferUploader.drawWithShader(vertices.end());
                emitted=true;
            }
        }
        return emitted;
    }
}
