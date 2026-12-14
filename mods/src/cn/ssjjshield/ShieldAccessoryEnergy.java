package cn.ssjjshield;

import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** The shared energy pipeline already filters on the main hand. Never persist bonuses to NBT. */
public final class ShieldAccessoryEnergy {
    private static final ResourceLocation STOCK = ShieldScopes.id("shield_stock");
    private static final int PER_ATTACHMENT = 300;

    private ShieldAccessoryEnergy() {}

    public static double bonus(ItemStack stack) {
        if (stack == null || stack.isEmpty() || ShieldCharge.tier(stack) < 0) return 0;
        var gun = IGun.getIGunOrNull(stack);
        int count = 0;
        if (gun.allowAttachmentType(stack, AttachmentType.STOCK)
                && STOCK.equals(gun.getAttachmentId(stack, AttachmentType.STOCK))) count++;
        if (gun.allowAttachmentType(stack, AttachmentType.MUZZLE)
                && ShieldMuzzleAmmo.ID.equals(gun.getAttachmentId(stack, AttachmentType.MUZZLE))) count++;
        return count * PER_ATTACHMENT;
    }
}
