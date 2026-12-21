package cn.ssjjcompat.photon;

import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;

/** Use the existing world framebuffer adapter, including TAA jitter, for the arena. */
public final class RebirthShader extends PhotonShader {
    public RebirthShader(ResourceProvider provider, ResourceLocation id,VertexFormat layout) throws IOException {
        super(provider,id,layout);
    }
    public void effectBlend(boolean glow) {
        if (glow) materialBlend(770,1,0,1);
        else materialBlend(770,771,1,771);
    }

    public static boolean deferred() { return PhotonShader.active(); }
}
