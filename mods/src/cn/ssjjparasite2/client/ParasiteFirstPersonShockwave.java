package cn.ssjjparasite2.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.IFunctionalRenderer;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** The root supplies a candidate transform, not a promise that a wave will be drawn. */
public final class ParasiteFirstPersonShockwave {
    private ParasiteFirstPersonShockwave() {}

    /** Wrap the existing root renderer. It still runs unchanged, including its ADS hiding. */
    public static Function<BedrockPart,IFunctionalRenderer> wrapRoot(Function<BedrockPart,IFunctionalRenderer> original,BedrockAnimatedModel model) {
        return node->{var renderer=original.apply(node);return (pose,consumer,context,light,overlay)->{
            deferRoot(model,pose,context);
            renderer.render(pose,consumer,context,light,overlay);
        };};
    }
    /** Native root pose already includes view, camera animation and root animation.
     * Walk only the descendants to the same muzzle joint as the original gun FX.
     * This also works when the normal scoped renderer hides the body children.
     */
    public static PoseStack muzzlePose(BedrockAnimatedModel model,EffectGeometry.Data data,PoseStack rootPose) {
        BedrockPart joint=model.getNode(data.bone),root=model.getRootNode();
        if(joint==null||root==null)return null;
        List<BedrockPart> path=new ArrayList<>();
        for(BedrockPart node=joint;node!=root;node=node.getParent()) {
            if(node==null||path.size()>=128)return null;
            path.add(node);
        }
        PoseStack result=new PoseStack();result.last().pose().set(rootPose.last().pose());result.last().normal().set(rootPose.last().normal());
        for(int i=path.size()-1;i>=0;i--)path.get(i).translateAndRotateAndScale(result);
        result.translate(data.muzzleLocal[0],data.muzzleLocal[1],data.muzzleLocal[2]);
        // Source effect's +Z axis follows this source model's animated +X barrel.
        result.mulPose(new org.joml.Quaternionf().rotationY((float)(Math.PI*.5)));
        return result;
    }
    public static List<EffectGeometry.Batch> sample(ParasiteShockwaveClient.Profile profile,float elapsed,int seed,float length,float radius,PoseStack muzzlePose) {
        Matrix3f inverse=new Matrix3f(muzzlePose.last().pose()).invert();
        Vector3f right=inverse.transform(new Vector3f(1,0,0)).normalize(),up=inverse.transform(new Vector3f(0,1,0)).normalize();
        return ParasiteShockwaveClient.sample(profile,elapsed,seed,length,right,up,true,radius);
    }

    static void deferRoot(BedrockAnimatedModel model, PoseStack pose, ItemDisplayContext context) {
        if (!context.firstPerson() || !ParasiteShockwaveClient.waiting() || !(model instanceof BedrockGunModel gun)) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.getCameraEntity() != mc.player || !mc.options.getCameraType().isFirstPerson()) return;
        var held = mc.player.getMainHandItem();
        if (!ParasiteCannon.active(held)) return;
        var key = ParasiteEffectProfiles.key(held);
        // TaCZ can retain a display stack while ammo updates replace the inventory stack.
        if (key == null || !key.equals(ParasiteEffectProfiles.key(gun.getCurrentGunItem()))) return;
        var data = ParasiteShockwaveClient.attachment(key);
        if (data == null) return;
        PoseStack muzzle = muzzlePose(model, data, pose);
        if (muzzle == null) return;
        var position = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(muzzle.last().pose()).getTranslation(new Vector3f());
        var projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        long frame = ParasiteShockwaveClient.frame();
        model.delegateRender((unused, vertices, display, light, overlay) -> {
            if (frame == ParasiteShockwaveClient.frame() && display.firstPerson())
                ParasiteShockwaveClient.submit(key, position, projection);
        });
    }

    /** Match the hand's projected XY. The hand pass compresses clip Z, so keep the actual
     * view distance and reconstruct a ray in the world projection instead of copying clip Z. */
    static Vector3f origin(Vector3f position, Matrix4f hand, Matrix4f inverseWorld) {
        Vector4f clip = hand.transform(new Vector4f(position, 1));
        if (clip.w <= 1e-5f || !clip.isFinite()) return null;
        Vector3f ray = inverseWorld.transformProject(new Vector3f(clip.x / clip.w, clip.y / clip.w, 0));
        if (!ray.isFinite() || ray.z >= -1e-6f) return null;
        return ray.mul(Math.max(.06f, -position.z) / -ray.z);
    }

    static PoseStack aim(Vector3f origin, Vector3f end) {
        var delta = new Vector3f(end).sub(origin);
        if (delta.lengthSquared() < 1e-8f || !delta.isFinite()) return null;
        var pose = new PoseStack();
        pose.translate(origin.x, origin.y, origin.z);
        pose.mulPose(new org.joml.Quaternionf().rotationTo(new Vector3f(0,0,1),delta.normalize()));
        return pose;
    }
}
