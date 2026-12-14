package cn.ssjjshield.client;

import cn.fusionarsenal.compat.TaCZClientCompat;
import cn.ssjjcompat.photon.HeldPhoton;
import cn.ssjjshield.ShieldScopes;
import cn.ssjjdimension.client.DimensionEffectRenderType;
import cn.ssjjzeus.client.ZeusMeshRenderer;
import com.google.gson.Gson;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.animation.screen.RefitTransform;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Installs the source triangles on the same animated joints used by each native TaCZ display. */
@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT)
public final class ShieldMeshRenderer {
    private static final Gson GSON = new Gson();
    private static final Map<BedrockAnimatedModel, Profile> bound = new WeakHashMap<>();
    private static volatile List<Profile> profiles = List.of();

    private record Profile(ResourceLocation gun, ResourceLocation display, String key, ResourceLocation texture,
                           ZeusMeshRenderer.Geometry mesh) {}

    private ShieldMeshRenderer() {}

    @Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Resources {
        @SubscribeEvent
        public static void register(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) ShieldMeshRenderer::read);
        }
    }

    public static void read(ResourceManager resources) {
        bound.clear();
        List<Profile> next = new ArrayList<>();
        for (String id : ShieldScopes.GUNS) {
            ResourceLocation gun = ShieldScopes.id(id);
            ResourceLocation source = ShieldScopes.id("source_mesh_" + id + ".json");
            try (var input = resources.open(source); var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
                var geometry = GSON.fromJson(reader, ZeusMeshRenderer.Geometry.class);
                ZeusMeshRenderer.validate(geometry);
                ResourceLocation texture = ShieldScopes.id("textures/gun/uv/" + id + ".png");
                if (resources.getResource(texture).isEmpty()) {
                    throw new IllegalArgumentException("Missing Shield Cannon texture " + texture);
                }
                next.add(new Profile(gun, ShieldScopes.id(id + "_display"), id, texture, geometry));
                for (String skin : ShieldScopes.SKINS) {
                    var skinTexture = ShieldScopes.id("textures/gun/uv/skin_" + skin + ".png");
                    if (resources.getResource(skinTexture).isPresent()) {
                        next.add(new Profile(gun, ShieldScopes.display(id, skin), id + "_" + skin, skinTexture, geometry));
                    }
                }
            } catch (Exception failure) {
                LogUtils.getLogger().error("Cannot load Shield Cannon source mesh " + gun, failure);
            }
        }
        profiles = List.copyOf(next);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (Profile profile : profiles) {
            TaCZClientCompat.forEachGunDisplay(profile.display(), profile.gun(), display -> {
                var model = display.getGunModel();
                if (model == null || bound.get(model) == profile) return;
                bound.put(model, profile);
                try {
                    attach(model, profile.mesh(), profile.texture());
                    ZeusMeshRenderer.lockRefitView(model);
                    ShieldNativeHands.install(model);
                    ShieldBodyEffects.bind(model, profile.key());
                } catch (RuntimeException failure) {
                    LogUtils.getLogger().error("Cannot attach Shield Cannon source mesh " + profile.display(), failure);
                }
            });
        }
    }

    /** The retained TaCZ item does not run its native draw again after a cosmetic display changes. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void initializeShieldFirstPerson(RenderHandEvent event) {
        // TaCZ 1.1.8 lacks isActive(). Retain both the open screen and the closing transition.
        var client = Minecraft.getInstance();
        if (event.getHand() != InteractionHand.MAIN_HAND
                || client.screen instanceof com.tacz.guns.client.gui.GunRefitScreen
                || RefitTransform.getOpeningProgress() > 0f) return;
        var player = client.player;
        var stack = TaCZClientCompat.currentRenderedItem();
        if (player == null || stack == null) return;
        var gun = IGun.getIGunOrNull(stack);
        var held = player.getMainHandItem();
        var heldGun = IGun.getIGunOrNull(held);
        if (gun == null || heldGun == null) return;
        var gunId = gun.getGunId(stack);
        if (!ShieldScopes.NAMESPACE.equals(gunId.getNamespace()) || !ShieldScopes.GUNS.contains(gunId.getPath())
            || !gunId.equals(heldGun.getGunId(held))) return;

        var display = TimelessAPI.getGunDisplay(stack).orElse(null);
        if (display == null || !bound.containsKey(display.getGunModel())) return;
        var renderer = IClientItemExtensions.of(stack.getItem()).getCustomRenderer();
        if (renderer instanceof AnimateGeoItemRenderer<?, ?> animated && animated.needReInit(stack)) {
            animated.tryInit(stack, player, event.getPartialTick());
        }
    }

    public static void attach(BedrockAnimatedModel model, ZeusMeshRenderer.Geometry geometry) {
        attach(model, geometry, null);
    }

    private static void attach(BedrockAnimatedModel model, ZeusMeshRenderer.Geometry geometry, ResourceLocation texture) {
        Map<String, List<ZeusMeshRenderer.Part>> groups = new LinkedHashMap<>();
        for (var part : geometry.parts) {
            if (model.getNode(part.bone) == null) {
                throw new IllegalArgumentException("Missing Shield Cannon joint " + part.bone);
            }
            groups.computeIfAbsent(part.bone, ignored -> new ArrayList<>()).add(part);
        }
        for (var entry : groups.entrySet()) {
            List<ZeusMeshRenderer.Part> parts = List.copyOf(entry.getValue());
            model.setFunctionalRenderer(entry.getKey(), node -> (pose, consumer, context, light, overlay) -> {
                for (var part : parts) ZeusMeshRenderer.emit(part, pose, consumer, light, overlay);
                // Preserve the solid geometry for shadows, but never draw the luminous overlay there.
                if (texture != null && !HeldPhoton.dropShadowBody()) drawSourceMaterial(model, pose, parts, texture, overlay);
                for (var child : node.children) child.render(pose, context, consumer, light, overlay);
            });
        }
    }

    private static void drawSourceMaterial(BedrockAnimatedModel model, PoseStack pose,
                                           List<ZeusMeshRenderer.Part> parts, ResourceLocation texture, int overlay) {
        // The original SSJJ/Diffuse uses the baked material without Minecraft's
        // directional and environmental light multiplication. Retain TaCZ's native depth
        // pass and submit the original texture on the very same animated joint.
        var captured = new PoseStack();
        captured.last().pose().set(pose.last().pose());
        captured.last().normal().set(pose.last().normal());
        model.delegateRender((ignored, consumer, context, light, unusedOverlay) -> {
            var type = DimensionEffectRenderType.of(texture, false);
            var buffers = HeldPhoton.bodyBuffers(Minecraft.getInstance().renderBuffers());
            var target = buffers.getBuffer(type);
            for (var part : parts) ZeusMeshRenderer.emit(part, captured, target, LightTexture.FULL_BRIGHT, overlay);
            buffers.endBatch(type);
        });
    }
}
