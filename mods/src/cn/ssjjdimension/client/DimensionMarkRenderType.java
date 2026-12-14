package cn.ssjjdimension.client;

import cn.ssjjcompat.photon.PhotonStock;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/** The source mark and field materials use separate additive and alpha passes. */
public final class DimensionMarkRenderType extends RenderType {
  private record Key(ResourceLocation texture, boolean additive) {}

  private static final Map<Key, RenderType> CACHE = new HashMap<>();
  private static final TransparencyStateShard ADDITIVE = new TransparencyStateShard("dimension_mark_additive", () -> {
    RenderSystem.enableBlend();
    RenderSystem.blendFunc(770, 1);
  }, () -> {
    RenderSystem.disableBlend();
    RenderSystem.defaultBlendFunc();
  });

  private DimensionMarkRenderType() {
    super("dimension_mark", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256,
        false, false, () -> {}, () -> {});
  }

  public static RenderType of(ResourceLocation texture, boolean additive) {
    return CACHE.computeIfAbsent(new Key(texture, additive), key -> create("dimension_target_source",
        DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 65536, false, false,
        CompositeState.builder().setShaderState(new ShaderStateShard(() -> PhotonStock.emissiveShader(key.additive())))
            .setTextureState(new TextureStateShard(key.texture(), true, false))
            .setTransparencyState(key.additive() ? ADDITIVE : TRANSLUCENT_TRANSPARENCY)
            .setCullState(NO_CULL).setWriteMaskState(COLOR_WRITE).setDepthTestState(LEQUAL_DEPTH_TEST)
            .createCompositeState(false)));
  }
}
