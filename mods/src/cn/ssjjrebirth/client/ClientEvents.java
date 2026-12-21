package cn.ssjjrebirth.client;

import cn.ssjjcompat.photon.RebirthShader;
import cn.ssjjcompat.photon.HeldPhoton;
import cn.ssjjrebirth.Agent;
import cn.ssjjrebirth.Pins;
import cn.ssjjrebirth.Rebirth;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.RenderHighlightEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid=Rebirth.MOD,value=Dist.CLIENT)
public final class ClientEvents {
    private ClientEvents() {}

    @Mod.EventBusSubscriber(modid=Rebirth.MOD,value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent public static void menus(net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent event) {
            event.enqueueWork(() -> net.minecraft.client.gui.screens.MenuScreens.register(Rebirth.difficulty,DifficultyScreen::new));
        }

        @SubscribeEvent
        public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(Rebirth.agent,AgentRenderer::new);
            event.registerEntityRenderer(Rebirth.target,net.minecraft.client.renderer.entity.NoopRenderer::new);
            event.registerEntityRenderer(Rebirth.orbShot,net.minecraft.client.renderer.entity.NoopRenderer::new);
            event.registerEntityRenderer(Rebirth.guard,net.minecraft.client.renderer.entity.NoopRenderer::new);
        }

        @SubscribeEvent
        public static void dimension(net.minecraftforge.client.event.RegisterDimensionSpecialEffectsEvent event) {
            event.register(Rebirth.WORLD.location(),new net.minecraft.client.renderer.DimensionSpecialEffects(
                    Float.NaN,false,net.minecraft.client.renderer.DimensionSpecialEffects.SkyType.NONE,false,true) {
                @Override public net.minecraft.world.phys.Vec3 getBrightnessDependentFogColor(
                        net.minecraft.world.phys.Vec3 colour,float sun) {
                    return new net.minecraft.world.phys.Vec3(.061,.072,.093);
                }
                @Override public boolean isFoggyAt(int x,int z) { return false; }
            });
        }

        @SubscribeEvent
        public static void shaders(RegisterShadersEvent event) throws IOException {
            var shader=new RebirthShader(event.getResourceProvider(),Rebirth.id("rebirth_scene"),
                DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
            event.registerShader(shader,s -> {
                Scene.clear();
                AgentRenderer.clear();
                Hud.clear();
                Effects.clear();
                Scene.shader=s;
            });
            event.registerShader(new RebirthShader(event.getResourceProvider(),Rebirth.id("rebirth_effect"),
                DefaultVertexFormat.POSITION_COLOR_TEX),s -> Draw.shader=(RebirthShader)s);
        }
    }

    @SubscribeEvent public static void unload(net.minecraftforge.event.level.LevelEvent.Unload event) {
        if (event.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel world && Rebirth.inside(world)) {
            AgentRenderer.clear();
            Hud.clear();
            TrialEffects.clear();
        }
    }

    public static void burst(cn.ssjjrebirth.ArenaTarget e) { TrialEffects.burst(e); }

    @SubscribeEvent public static void textures(net.minecraftforge.event.TickEvent.RenderTickEvent event) {
        if (event.phase==net.minecraftforge.event.TickEvent.Phase.START) Scene.prefilter();
    }

    @SubscribeEvent public static void prepare(net.minecraftforge.event.TickEvent.ClientTickEvent event) {
        if (event.phase!=net.minecraftforge.event.TickEvent.Phase.END) return;
        var player=Minecraft.getInstance().player;
        if (Rebirth.entryEnabled() && player!=null && (player.getMainHandItem().is(Rebirth.pass) || player.getOffhandItem().is(Rebirth.pass)))
        {
            Scene.warm();
            Prefabs.load();
        }
    }

    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void input(net.minecraftforge.client.event.MovementInputUpdateEvent event) {
        if (!Pins.active(event.getEntity())) return;
        var input=event.getInput();
        input.leftImpulse=input.forwardImpulse=0;
        input.up=input.down=input.left=input.right=input.jumping=input.shiftKeyDown=false;
        event.getEntity().setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        event.getEntity().setSprinting(false);
    }

    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public static void keys(net.minecraftforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
        if (!Pins.active(Minecraft.getInstance().player)) return;
        event.setSwingHand(false);
        event.setCanceled(true);
    }

    @SubscribeEvent public static void highlight(RenderHighlightEvent.Block event) {
        if (Rebirth.inside(Minecraft.getInstance().level)) event.setCanceled(true);
    }

    @SubscribeEvent public static void boss(CustomizeGuiOverlayEvent.BossEventProgress event) {
        var level=Minecraft.getInstance().level;
        if (!Rebirth.inside(level)) return;
        if (!(event.getBossEvent().getName().getContents() instanceof
                net.minecraft.network.chat.contents.TranslatableContents text)) return;
        for (int i=1;i<=3;i++) if (text.getKey().equals("rebirth.form."+i)) {
            Agent agent=null;
            for (var e:level.entitiesForRendering()) if (e instanceof Agent a && a.phase()==i) { agent=a; break; }
            event.setCanceled(true);
            Hud.draw(event,i,agent);
            return;
        }
    }

    @SubscribeEvent public static void prompt(net.minecraftforge.client.event.RenderGuiEvent.Post event) {
        DifficultyScreen.prompt(event.getGuiGraphics());
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        var level=Minecraft.getInstance().level;
        if (!Rebirth.inside(level) || HeldPhoton.dropShadowBody()) return;
        var stage=RebirthShader.deferred()? RenderLevelStageEvent.Stage.AFTER_PARTICLES :
            RenderLevelStageEvent.Stage.AFTER_ENTITIES;
        if (event.getStage()==stage) Scene.draw(event);
        if (event.getStage()==RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            Effects.draw(event,level);
            DifficultyScreen.locate(event);
        }
    }
}
