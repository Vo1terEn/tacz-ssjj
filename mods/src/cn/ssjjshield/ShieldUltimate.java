package cn.ssjjshield;

import cn.fusionarsenal.api.UltimateStoneRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;

/** The creative stone inherits the registered tier-two shield skill. */
@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ShieldUltimate {
    public static final ResourceLocation ID = ShieldScopes.id("ultimate_upgrade_stone");
    public static final ResourceLocation GUN = ShieldScopes.id("shield_cannon2");

    private ShieldUltimate() {}

    @SubscribeEvent
    public static void setup(FMLCommonSetupEvent event) {
        UltimateStoneRegistry.register(GUN, ID);
    }

    public static boolean installed(ItemStack stack) {
        return ShieldCharge.tier(stack) == 2 && UltimateStoneRegistry.installed(stack, ID);
    }
}
