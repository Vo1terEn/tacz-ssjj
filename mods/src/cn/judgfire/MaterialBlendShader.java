package cn.judgfire;

import cn.ssjjcompat.photon.PhotonShader;
import cn.ssjjcompat.photon.HeldPhoton;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;

/** Keeps the blend factors authored by each of Judgment's source materials. */
public final class MaterialBlendShader extends PhotonShader {
  public MaterialBlendShader(ResourceProvider resources, ResourceLocation name, VertexFormat format) throws IOException {
    super(resources, name, format);
    setBlend(770, 771, 1, 771);
  }

  public void setBlend(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
    materialBlend(srcRgb, dstRgb, srcAlpha, dstAlpha);
  }

  @Override public void apply() {
    boolean fog = HeldPhoton.writingJudgmentFog();
    safeGetUniform("JudgmentFog").set(fog ? 1f : 0f);
    HeldPhoton.bindJudgmentDepth(this);
    super.apply();
    if (fog) {
      // Iris can lock masks until PhotonShader.bind has selected the world FBO.
      RenderSystem.colorMask(false, false, false, false);
      RenderSystem.depthMask(true);
    }
  }

  @Override public void clear() {
    if (HeldPhoton.writingJudgmentFog()) RenderSystem.depthMask(false);
    super.clear();
  }
}
