package cn.ssjjcompat.photon;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import cn.judgfire.MaterialBlendShader;
import com.mojang.logging.LogUtils;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.RenderType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/** Holds finished hand buffers until their transparent target can participate in the composite. */
@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT)
public final class HeldPhoton {
  private static final ArrayDeque<Batch> BATCHES = new ArrayDeque<>();
  private static final ArrayDeque<Batch> FOG = new ArrayDeque<>();
  private static BufferBuilder fogVertices;
  private static int fogBytes;
  private static boolean writingFog;
  private static PhotonTarget scene;
  private static final Matrix4f worldProjection = new Matrix4f();
  private static final int MAX_BATCHES = 256;
  private static MultiBufferSource.BufferSource nativeHandBuffers;

  private HeldPhoton() {}

  public static MultiBufferSource.BufferSource bodyBuffers(RenderBuffers renderer) {
    if (!PhotonShader.active() || !NativeHandPass.replaying()) return renderer.bufferSource();
    // These native delegates flush each material themselves. The Iris entity buffer
    // no longer has a world flush after the resolved hand pass.
    if (nativeHandBuffers == null) nativeHandBuffers = MultiBufferSource.immediate(new BufferBuilder(65536));
    return nativeHandBuffers;
  }

  public static boolean dropShadowBody() {
    return PhotonShader.active() && OculusPhoton.isShadow();
  }

  public static boolean tryDefer(BufferBuilder.RenderedBuffer buffer, RenderType type) {
    if (!PhotonShader.active() || !RenderSystem.isOnRenderThread()
        || !(RenderSystem.getShader() instanceof PhotonShader shader) || !shader.isVariant()) return false;
    boolean hand = NativeHandPass.replaying() || PhotonShader.canDefer();
    if (!hand && !(shader instanceof MaterialBlendShader)) return false;
    ClientLevel level = Minecraft.getInstance().level;
    if (level == null) return false;
    if (hand && BATCHES.size() >= MAX_BATCHES) return false;
    if (!hand) {
      if (writingFog || dropShadowBody() || PhotonShader.target() == null
          || shader.getUniform("JudgmentFog") == null) return false;
      // The color draw owns its original buffer. Keep a bounded unsorted vertex copy
      // for the depth-only pass, after every overlapping translucent color layer.
      var vertices = buffer.vertexBuffer();
      if (FOG.size() < MAX_BATCHES && vertices.remaining() <= 4194304 - fogBytes) {
        fogBytes += vertices.remaining();
        if (fogVertices == null) fogVertices = new BufferBuilder(65536);
        fogVertices.begin(type.mode(), type.format());
        fogVertices.putBulkData(vertices);
        FOG.addLast(capture(fogVertices.end(), type, level, shader));
      }
      return false;
    }
    BATCHES.addLast(capture(buffer, type, level, shader));
    return true;
  }

  private static Batch capture(BufferBuilder.RenderedBuffer buffer, RenderType type, ClientLevel level, PhotonShader shader) {
    float[] color = RenderSystem.getShaderColor();
    return new Batch(buffer, type, level, new Matrix4f(RenderSystem.getModelViewMatrix()),
        new Matrix4f(RenderSystem.getProjectionMatrix()), RenderSystem.getVertexSorting(),
        shader, shader.materialState(), color[0], color[1], color[2], color[3]);
  }

  public static boolean writingJudgmentFog() { return writingFog; }

  public static void bindJudgmentDepth(MaterialBlendShader shader) {
    var uv = shader.getUniform("JudgmentDepthUV");
    if (uv == null) return;
    if (scene == null || !NativeHandPass.replaying()) {
      uv.set(0f, 0f, 0f, 0f);
      shader.setSampler("JudgmentDepth", null);
      return;
    }
    // The resolved hand owns a separate depth renderbuffer. The original world
    // depth texture remains readable, including Photon's scaled and jittered area.
    var target = Minecraft.getInstance().getMainRenderTarget();
    shader.setSampler("JudgmentDepth", target.getDepthTextureId());
    uv.set(scene.jitterX(), scene.jitterY(), scene.scale(), RenderSystem.getShaderFogEnd());
    shader.safeGetUniform("JudgmentWorld").set(worldProjection);
  }

  @SubscribeEvent(priority=EventPriority.LOWEST)
  public static void fog(RenderLevelStageEvent event) {
    if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES
        || !PhotonShader.active() || dropShadowBody()) return;
    scene = PhotonShader.target();
    worldProjection.set(event.getProjectionMatrix());
    if (scene == null || FOG.isEmpty()) return;
    writingFog = true;
    try {
      if (Boolean.getBoolean("ssjj.photon.debug"))
        LogUtils.getLogger().info("JUDGMENT_QA fog batches={}", FOG.size());
      flush(FOG);
    } finally {
      writingFog = false;
    }
  }

  @SubscribeEvent
  public static void world(RenderLevelStageEvent event) {
    if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) flush();
  }

  public static long judgmentDraws() {
    return PhotonShader.active() ? PhotonShader.routedDraws() : PhotonShader.nativeDraws();
  }

  @SubscribeEvent
  public static void endFrame(TickEvent.RenderTickEvent event) {
    if (event.phase == TickEvent.Phase.END) {
      discardPending(BATCHES);
      discardPending(FOG);
      scene = null;
      fogBytes = 0;
      if (PhotonShader.active()) NativeHandPass.endFrame();
    }
  }

  public static void flush() {
    flush(BATCHES);
  }

  private static void flush(ArrayDeque<Batch> queue) {
    if (queue.isEmpty()) return;
    var projection = new Matrix4f(RenderSystem.getProjectionMatrix());
    var sorting = RenderSystem.getVertexSorting();
    var previousShader = RenderSystem.getShader();
    var color = RenderSystem.getShaderColor().clone();
    var previousMaterials = new IdentityHashMap<PhotonShader, PhotonShader.MaterialState>();
    var modelView = RenderSystem.getModelViewStack();
    modelView.pushPose();
    try {
      ClientLevel level = Minecraft.getInstance().level;
      Batch batch;
      while ((batch = queue.pollFirst()) != null) {
        if (batch.level() != level) {
          batch.buffer().release();
          continue;
        }
        modelView.last().pose().set(batch.modelView());
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(batch.projection(), batch.sorting());
        boolean handedOff = false;
        try {
          previousMaterials.computeIfAbsent(batch.shader(), PhotonShader::materialState);
          batch.type().setupRenderState();
          if (RenderSystem.getShader() == batch.shader()) batch.shader().restoreMaterial(batch.material());
          RenderSystem.setShaderColor(batch.red(), batch.green(), batch.blue(), batch.alpha());
          handedOff = true;
          BufferUploader.drawWithShader(batch.buffer());
        } finally {
          if (!handedOff) batch.buffer().release();
          batch.type().clearRenderState();
        }
      }
    } finally {
      discardPending(queue);
      previousMaterials.forEach(PhotonShader::restoreMaterial);
      modelView.popPose();
      RenderSystem.applyModelViewMatrix();
      RenderSystem.setProjectionMatrix(projection, sorting);
      RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
      RenderSystem.setShader(() -> previousShader);
    }
  }

  private static void discardPending(ArrayDeque<Batch> queue) {
    Batch batch;
    while ((batch = queue.pollFirst()) != null) batch.buffer().release();
  }

  private record Batch(BufferBuilder.RenderedBuffer buffer, RenderType type, ClientLevel level,
                       Matrix4f modelView, Matrix4f projection, VertexSorting sorting,
                       PhotonShader shader, PhotonShader.MaterialState material,
                       float red, float green, float blue, float alpha) {}
}
