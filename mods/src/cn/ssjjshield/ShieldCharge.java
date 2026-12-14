package cn.ssjjshield;

import cn.fusionarsenal.CreativeDamage;
import cn.judgfire.BurstStun;
import cn.ssjjshield.skill.ShieldDeployment;
import com.tacz.guns.api.entity.ITargetEntity;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.util.TacHitResult;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Damage progression belongs to each round, and beacon charges belong to the gun that fired it. */
@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal")
public final class ShieldCharge {
    private static final int HITS_PER_BEACON = 10;
    private static final int MAX_PENETRATIONS = 5;
    private static final String CHARGE = "ssjj_shield_beacon_progress";
    private static final ResourceLocation AMMO = ResourceLocation.tryBuild("ssjj_shield", "shield_energy_cell");
    // All accesses run on the logical server thread. Dead rounds release their state automatically.
    private static final Map<EntityKineticBullet, Shot> SHOTS = new WeakHashMap<>();

    private static final class Shot {
        final Map<UUID, Integer> crossed = new HashMap<>();
        final Set<UUID> charged = new HashSet<>();
        ItemStack gun = ItemStack.EMPTY;
        Entity hit;
        boolean trackDirectDamage;
        float healthBefore;
        float absorptionBefore;
    }

    private ShieldCharge() {}

    private static int tier(ResourceLocation id) {
        if (id == null || !AMMO.getNamespace().equals(id.getNamespace())) return -1;
        return switch (id.getPath()) {
            case "shield_cannon" -> 0;
            case "shield_cannon1" -> 1;
            case "shield_cannon2" -> 2;
            default -> -1;
        };
    }

    public static int tier(ItemStack stack) {
        var gun = IGun.getIGunOrNull(stack);
        return gun == null ? -1 : tier(gun.getGunId(stack));
    }

    public static int capacity(ItemStack stack) {
        return switch (tier(stack)) {
            case 1 -> 1;
            case 2 -> 3;
            default -> 0;
        };
    }

    public static int hitsPerBeacon() { return HITS_PER_BEACON; }

    public static int progress(ItemStack stack) {
        int maximum = HITS_PER_BEACON * capacity(stack);
        if (ShieldUltimate.installed(stack)) return maximum;
        var tag = stack.getTag();
        return tag == null ? 0 : Mth.clamp(tag.getInt(CHARGE), 0, maximum);
    }

    private static boolean eligible(EntityKineticBullet bullet) {
        return !bullet.level().isClientSide && AMMO.equals(bullet.getAmmoId()) && tier(bullet.getGunId()) >= 0;
    }

    private static Entity core(Entity target) {
        return target instanceof PartEntity<?> part ? part.getParent() : target;
    }

    public static void bind(Projectile projectile, ItemStack stack) {
        if (projectile instanceof EntityKineticBullet bullet && eligible(bullet)
            && bullet.getOwner() instanceof ServerPlayer && tier(stack) == tier(bullet.getGunId())) {
            SHOTS.computeIfAbsent(bullet, unused -> new Shot()).gun = stack;
        }
    }

    public static boolean alreadyCrossed(Projectile projectile, Entity target) {
        if (!(projectile instanceof EntityKineticBullet bullet) || !eligible(bullet)) return false;
        Shot shot = SHOTS.get(bullet);
        return shot != null && shot.crossed.containsKey(core(target).getUUID());
    }

    public static void beginImpact(EntityKineticBullet bullet, TacHitResult hit) {
        if (!eligible(bullet)) return;
        Shot shot = SHOTS.computeIfAbsent(bullet, unused -> new Shot());
        shot.hit = core(hit.getEntity());
        shot.trackDirectDamage = shot.hit instanceof LivingEntity && CreativeDamage.bulletEligible(bullet);
        if (shot.trackDirectDamage && shot.hit instanceof LivingEntity living) {
            shot.healthBefore = living.getHealth();
            shot.absorptionBefore = living.getAbsorptionAmount();
        }
    }

    public static void endImpact(EntityKineticBullet bullet) {
        if (!eligible(bullet)) return;
        Shot shot = SHOTS.get(bullet);
        if (shot == null) return;
        // The creative stone can settle damage directly without posting LivingDamageEvent.
        if (shot.trackDirectDamage && shot.hit instanceof LivingEntity living && shot.crossed.containsKey(living.getUUID())
            && (living.getHealth() < shot.healthBefore || living.getAbsorptionAmount() < shot.absorptionBefore)) {
            addHit(bullet, shot, living);
        }
        shot.hit = null;
        shot.trackDirectDamage = false;
    }

    public static float scaleImpact(float damage, EntityKineticBullet bullet) {
        if (!eligible(bullet)) return damage;
        Shot shot = SHOTS.get(bullet);
        if (shot == null) return damage;
        Entity target = shot.hit;
        if (!(target instanceof LivingEntity) && !(target instanceof ITargetEntity)) return damage;
        int crossed = shot.crossed.computeIfAbsent(target.getUUID(), unused -> shot.crossed.size());
        if (target instanceof ITargetEntity && damage > 0) addHit(bullet, shot, target);
        return damage * (1f + Math.min(crossed, MAX_PENETRATIONS) / (float) MAX_PENETRATIONS);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDamage(LivingDamageEvent event) {
        if (event.getAmount() <= 0 || !(event.getSource().getDirectEntity() instanceof EntityKineticBullet bullet)
            || !eligible(bullet)) return;
        Shot shot = SHOTS.get(bullet);
        if (shot != null && shot.crossed.containsKey(event.getEntity().getUUID())) addHit(bullet, shot, event.getEntity());
    }

    private static void addHit(EntityKineticBullet bullet, Shot shot, Entity target) {
        if (!(bullet.getOwner() instanceof ServerPlayer player) || player == target || player.isAlliedTo(target)) return;
        ItemStack stack = shot.gun;
        if (!shot.charged.add(target.getUUID())) return;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (inventory.getItem(slot) == stack) {
                ShieldMuzzleAmmo.refill(stack);
                int current = progress(stack);
                if (current < capacity(stack) * HITS_PER_BEACON) {
                    stack.getOrCreateTag().putInt(CHARGE, current + 1);
                }
                inventory.setChanged();
                return;
            }
        }
    }

    public static boolean tryFire(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator()) return false;
        if (BurstStun.stunned(player) && !ShieldDeployment.isProtected(player)) return false;
        var stack = player.getMainHandItem();
        int current = progress(stack);
        if (current < HITS_PER_BEACON || !ShieldDeployment.launch(player, tier(stack))) return false;
        if (!ShieldUltimate.installed(stack)) {
            stack.getOrCreateTag().putInt(CHARGE, current - HITS_PER_BEACON);
            player.getInventory().setChanged();
        }
        return true;
    }
}
