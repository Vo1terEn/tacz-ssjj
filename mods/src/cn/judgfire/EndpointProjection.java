package cn.judgfire;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import java.util.IdentityHashMap;
import java.util.Map;

/** The hand delegate owns the current animated muzzle. As in Parasite's cannon
 * pass, use only shot length and place the other end on this frame's reticle. */
public final class EndpointProjection {
  private EndpointProjection() {}
  private static final long MAX_FRAME_AGE=2_000_000_000L;
  private static final class Context {
    final long frame=worldFrame;
    float distance;
    Vector3f endpoint;
  }
  private static final Map<Matrix4f,Context> CONTEXTS=new IdentityHashMap<>();
  private static Matrix4f worldProjection;
  private static long worldFrame,worldCaptured;

  /** Matrix identities are the actual captured draw contexts, never item IDs. */
  public static void captureContext(Matrix4f pose,boolean firstPerson) {
    if(pose==null)return;
    if(CONTEXTS.size()>=128)CONTEXTS.clear();
    if(firstPerson)CONTEXTS.put(pose,new Context());
    else CONTEXTS.remove(pose);
  }
  static void bindRange(Matrix4f pose,JudgmentFlame.Shot shot) {
    Context context=CONTEXTS.get(pose);
    if(context!=null)context.distance=(float)shot.start().distanceTo(shot.end());
  }
  public static void finishContext(Matrix4f pose){JudgmentWorldBeam.finish(pose);CONTEXTS.remove(pose);}
  /** Keep the just-captured world frame when a held weapon changes this frame. */
  public static void clear(){CONTEXTS.clear();}

  /** target is camera-relative view space after the renderer's X/Z conversion,
   * before inverse(capturedPose). Third-person uses the world projection already. */
  public static void adjustViewEndpoint(Matrix4f pose,Vector3f target) {
    Context context=CONTEXTS.get(pose);
    long age=System.nanoTime()-worldCaptured;
    if(context==null||context.frame!=worldFrame||worldProjection==null
        ||age<0||age>MAX_FRAME_AGE)return;
    if(context.endpoint==null) {
      float distance=context.distance>0 ? context.distance : target.length();
      context.endpoint=reticle(distance,RenderSystem.getProjectionMatrix(),RenderSystem.getModelViewMatrix());
    }
    if(context.endpoint!=null)target.set(context.endpoint);
  }

  // Invert XY through the actual hand pass, including zoom offsets. Never
  // transfer world clip Z to the independently compressed Oculus projection.
  static Vector3f reticle(float distance,Matrix4f hand,Matrix4f view) {
    if(!Float.isFinite(distance)||distance<1e-5f)return null;
    Matrix4f projectionInverse=RenderPoseGuard.inverse(hand), viewInverse=RenderPoseGuard.inverse(view);
    if(projectionInverse==null||viewInverse==null)return null;
    Vector3f ray=projectionInverse.transformProject(new Vector3f());
    if(!ray.isFinite()||ray.z>=-1e-6f)return null;
    viewInverse.transformPosition(ray.normalize(distance));
    return ray.isFinite()?ray:null;
  }

  public static float forwardDot(Vector3f direction,Vector3f original,Matrix4f pose) {
    Context context=CONTEXTS.get(pose);
    // A fast turn can put the old forward vector behind the camera. It is
    // meaningful only in the world pass, where both endpoints are world fixed.
    return context!=null&&context.endpoint!=null?direction.lengthSquared():direction.dot(original);
  }

  @Mod.EventBusSubscriber(modid="eye_judgment_arsenal",value=Dist.CLIENT)
  public static final class WorldFrame {
    private WorldFrame() {}
    /** In patched GameRenderer this stage receives the exact world projection
     * immediately before renderItemInHand installs its independent projection. */
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void captureWorldProjection(RenderLevelStageEvent event) {
      // Photon replays the hand during finalizeLevelRendering, before AFTER_LEVEL.
      if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_LEVEL
          &&event.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES)return;
      if(cn.ssjjcompat.photon.HeldPhoton.dropShadowBody())return;
      Matrix4f projection=event.getProjectionMatrix();
      worldProjection=RenderPoseGuard.finite(projection)?new Matrix4f(projection):null;
      worldCaptured=System.nanoTime();worldFrame++;CONTEXTS.clear();
    }
  }
}
