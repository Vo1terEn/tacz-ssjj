package cn.ssjjshield.client;

import cn.ssjjshield.ShieldCharge;
import cn.ssjjshield.ShieldSkillNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT)
public final class ShieldSkillInput {
    private ShieldSkillInput() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mouse(InputEvent.MouseButton.Pre event) {
        var client = Minecraft.getInstance();
        if (event.getAction() == GLFW.GLFW_PRESS && available(client)
            && client.options.keyUse.matchesMouse(event.getButton())) fire(client);
    }

    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        var client = Minecraft.getInstance();
        if (event.getAction() == GLFW.GLFW_PRESS && available(client)
            && client.options.keyUse.matches(event.getKey(), event.getScanCode())) fire(client);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void use(InputEvent.InteractionKeyMappingTriggered event) {
        if (event.isUseItem() && event.getHand() == InteractionHand.MAIN_HAND && available(Minecraft.getInstance())) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    private static boolean available(Minecraft client) {
        return client.screen == null && client.player != null && client.getConnection() != null
            && client.player.isAlive() && !client.player.isSpectator() && ShieldCharge.tier(client.player.getMainHandItem()) > 0;
    }

    private static void fire(Minecraft client) { ShieldSkillNetwork.fire(client.player.getInventory().selected); }
}
