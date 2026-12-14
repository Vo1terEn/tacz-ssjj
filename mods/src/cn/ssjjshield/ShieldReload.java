package cn.ssjjshield;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.world.item.ItemStack;

/** A full Energy Defender magazine cannot start a reload in any game mode. */
public final class ShieldReload {
    private ShieldReload() {}

    public static boolean fullMagazine(ItemStack stack) {
        if (stack == null || stack.isEmpty() || ShieldCharge.tier(stack) < 0) return false;
        var gun = IGun.getIGunOrNull(stack);
        var index = TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).orElse(null);
        return index != null && gun.getCurrentAmmoCount(stack)
            >= AttachmentDataUtils.getAmmoCountWithAttachment(stack, index.getGunData());
    }
}
