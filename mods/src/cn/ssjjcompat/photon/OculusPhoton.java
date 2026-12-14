package cn.ssjjcompat.photon;

import com.mojang.blaze3d.platform.GlStateManager;
import java.lang.reflect.Field;
import java.util.regex.Pattern;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;
import net.irisshaders.iris.gl.blending.DepthColorStorage;
import net.irisshaders.iris.gl.framebuffer.GlFramebuffer;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.pipeline.programs.ExtendedShader;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.irisshaders.iris.targets.RenderTarget;
import net.irisshaders.iris.targets.RenderTargets;
import net.irisshaders.iris.uniforms.SystemTimeUniforms;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/** Oculus adapter. The Forge client only resolves this class when Oculus is loaded. */
final class OculusPhoton {
  private static final IrisApi API = IrisApi.getInstance();
  private static final Pattern PHOTON_NAME = Pattern.compile("photon.*(?<![0-9])1\\.4(?:[^0-9]|$)",
      Pattern.CASE_INSENSITIVE);
  private static final Field TARGETS = field(IrisRenderingPipeline.class, "renderTargets");
  private static final Field BEFORE = field(ExtendedShader.class, "writingToBeforeTranslucent");
  private static final Field AFTER = field(ExtendedShader.class, "writingToAfterTranslucent");
  private static final ShaderKey[] PROGRAMS = {ShaderKey.TEXTURED, ShaderKey.TEXTURED_COLOR,
      ShaderKey.PARTICLES_TRANS, ShaderKey.HAND_TRANSLUCENT};
  private static IrisRenderingPipeline cachedPipeline;
  private static long cachedFrame = Long.MIN_VALUE;
  private static boolean checkedBefore, checkedAfter;
  private static PhotonTarget before, after;

  private OculusPhoton() {}

  static boolean isPhoton() {
    if (!API.isShaderPackInUse()) return false;
    String pack = Iris.getCurrentPackName();
    return pack != null && PHOTON_NAME.matcher(pack).find();
  }

  static boolean isShadow() {
    return API.isRenderingShadowPass();
  }

  static void unlockColor() {
    if (DepthColorStorage.isDepthColorLocked()) DepthColorStorage.unlockDepthColor();
  }

  static PhotonTarget target(long frame) {
    if (!(Iris.getPipelineManager().getPipelineNullable() instanceof IrisRenderingPipeline pipeline)
        || !pipeline.shouldOverrideShaders()) return null;
    if (cachedPipeline != pipeline || cachedFrame != frame) {
      cachedPipeline = pipeline;
      cachedFrame = frame;
      checkedBefore = checkedAfter = false;
      before = after = null;
    }
    if (pipeline.isBeforeTranslucent) {
      if (!checkedBefore) {
        checkedBefore = true;
        before = findTarget(pipeline, true);
      }
      return before;
    }
    if (!checkedAfter) {
      checkedAfter = true;
      after = findTarget(pipeline, false);
    }
    return after;
  }

  private static PhotonTarget findTarget(IrisRenderingPipeline pipeline, boolean early) {
    var targets = (RenderTargets) read(TARGETS, pipeline);
    if (targets == null) return null;
    RenderTarget translucent = targets.get(13);
    if (translucent == null) return null;
    for (ShaderKey key : PROGRAMS) {
      if (!(pipeline.getShaderMap().getShader(key) instanceof ExtendedShader shader)) continue;
      var framebuffer = (GlFramebuffer) read(early ? BEFORE : AFTER, shader);
      if (framebuffer == null || !writesTo(framebuffer.getId(), translucent)) continue;
      var lit = targets.get(0);
      var flipped = early ? pipeline.getFlippedAfterPrepare() : pipeline.getFlippedAfterTranslucent();
      int scene = lit == null ? 0 : flipped.contains(0) ? lit.getAltTexture() : lit.getMainTexture();
      if (scene == translucent.getMainTexture() || scene == translucent.getAltTexture()) scene = 0;
      var pack = Iris.getCurrentPack().orElse(null);
      float scale = 1, jitterX = 0, jitterY = 0;
      int width = translucent.getWidth();
      if (pack != null && width > 0) {
        var values = pack.getShaderPackOptions().getOptionValues();
        if (values.getBooleanValueOrDefault("TAA")) {
          boolean upscale = values.getBooleanValueOrDefault("TAAU");
          float strength = upscale ? 1.0f : 0.66f;
          if (upscale) {
            scale = Float.parseFloat(values.getStringValueOrDefault("TAAU_RENDER_SCALE"));
            if (!(scale > 0 && scale <= 1)) return null;
          }
          int index = SystemTimeUniforms.COUNTER.getAsInt();
          jitterX = jitter(1.3247179572f, index) * strength / width;
          jitterY = jitter(1.7548776662f, index) * strength / width;
        }
      }
      return new PhotonTarget(framebuffer.getId(), scene, width, translucent.getHeight(), jitterX, jitterY, scale);
    }
    return null;
  }

  // Photon 1.4's taa_offset expression in shaders.properties uses viewWidth for both axes.
  private static float jitter(float step, int index) {
    float sample = step * index + 0.5f;
    return (sample - (float) Math.floor(sample)) * 2 - 1;
  }

  private static boolean writesTo(int framebuffer, RenderTarget target) {
    int previous = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
    try {
      GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
      int attachment = GL11.glGetInteger(GL20.GL_DRAW_BUFFER0);
      if (attachment < GL30.GL_COLOR_ATTACHMENT0) return false;
      int texture = GL30.glGetFramebufferAttachmentParameteri(GL30.GL_DRAW_FRAMEBUFFER, attachment,
          GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
      return texture != 0 && (texture == target.getMainTexture() || texture == target.getAltTexture());
    } finally {
      GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previous);
    }
  }

  static boolean handActive() {
    return net.irisshaders.iris.pathways.HandRenderer.INSTANCE.isActive();
  }

  private static Field field(Class<?> type, String name) {
    try {
      Field field = type.getDeclaredField(name);
      return field.trySetAccessible() ? field : null;
    } catch (ReflectiveOperationException ignored) {
      return null;
    }
  }

  private static Object read(Field field, Object instance) {
    if (field == null) return null;
    try {
      return field.get(instance);
    } catch (IllegalAccessException ignored) {
      return null;
    }
  }
}
