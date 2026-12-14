package cn.ssjjshield;

import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.nbt.GunItemDataAccessor;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.fml.common.Mod;

/** Maps the native scope attachment on each Energy Defender tier to its cosmetic display. */
@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal")
public final class ShieldScopes {
    public static final String NAMESPACE = "ssjj_shield";
    public static final List<String> GUNS = List.of("shield_cannon", "shield_cannon1", "shield_cannon2");
    public static final List<String> SKINS = List.of("gamer", "rock", "ship");

    private static final Map<ResourceLocation, String> ATTACHMENTS = SKINS.stream()
        .collect(Collectors.toUnmodifiableMap(skin -> id(skin + "_scope"), skin -> skin));
    private static final Set<String> SKIN_DISPLAYS = GUNS.stream()
        .flatMap(gun -> SKINS.stream().map(skin -> display(gun, skin).toString()))
        .collect(Collectors.toUnmodifiableSet());

    private ShieldScopes() {}

    public static ResourceLocation id(String path) {
        return new ResourceLocation(NAMESPACE, path);
    }

    public static ResourceLocation display(String gun, String skin) {
        return id(gun + "_" + skin + "_display");
    }

    public static void syncDisplay(CompoundTag tag, ResourceLocation gun, ResourceLocation attachment) {
        if (gun == null || !NAMESPACE.equals(gun.getNamespace()) || !GUNS.contains(gun.getPath())) return;
        String skin = attachment == null ? null : ATTACHMENTS.get(attachment);
        String key = GunItemDataAccessor.GUN_DISPLAY_ID_TAG;
        String current = tag.getString(key);
        if (skin == null) {
            if (SKIN_DISPLAYS.contains(current)) tag.remove(key);
            return;
        }
        String next = display(gun.getPath(), skin).toString();
        if (!next.equals(current)) tag.putString(key, next);
    }

    public static void sync(ItemStack stack) {
        if (stack.isEmpty()) return;
        var gun = IGun.getIGunOrNull(stack);
        if (gun != null && stack.getTag() != null) {
            syncDisplay(stack.getTag(), gun.getGunId(stack), gun.getAttachmentId(stack, AttachmentType.SCOPE));
        }
    }

    @SubscribeEvent
    public static void tickServer(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side != LogicalSide.SERVER) return;
        event.player.getInventory().items.forEach(ShieldScopes::sync);
        sync(event.player.getOffhandItem());
    }

    @Mod.EventBusSubscriber(modid = "eye_judgment_arsenal", value = Dist.CLIENT)
    public static final class Client {
        @SubscribeEvent
        public static void tickClient(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            var player = Minecraft.getInstance().player;
            if (player == null) return;
            player.getInventory().items.forEach(ShieldScopes::sync);
            sync(player.getOffhandItem());
        }
    }
}
