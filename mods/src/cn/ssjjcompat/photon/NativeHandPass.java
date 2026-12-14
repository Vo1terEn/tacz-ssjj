package cn.ssjjcompat.photon;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.item.IGun;
import net.irisshaders.iris.mixin.GameRendererAccessor;
import net.irisshaders.iris.pathways.HandRenderer;
import net.irisshaders.iris.pipeline.WorldRenderingPipeline;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

/** Renders the held model and its body layers without world-space temporal history. */
public final class NativeHandPass {
  private static final int[] viewport = new int[4];
  private static final java.nio.ByteBuffer colorMask = BufferUtils.createByteBuffer(4);
  private static Pending pending;
  private static boolean replaying;
  private static int framebuffer, depth, depthWidth, depthHeight;
  private static long renderedHands;
  private static MultiBufferSource.BufferSource hands;

  private NativeHandPass() {}

  public static boolean replaying() { return replaying; }
  public static long renderedHands() { return renderedHands; }

  public static boolean deferSolid(HandRenderer renderer, PoseStack worldPose, float partialTick, Camera camera,
                                   GameRenderer game, WorldRenderingPipeline pipeline) {
    if (replaying || !PhotonShader.active() || !RenderSystem.isOnRenderThread()) return false;
    var mc = Minecraft.getInstance();
    if (mc.level == null || mc.player == null || !mc.options.getCameraType().isFirstPerson()
        || camera.getEntity() != mc.player || mc.player.isSpectator() || mc.options.hideGui || mc.player.isSleeping()) {
      return false;
    }
    var stack = mc.player.getMainHandItem();
    var gun = IGun.getIGunOrNull(stack);
    var id = gun == null ? null : gun.getGunId(stack);
    if (id == null || !isSsjjGun(id.getNamespace())) return false;
    var pose = new PoseStack();
    pose.last().pose().set(worldPose.last().pose());
    pose.last().normal().set(worldPose.last().normal());
    pending = new Pending(pose, partialTick, camera, game, mc.level,
        new Matrix4f(RenderSystem.getModelViewMatrix()));
    return true;
  }

  private static boolean isSsjjGun(String namespace) {
    return switch (namespace) {
      case "judgfire", "eyeofpunishment", "ssjj_zeus", "ssjj_dimension", "ssjjparasite2",
          "ssjj_hyper", "ssjj_dark", "ssjj_shield" -> true;
      default -> false;
    };
  }

  public static boolean deferTranslucent() { return !replaying && pending != null; }

  static void endFrame() { pending = null; }

  public static void draw() {
    Pending hand = pending;
    pending = null;
    if (hand == null || hand.level() != Minecraft.getInstance().level) return;
    var mc = Minecraft.getInstance();
    var target = mc.getMainRenderTarget();
    int previousFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
    GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
    boolean previousDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
    boolean previousDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
    int previousDepthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
    double previousDepthClear = GL11.glGetDouble(GL11.GL_DEPTH_CLEAR_VALUE);
    boolean previousBlend = GL11.glIsEnabled(GL11.GL_BLEND);
    GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, colorMask);
    float[] previousColor = RenderSystem.getShaderColor().clone();
    var previousProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
    var sorting = RenderSystem.getVertexSorting();
    var modelView = RenderSystem.getModelViewStack();
    modelView.pushPose();
    try {
      // TAAU leaves world depth in a scaled viewport. Hand geometry uses its own full-size depth
      // surface and the already-resolved color attachment.
      OculusPhoton.unlockColor();
      if (bindForeground(target.getColorTextureId(), target.width, target.height)) {
        GlStateManager._viewport(0, 0, target.width, target.height);
        RenderSystem.depthMask(true);
        RenderSystem.clearDepth(1);
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
      } else {
        target.bindWrite(true);
      }
      RenderSystem.enableDepthTest();
      RenderSystem.depthFunc(GL11.GL_LEQUAL);
      RenderSystem.colorMask(true, true, true, true);
      RenderSystem.setShaderColor(1, 1, 1, 1);
      RenderSystem.disableBlend();
      modelView.last().pose().set(hand.modelView());
      RenderSystem.applyModelViewMatrix();
      replaying = true;
      renderNativeHand(mc, hand);
      HeldPhoton.flush();
      ParasiteWavePass.finish();
      renderedHands++;
    } finally {
      replaying = false;
      GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
      GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
          GL11.GL_TEXTURE_2D, 0, 0);
      GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousFramebuffer);
      GlStateManager._viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
      RenderSystem.depthMask(previousDepthMask);
      RenderSystem.depthFunc(previousDepthFunc);
      RenderSystem.clearDepth(previousDepthClear);
      if (previousDepthTest) RenderSystem.enableDepthTest();
      else RenderSystem.disableDepthTest();
      RenderSystem.colorMask(colorMask.get(0) != 0, colorMask.get(1) != 0, colorMask.get(2) != 0, colorMask.get(3) != 0);
      RenderSystem.setShaderColor(previousColor[0], previousColor[1], previousColor[2], previousColor[3]);
      if (previousBlend) RenderSystem.enableBlend();
      else RenderSystem.disableBlend();
      modelView.popPose();
      RenderSystem.applyModelViewMatrix();
      RenderSystem.setProjectionMatrix(previousProjection, sorting);
    }
  }

  private static void renderNativeHand(Minecraft mc, Pending hand) {
    var access = (GameRendererAccessor) hand.game();
    if (!access.getRenderHand() || access.getPanoramicMode()) return;
    var projection = new Matrix4f().scale(1, 1, HandRenderer.DEPTH)
        .mul(hand.game().getProjectionMatrix(access.invokeGetFov(hand.camera(), hand.partialTick(), false)));
    hand.game().resetProjectionMatrix(projection);
    var pose = hand.pose();
    pose.last().pose().identity();
    pose.last().normal().identity();
    access.invokeBobHurt(pose, hand.partialTick());
    if (mc.options.bobView().get()) access.invokeBobView(pose, hand.partialTick());
    if (hands == null) hands = MultiBufferSource.immediate(new BufferBuilder(262144));
    try {
      hand.game().itemInHandRenderer.renderHandsWithItems(hand.partialTick(), pose, hands, mc.player,
          mc.getEntityRenderDispatcher().getPackedLightCoords(mc.player, hand.partialTick()));
    } finally {
      hands.endBatch();
    }
  }

  private static boolean bindForeground(int colorTexture, int width, int height) {
    if (framebuffer == 0) {
      framebuffer = GL30.glGenFramebuffers();
      depth = GL30.glGenRenderbuffers();
    }
    GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
    GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
        GL11.GL_TEXTURE_2D, colorTexture, 0);
    if (depthWidth != width || depthHeight != height) {
      int previousRenderbuffer = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
      GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, depth);
      GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL14.GL_DEPTH_COMPONENT24, width, height);
      GL30.glFramebufferRenderbuffer(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL30.GL_RENDERBUFFER, depth);
      GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, previousRenderbuffer);
      depthWidth = width;
      depthHeight = height;
    }
    GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0);
    return GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE;
  }

  private record Pending(PoseStack pose, float partialTick, Camera camera, GameRenderer game,
                         ClientLevel level, Matrix4f modelView) {}
}
