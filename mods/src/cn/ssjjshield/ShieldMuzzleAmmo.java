package cn.ssjjshield;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Magazine restoration and virtual reserve for the Shield Cannon's dedicated muzzle. */
public final class ShieldMuzzleAmmo {
    public static final ResourceLocation ID = ResourceLocation.tryBuild("ssjj_shield", "shield_muzzle");
    public static final int RESERVE = 9999;

    private ShieldMuzzleAmmo() {}

    public static boolean installed(ItemStack stack) {
        if (stack == null || stack.isEmpty() || ShieldCharge.tier(stack) < 0) return false;
        var gun = IGun.getIGunOrNull(stack);
        return gun != null && gun.allowAttachmentType(stack, AttachmentType.MUZZLE)
            && ID.equals(gun.getAttachmentId(stack, AttachmentType.MUZZLE));
    }

    /** A valid contact restores one round to the same gun that fired it. */
    public static void refill(ItemStack stack) {
        if (!installed(stack)) return;
        var gun = IGun.getIGunOrNull(stack);
        var index = TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).orElse(null);
        if (index == null) return;
        int capacity = AttachmentDataUtils.getAmmoCountWithAttachment(stack, index.getGunData());
        int current = gun.getCurrentAmmoCount(stack);
        if (current < capacity) gun.setCurrentAmmoCount(stack, current + 1);
    }
}
