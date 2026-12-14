package cn.ssjjshield;

import cn.ssjjshield.client.ShieldSkillAnimation;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ShieldSkillNetwork {
    private static final String PROTOCOL = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        ResourceLocation.tryBuild("ssjj_shield", "beacon_skill"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private record Trigger(int slot) {}
    private record Launched(int slot, int tier) {}

    private ShieldSkillNetwork() {}

    @SubscribeEvent
    public static void setup(FMLCommonSetupEvent event) {
        CHANNEL.registerMessage(0, Trigger.class, (trigger, buffer) -> buffer.writeVarInt(trigger.slot()),
            buffer -> new Trigger(buffer.readVarInt()), (trigger, supplier) -> {
                var context = supplier.get();
                context.enqueueWork(() -> {
                    var player = context.getSender();
                    if (player == null || player.getInventory().selected != trigger.slot()) return;
                    int tier = ShieldCharge.tier(player.getMainHandItem());
                    if (ShieldCharge.tryFire(player)) {
                        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Launched(trigger.slot(), tier));
                    }
                });
                context.setPacketHandled(true);
            }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(1, Launched.class, (launched, buffer) -> {
            buffer.writeVarInt(launched.slot());
            buffer.writeVarInt(launched.tier());
        }, buffer -> new Launched(buffer.readVarInt(), buffer.readVarInt()), (launched, supplier) -> {
            var context = supplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ShieldSkillAnimation.launched(launched.slot(), launched.tier())));
            context.setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void fire(int selectedSlot) { CHANNEL.sendToServer(new Trigger(selectedSlot)); }
}
