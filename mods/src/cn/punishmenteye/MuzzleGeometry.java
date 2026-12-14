package cn.punishmenteye;

import cn.ssjjcompat.client.FastEffectVertices;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Vector3f;

public final class MuzzleGeometry {
    // Compilation declarations. Only render is transplanted.
    public static final class Definition {
        public Pass[] passes;
        public MuzzleParticles.Emitter[] emitters;
    }

    public static final class Pass {
        public String texture, blend;
        public int layer;
        public WeaponVisuals.Part mesh;
        public int cols, rows;
        public float scrollU, scrollV;
    }

    public static float alpha(Pass pass, float age) { throw new UnsupportedOperationException(); }
    public static float[] tint(Pass pass, float age) { throw new UnsupportedOperationException(); }
    public static int frame(Pass pass, float age) { throw new UnsupportedOperationException(); }

    public static void render(Pass pass, PoseStack pose, VertexConsumer out, float age, int overlay) {
        float alpha = alpha(pass, age);
        float[] rgb = tint(pass, age);
        var mesh = pass.mesh;
        if (mesh.faces.length == 0) return;
        int frame = frame(pass, age);
        int column = frame % pass.cols;
        int row = frame / pass.cols;
        float seconds = Math.max(0, age) / 20f;
        float scrollU = seconds * pass.scrollU;
        float scrollV = seconds * pass.scrollV;
        int[] corners = {0, 2, 1, 1};
        Vector3f normal = new Vector3f();
        for (int[] face : mesh.faces) {
            for (int corner : corners) {
                int index = face[corner];
                float[] position = mesh.vertices[index], uv = mesh.uv[index], n = mesh.normals[index];
                normal.set(n[0], -n[1], n[2]).mul(pose.last().normal()).normalize();
                FastEffectVertices.vertex(out, pose.last().pose(), position[0] / 16, -position[1] / 16, position[2] / 16)
                    .color(rgb[0], rgb[1], rgb[2], alpha)
                    .uv((column + uv[0]) / pass.cols + scrollU, (row + uv[1]) / pass.rows - scrollV)
                    .overlayCoords(overlay).uv2(15728880).normal(normal.x, normal.y, normal.z).endVertex();
            }
        }
    }
}
