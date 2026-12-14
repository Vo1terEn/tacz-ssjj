package cn.ssjjshield.client;

import cn.ssjjshield.ShieldCharge;
import com.tacz.guns.api.TimelessAPI;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT)
public final class ShieldSkillAnimation {
    private static final String CLIP = "shield_beacon_launch";
    private static ClientLevel level;
    private static int slot;
    private static int tier;
    private static int attempts;

    private ShieldSkillAnimation() {}

    /** Called on the client game thread after the server spawns the beacon. */
    public static void launched(int inventorySlot, int weaponTier) {
        level = Minecraft.getInstance().level;
        slot = inventorySlot;
        tier = weaponTier;
        attempts = 8;
        play();
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && attempts > 0) play();
    }

    private static void play() {
        var game = Minecraft.getInstance();
        var player = game.player;
        if (level == null || game.level != level || player == null || game.screen != null
            || !player.isAlive() || player.isSpectator() || player.getInventory().selected != slot
            || ShieldCharge.tier(player.getMainHandItem()) != tier) {
            attempts = 0;
        } else {
            attempts--;
            TimelessAPI.getGunDisplay(player.getMainHandItem()).ifPresent(display -> {
                var machine = display.getAnimationStateMachine();
                if (machine != null && machine.isInitialized() && machine.getContext() != null
                    && machine.getContext().hasAnimationPrototype(CLIP)) {
                    machine.trigger(CLIP);
                    attempts = 0;
                }
            });
        }
        if (attempts == 0) level = null;
    }
}
