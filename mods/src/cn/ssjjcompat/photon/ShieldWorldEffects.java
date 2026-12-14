package cn.ssjjcompat.photon;

import cn.ssjjdimension.client.DimensionEffectRenderType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import java.io.IOException;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;

/** World-space additive layers only. Keep the original depth, sampler, fog and continuous alpha. */
@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ShieldWorldEffects extends RenderType {
    private static final Map<RenderType, RenderType> TYPES = new IdentityHashMap<>();
    private static PhotonShader glow;

    @SubscribeEvent
    public static void register(RegisterShadersEvent event) throws IOException {
        TYPES.clear();
        glow = null;
        if (!PhotonShader.oculusLoaded()) return;
        var program = PhotonShader.stockVariant(event.getResourceProvider(),
            ResourceLocation.tryBuild("ssjj_shield", "shield_glow"), DefaultVertexFormat.NEW_ENTITY);
        if (program != null) {
            program.materialBlend(GL11.GL_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE, GL11.GL_ONE);
            event.registerShader(program, loaded -> glow = (PhotonShader) loaded);
        }
    }

    public static RenderType glow(ResourceLocation texture) {
        var original = DimensionEffectRenderType.of(texture);
        return glow != null && PhotonShader.active()
            ? TYPES.computeIfAbsent(original, ShieldWorldEffects::new) : original;
    }

    private ShieldWorldEffects(RenderType original) {
        super("ssjj_shield_glow", original.format(), original.mode(), original.bufferSize(),
            false, false, () -> {
                original.setupRenderState();
                if (glow != null && PhotonShader.target() != null) RenderSystem.setShader(() -> glow);
            }, original::clearRenderState);
    }
}
