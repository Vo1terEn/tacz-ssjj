package cn.ssjjshield;

import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.api.item.nbt.GunItemDataAccessor;
import net.minecraft.world.item.ItemStack;

public final class ShieldFireMode {
    private ShieldFireMode() {
    }

    public static FireMode normalize(FireMode mode, ItemStack stack) {
        if (mode == FireMode.AUTO) return mode;
        var tag = stack.getTag();
        if (tag == null) return mode;

        switch (tag.getString(GunItemDataAccessor.GUN_ID_TAG)) {
            case "ssjj_shield:shield_cannon", "ssjj_shield:shield_cannon1", "ssjj_shield:shield_cannon2" -> {
                tag.putString(GunItemDataAccessor.GUN_FIRE_MODE_TAG, FireMode.AUTO.name());
                return FireMode.AUTO;
            }
            default -> {
                return mode;
            }
        }
    }
}
