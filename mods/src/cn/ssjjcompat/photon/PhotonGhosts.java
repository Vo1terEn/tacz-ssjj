package cn.ssjjcompat.photon;

import com.mojang.blaze3d.vertex.BufferBuilder;
import java.util.function.Consumer;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.pipeline.WorldRenderingPhase;
import net.minecraft.client.renderer.MultiBufferSource;
import org.slf4j.LoggerFactory;

/** Flushes native clone layers before Photon consumes its opaque entity buffers. */
public final class PhotonGhosts {
  private static MultiBufferSource.BufferSource buffers;
  private static boolean unavailable;

  private PhotonGhosts() {}

  public static boolean active() {
    if (unavailable || !PhotonShader.active()) return false;
    try {
      return OculusPhase.ready();
    } catch (LinkageError | RuntimeException failure) {
      disable(failure);
      return false;
    }
  }

  public static void render(Consumer<MultiBufferSource.BufferSource> draw) {
    Runnable restore;
    try {
      restore = OculusPhase.enter();
    } catch (LinkageError | RuntimeException failure) {
      disable(failure);
      return;
    }
    try {
      // The global Oculus buffer has its own entity/particle flush schedule.
      if (buffers == null) buffers = MultiBufferSource.immediate(new BufferBuilder(32768));
      try {
        draw.accept(buffers);
      } finally {
        buffers.endBatch();
      }
    } finally {
      restore.run();
    }
  }

  private static void disable(Throwable failure) {
    unavailable = true;
    LoggerFactory.getLogger("SSJJ Photon").warn("Oculus clone rendering adapter unavailable", failure);
  }

  private static final class OculusPhase {
    private static boolean ready() {
      return Iris.getPipelineManager().getPipelineNullable() instanceof IrisRenderingPipeline
          && !OculusPhoton.isShadow();
    }

    private static Runnable enter() {
      var pipeline = Iris.getPipelineManager().getPipelineNullable();
      var previous = pipeline.getPhase();
      pipeline.setPhase(WorldRenderingPhase.ENTITIES);
      return () -> pipeline.setPhase(previous);
    }
  }
}
