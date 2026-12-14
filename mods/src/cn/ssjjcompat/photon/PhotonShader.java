package cn.ssjjcompat.photon;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceProvider;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.slf4j.LoggerFactory;

/** Keeps the native Forge shader draw and routes only SSJJ materials into Photon 1.4. */
@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT)
public class PhotonShader extends ShaderInstance {
  private static final boolean DEBUG = Boolean.getBoolean("ssjj.photon.debug");
  private static final ByteBuffer COLOR_MASK = BufferUtils.createByteBuffer(4);
  private static final String[] MATERIAL_UNIFORMS = {"EffectTime", "MainST", "MaskST", "NoiseST",
      "Scroll", "Tint", "Params", "Force", "HeatTime", "FlowOffset", "Custom", "WrapMain", "WrapMask",
      "WrapNoise", "ScreenSize", "ModelST", "ModelMaskST", "ModelPan", "ModelColor", "Refraction", "Dis",
      "AdditiveEnergy", "ParticleTint", "LegacyMode", "LuminousCoverage", "NoiseScroll", "Tiles", "Cell",
      "Clock", "Brightness", "Alpha", "Contrast", "Warp", "Masked", "EffectMat", "ParticleMat",
      "ParticleColor", "ParticleUV"};
  private static boolean photonFrame;
  private static boolean warned;
  private static long frame;
  private static long nativeDraws;
  private static long routedDraws;

  private final Uniform output;
  private final Uniform clip;
  private final boolean samplesScene;
  private final boolean defaultAdditive;
  private final boolean emissiveStock;
  private final Uniform[] materialUniforms;
  private final int materialValueCount;
  private boolean configuredBlend;
  private int sourceRgb = GL11.GL_SRC_ALPHA;
  private int destRgb = GL11.GL_ONE_MINUS_SRC_ALPHA;
  private int sourceAlpha = GL11.GL_ONE;
  private int destAlpha = GL11.GL_ONE_MINUS_SRC_ALPHA;

  private int outputMode;
  private int tracedDraws, traceQuery;
  private boolean redirected;
  private boolean blendEnabled;
  private int framebuffer, colorMask;
  private int previousSrcRgb, previousDstRgb, previousSrcAlpha, previousDstAlpha;
  private int previousRgbEquation, previousAlphaEquation;

  public PhotonShader(ResourceProvider resources, String name, VertexFormat format) throws IOException {
    this(resources, ResourceLocation.tryParse(name), format);
  }

  public PhotonShader(ResourceProvider resources, ResourceLocation name, VertexFormat format) throws IOException {
    this(resources, name, format, variant(resources, name));
  }

  private PhotonShader(ResourceProvider resources, ResourceLocation name, VertexFormat format,
                       ResourceLocation program) throws IOException {
    super(resources, program, format);
    output = getUniform("SsjjPhotonOutput");
    clip = getUniform("SsjjPhotonClip");
    materialUniforms = output == null ? new Uniform[0] : Arrays.stream(MATERIAL_UNIFORMS)
        .map(this::getUniform).filter(Objects::nonNull).toArray(Uniform[]::new);
    materialValueCount = Arrays.stream(materialUniforms).mapToInt(Uniform::getCount).sum();
    samplesScene = name.getNamespace().equals("judgfire")
        && (name.getPath().startsWith("skin_world_") || name.getPath().equals("world_native"));
    emissiveStock = name.getPath().equals("rendertype_entity_translucent_emissive");
    defaultAdditive = switch (name.getPath()) {
      case "muzzle_additive", "static_particle", "shared_effect", "dimension_effect", "parasite_effect",
          "rendertype_energy_swirl" -> true;
      default -> false;
    };
  }

  private static ResourceLocation variant(ResourceProvider resources, ResourceLocation shader) {
    if (!oculusLoaded()) return shader;
    ResourceLocation alias = alias(shader);
    var path = ResourceLocation.tryBuild(alias.getNamespace(), "shaders/core/" + alias.getPath() + ".json");
    var resource = resources.getResource(path);
    return resource.isPresent() && compatibleSources(resources, resource.get()) ? alias : shader;
  }

  private static ResourceLocation alias(ResourceLocation shader) {
    return ResourceLocation.tryBuild("ssjj_photon", shader.getNamespace() + '_' + shader.getPath());
  }

  private static boolean compatibleSources(ResourceProvider resources, Resource alias) {
    // Let resource packs that replace a material program keep their original draw path.
    try (var reader = alias.openAsReader()) {
      var originals = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("ssjjOriginalFiles");
      if (originals == null || originals.size() != 3) return false;
      MessageDigest hash = MessageDigest.getInstance("SHA-256");
      for (var entry : originals.entrySet()) {
        var path = ResourceLocation.tryParse(entry.getKey());
        if (path == null) return false;
        try (var stream = resources.open(path)) {
          if (!HexFormat.of().formatHex(hash.digest(stream.readAllBytes())).equals(entry.getValue().getAsString())) {
            return false;
          }
        }
      }
      return true;
    } catch (IOException | NoSuchAlgorithmException | RuntimeException ignored) {
      return false;
    }
  }

  static PhotonShader stockVariant(ResourceProvider resources, ResourceLocation name, VertexFormat format)
      throws IOException {
    ResourceLocation alias = variant(resources, name);
    return alias.equals(name) ? null : new PhotonShader(resources, name, format, alias);
  }

  static boolean oculusLoaded() {
    return ModList.get().isLoaded("oculus");
  }

  @SubscribeEvent
  public static void frame(TickEvent.RenderTickEvent event) {
    if (event.phase != TickEvent.Phase.START) return;
    frame++;
    photonFrame = false;
    if (oculusLoaded()) {
      try {
        photonFrame = OculusPhoton.isPhoton();
      } catch (LinkageError | RuntimeException failure) {
        report(failure);
      }
    }
  }

  static PhotonTarget target() {
    if (!photonFrame) return null;
    try {
      return OculusPhoton.target(frame);
    } catch (LinkageError | RuntimeException failure) {
      photonFrame = false;
      report(failure);
      return null;
    }
  }

  private static void report(Throwable failure) {
    if (!warned) {
      warned = true;
      LoggerFactory.getLogger("SSJJ Photon").warn("Oculus render adapter unavailable", failure);
    }
  }

  public static long nativeDraws() { return nativeDraws; }
  public static long routedDraws() { return routedDraws; }

  static boolean active() { return photonFrame; }

  boolean isVariant() { return output != null && clip != null; }

  static boolean canDefer() {
    if (!photonFrame) return false;
    try {
      return !OculusPhoton.isShadow() && OculusPhoton.handActive();
    } catch (LinkageError | RuntimeException failure) {
      photonFrame = false;
      report(failure);
      return false;
    }
  }

  protected final void materialBlend(int srcRgb, int dstRgb, int srcAlpha, int dstAlpha) {
    configuredBlend = true;
    sourceRgb = srcRgb;
    destRgb = dstRgb;
    sourceAlpha = srcAlpha;
    destAlpha = dstAlpha;
  }

  MaterialState materialState() {
    int[] values = new int[materialValueCount];
    int offset = 0;
    for (Uniform uniform : materialUniforms) {
      int count = uniform.getCount();
      var floats = uniform.getFloatBuffer();
      if (floats == null) {
        uniform.getIntBuffer().get(0, values, offset, count);
      } else {
        for (int i = 0; i < count; i++) values[offset + i] = Float.floatToRawIntBits(floats.get(i));
      }
      offset += count;
    }
    return new MaterialState(values, configuredBlend, sourceRgb, destRgb, sourceAlpha, destAlpha);
  }

  void restoreMaterial(MaterialState state) {
    configuredBlend = state.configured();
    sourceRgb = state.sourceRgb();
    destRgb = state.destRgb();
    sourceAlpha = state.sourceAlpha();
    destAlpha = state.destAlpha();
    int offset = 0;
    for (Uniform uniform : materialUniforms) {
      int count = uniform.getCount();
      var floats = uniform.getFloatBuffer();
      if (floats == null) {
        uniform.getIntBuffer().put(0, state.values(), offset, count);
      } else {
        for (int i = 0; i < count; i++) floats.put(i, Float.intBitsToFloat(state.values()[offset + i]));
      }
      offset += count;
    }
    markDirty();
  }

  record MaterialState(int[] values, boolean configured, int sourceRgb, int destRgb, int sourceAlpha, int destAlpha) {}

  @Override
  public void apply() {
    if (!isVariant() || !photonFrame) {
      applyNative(0);
      return;
    }
    if (OculusPhoton.isShadow()) {
      applyNative(-1);
      return;
    }
    PhotonTarget target = target();
    if (target == null) {
      applyNative(0);
      return;
    }
    saveState();
    if (samplesScene && target.sceneTexture() != 0) setScene(target);
    boolean additive = configuredBlend ? destRgb == GL11.GL_ONE
        : blendEnabled ? previousDstRgb == GL11.GL_ONE : defaultAdditive;
    int mode = (configuredBlend ? sourceRgb == GL11.GL_ONE : blendEnabled && previousSrcRgb == GL11.GL_ONE) ? 2 : 1;
    output.set((float) mode, additive ? 0f : 1f, (float) target.width(), (float) target.height());
    // Vanilla fullbright emission needs headroom in Photon's exposed linear scene.
    clip.set(target.jitterX(), target.jitterY(), target.scale(), emissiveStock ? 16f : 1f);
    outputMode = mode;

    // The destination belongs to Iris. Binding its verified FBO directly avoids applying a second
    // program, which would replace the source shader's sampler bindings and uniforms.
    redirected = true;
    try {
      super.apply();
      OculusPhoton.unlockColor();
      GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.framebuffer());
      RenderSystem.colorMask(true, true, true, true);
      RenderSystem.enableBlend();
      RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
      RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA,
          GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
      if (DEBUG && tracedDraws++ < 4) {
        LoggerFactory.getLogger("SSJJ Photon").info("Route {} frame={} target={} mode={} add={} depth={} color={}",
            getName(), frame, target, mode, additive, GL11.glIsEnabled(GL11.GL_DEPTH_TEST), colorMask);
        if (GL15.glGetQueryi(GL15.GL_SAMPLES_PASSED, GL15.GL_CURRENT_QUERY) == 0) {
          traceQuery = GL15.glGenQueries();
          GL15.glBeginQuery(GL15.GL_SAMPLES_PASSED, traceQuery);
        }
      }
      routedDraws++;
    } catch (RuntimeException | Error error) {
      restoreState();
      throw error;
    }
  }

  private void applyNative(int mode) {
    if (output != null && outputMode != mode) {
      output.set((float) mode, 1f, 0f, 0f);
      if (clip != null) clip.set(0f, 0f, 1f, 0f);
      outputMode = mode;
    }
    super.apply();
    if (configuredBlend) {
      RenderSystem.enableBlend();
      RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
      RenderSystem.blendFuncSeparate(sourceRgb, destRgb, sourceAlpha, destAlpha);
    }
    if (mode == 0) nativeDraws++;
  }

  public static boolean hasScene() {
    var target = target();
    return target != null && target.sceneTexture() != 0;
  }

  public static boolean bindScene(ShaderInstance shader) {
    if (!(shader instanceof PhotonShader effect)) return false;
    var target = target();
    if (target == null || target.sceneTexture() == 0) return false;
    effect.setScene(target);
    return true;
  }

  private void setScene(PhotonTarget target) {
    setSampler("SceneSampler", target.sceneTexture());
    safeGetUniform("ScreenSize").set((float) target.width(), (float) target.height());
  }

  @Override
  public void clear() {
    try {
      super.clear();
    } finally {
      if (traceQuery != 0) {
        GL15.glEndQuery(GL15.GL_SAMPLES_PASSED);
        LoggerFactory.getLogger("SSJJ Photon").info("Samples {}: {}", getName(),
            GL15.glGetQueryObjecti(traceQuery, GL15.GL_QUERY_RESULT));
        GL15.glDeleteQueries(traceQuery);
        traceQuery = 0;
      }
      if (redirected) restoreState();
    }
  }

  private void saveState() {
    framebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
    GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, COLOR_MASK);
    colorMask = (COLOR_MASK.get(0) != 0 ? 1 : 0) | (COLOR_MASK.get(1) != 0 ? 2 : 0)
        | (COLOR_MASK.get(2) != 0 ? 4 : 0) | (COLOR_MASK.get(3) != 0 ? 8 : 0);
    blendEnabled = GL11.glIsEnabled(GL11.GL_BLEND);
    previousSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
    previousDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
    previousSrcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
    previousDstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
    previousRgbEquation = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
    previousAlphaEquation = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
  }

  private void restoreState() {
    redirected = false;
    OculusPhoton.unlockColor();
    GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
    RenderSystem.colorMask((colorMask & 1) != 0, (colorMask & 2) != 0, (colorMask & 4) != 0, (colorMask & 8) != 0);
    if (blendEnabled) RenderSystem.enableBlend();
    else RenderSystem.disableBlend();
    GL20.glBlendEquationSeparate(previousRgbEquation, previousAlphaEquation);
    RenderSystem.blendFuncSeparate(previousSrcRgb, previousDstRgb, previousSrcAlpha, previousDstAlpha);
  }
}
