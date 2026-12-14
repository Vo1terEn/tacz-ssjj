package cn.ssjjcompat.photon;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.util.ArrayDeque;
import java.util.IdentityHashMap;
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
        || !(RenderSystem.getShader() instanceof PhotonShader shader) || !shader.isVariant()
        || !(NativeHandPass.replaying() || PhotonShader.canDefer()) || BATCHES.size() >= MAX_BATCHES) return false;
    ClientLevel level = Minecraft.getInstance().level;
    if (level == null) return false;
    float[] color = RenderSystem.getShaderColor();
    BATCHES.addLast(new Batch(buffer, type, level, new Matrix4f(RenderSystem.getModelViewMatrix()),
        new Matrix4f(RenderSystem.getProjectionMatrix()), RenderSystem.getVertexSorting(),
        shader, shader.materialState(), color[0], color[1], color[2], color[3]));
    return true;
  }

  @SubscribeEvent
  public static void world(RenderLevelStageEvent event) {
    if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) flush();
  }

  @SubscribeEvent
  public static void endFrame(TickEvent.RenderTickEvent event) {
    if (event.phase == TickEvent.Phase.END) {
      discardPending();
      if (PhotonShader.active()) NativeHandPass.endFrame();
    }
  }

  public static void flush() {
    if (BATCHES.isEmpty()) return;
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
      while ((batch = BATCHES.pollFirst()) != null) {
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
      discardPending();
      previousMaterials.forEach(PhotonShader::restoreMaterial);
      modelView.popPose();
      RenderSystem.applyModelViewMatrix();
      RenderSystem.setProjectionMatrix(projection, sorting);
      RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]);
      RenderSystem.setShader(() -> previousShader);
    }
  }

  private static void discardPending() {
    Batch batch;
    while ((batch = BATCHES.pollFirst()) != null) batch.buffer().release();
  }

  private record Batch(BufferBuilder.RenderedBuffer buffer, RenderType type, ClientLevel level,
                       Matrix4f modelView, Matrix4f projection, VertexSorting sorting,
                       PhotonShader shader, PhotonShader.MaterialState material,
                       float red, float green, float blue, float alpha) {}
}
