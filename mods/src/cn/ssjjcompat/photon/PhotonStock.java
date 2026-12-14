package cn.ssjjcompat.photon;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import java.io.IOException;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;

/** Selects Photon variants at SSJJ's callers of stock transparent materials. */
@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class PhotonStock {
  private static final Map<RenderType, RenderType> TRANSLUCENT_TYPES = new IdentityHashMap<>();
  private static final Map<RenderType, RenderType> EMISSIVE_TYPES = new IdentityHashMap<>();

  private PhotonStock() {}

  private enum Pass {
    TRANSLUCENT("rendertype_entity_translucent"),
    EMISSIVE("rendertype_entity_translucent_emissive"),
    SWIRL("rendertype_energy_swirl");

    private final ResourceLocation program;
    private PhotonShader shader;

    Pass(String program) {
      this.program = ResourceLocation.tryBuild("minecraft", program);
    }

    private boolean available() {
      return shader != null && PhotonShader.active();
    }

    private ShaderInstance select(ShaderInstance original, boolean additive) {
      if (!available() || OculusPhoton.isShadow() || PhotonShader.target() == null) return original;
      int multiplier = this == SWIRL ? GL11.GL_ONE : GL11.GL_SRC_ALPHA;
      int coverage = additive ? GL11.GL_ONE : GL11.GL_ONE_MINUS_SRC_ALPHA;
      shader.materialBlend(multiplier, coverage, GL11.GL_ONE, coverage);
      return shader;
    }
  }

  @SubscribeEvent
  public static void register(RegisterShadersEvent event) throws IOException {
    TRANSLUCENT_TYPES.clear();
    EMISSIVE_TYPES.clear();
    for (Pass pass : Pass.values()) pass.shader = null;
    if (!PhotonShader.oculusLoaded()) return;
    var resources = event.getResourceProvider();
    for (Pass pass : Pass.values()) {
      var shader = PhotonShader.stockVariant(resources, pass.program, DefaultVertexFormat.NEW_ENTITY);
      if (shader != null) {
        event.registerShader(shader, loaded -> pass.shader = (PhotonShader) loaded);
      }
    }
  }

  public static ShaderInstance emissiveShader(boolean additive) {
    return Pass.EMISSIVE.select(GameRenderer.getRendertypeEntityTranslucentEmissiveShader(), additive);
  }

  public static ShaderInstance currentEmissiveShader() {
    return Pass.EMISSIVE.select(RenderSystem.getShader(), false);
  }

  public static RenderType entityTranslucent(ResourceLocation texture) {
    RenderType original = RenderType.entityTranslucent(texture);
    return Pass.TRANSLUCENT.available()
        ? TRANSLUCENT_TYPES.computeIfAbsent(original, type -> new StockType(type, Pass.TRANSLUCENT)) : original;
  }

  public static RenderType entityTranslucentEmissive(ResourceLocation texture) {
    RenderType original = RenderType.entityTranslucentEmissive(texture);
    return Pass.EMISSIVE.available()
        ? EMISSIVE_TYPES.computeIfAbsent(original, type -> new StockType(type, Pass.EMISSIVE)) : original;
  }

  public static RenderType energySwirl(ResourceLocation texture, float u, float v) {
    RenderType original = RenderType.energySwirl(texture, u, v);
    return Pass.SWIRL.available() ? new StockType(original, Pass.SWIRL) : original;
  }

  public static final class StockType extends RenderType {
    private static final ShaderStateShard EMISSIVE_STATE = new ShaderStateShard(() -> emissiveShader(false));
    private final RenderType original;
    private final Pass pass;
    private ShaderInstance originalShader;
    private boolean replacedShader;

    private StockType(RenderType original, Pass pass) {
      // The three stock factories all request sort-on-upload for their quad layers.
      super(original.toString(), original.format(), original.mode(), original.bufferSize(),
          original.affectsCrumbling(), true, original::setupRenderState, original::clearRenderState);
      this.original = original;
      this.pass = pass;
    }

    public static ShaderStateShard emissiveState() {
      return EMISSIVE_STATE;
    }

    @Override
    public void setupRenderState() {
      super.setupRenderState();
      originalShader = RenderSystem.getShader();
      ShaderInstance selected = pass.select(originalShader, pass == Pass.SWIRL);
      replacedShader = selected != originalShader;
      if (replacedShader) RenderSystem.setShader(() -> selected);
    }

    @Override
    public void clearRenderState() {
      try {
        super.clearRenderState();
      } finally {
        if (replacedShader) {
          ShaderInstance shader = originalShader;
          RenderSystem.setShader(() -> shader);
        }
        originalShader = null;
        replacedShader = false;
      }
    }

    @Override
    public Optional<RenderType> outline() {
      return original.outline();
    }

    @Override
    public boolean isOutline() {
      return original.isOutline();
    }
  }
}
