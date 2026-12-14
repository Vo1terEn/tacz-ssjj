package cn.ssjjshield.client;

import cn.judgfire.BurstHudState;
import cn.ssjjshield.ShieldCharge;
import com.mojang.blaze3d.systems.RenderSystem;
import com.tacz.guns.config.client.RenderConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT)
public final class ShieldSkillHud {
    private static final int CARD_WIDTH = 210, CARD_HEIGHT = 90;
    private static final int BAR_WIDTH = 132, BAR_HEIGHT = 7, BAR_X = 76, BAR_Y = 63;
    private static final int STOCK_WIDTH = 19, STOCK_HEIGHT = 24;
    private static final ResourceLocation ACTIVE = texture("active");
    private static final ResourceLocation INACTIVE = texture("inactive");
    private static final ResourceLocation PROGRESS = texture("progress");
    private static final ResourceLocation STOCK = texture("stock");
    private static final ResourceLocation STOCK_ACTIVE = texture("stock_active");

    private ShieldSkillHud() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void render(RenderGuiEvent.Post event) {
        var game = Minecraft.getInstance();
        if (game.player == null || game.level == null || game.options.hideGui || game.screen != null
            || !RenderConfig.GUN_HUD_ENABLE.get() || !game.player.isAlive() || game.player.isSpectator()) return;
        var gun = game.player.getMainHandItem();
        int capacity = ShieldCharge.capacity(gun);
        if (capacity <= 0) return;
        int cost = ShieldCharge.hitsPerBeacon();
        int hits = Mth.clamp(ShieldCharge.progress(gun), 0, cost * capacity);
        int stock = hits / cost;
        int fill = stock == capacity ? BAR_WIDTH : Math.round(BAR_WIDTH * (hits % cost) / (float) cost);

        var gui = event.getGuiGraphics();
        var card = BurstHudState.layout(event.getWindow().getGuiScaledWidth(), event.getWindow().getGuiScaledHeight());
        gui.pose().pushPose();
        gui.pose().translate(card.x(), card.y(), 500);
        gui.pose().scale(card.scale(), card.scale(), 1);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        gui.blit(stock > 0 ? ACTIVE : INACTIVE, 0, 0, 0, 0, CARD_WIDTH, CARD_HEIGHT, CARD_WIDTH, CARD_HEIGHT);
        if (fill > 0) gui.blit(PROGRESS, BAR_X, BAR_Y, 0, 0, fill, BAR_HEIGHT, BAR_WIDTH, BAR_HEIGHT);
        for (int slot = 0; slot < capacity; slot++) {
            int x = BAR_X + slot * (STOCK_WIDTH + 3);
            gui.blit(slot < stock ? STOCK_ACTIVE : STOCK, x, 15, 0, 0, STOCK_WIDTH, STOCK_HEIGHT,
                STOCK_WIDTH, STOCK_HEIGHT);
        }
        gui.pose().popPose();
    }

    private static ResourceLocation texture(String path) {
        return new ResourceLocation("ssjj_shield", "textures/skill/hud/" + path + ".png");
    }
}
