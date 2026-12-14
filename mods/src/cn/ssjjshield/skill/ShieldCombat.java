package cn.ssjjshield.skill;

import cn.fusionarsenal.CreativeTargets;
import com.tacz.guns.api.entity.ITargetEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Damage follows the current line from attacker to victim through valid, owned shields. */
@Mod.EventBusSubscriber(modid = "eye_judgment_arsenal")
public final class ShieldCombat {
    public static final float ORDINARY_BONUS = .30f;
    public static final float STOCK_BONUS = .50f;
    public static final float STOCK_REDUCTION = .40f;

    // Custom TaCZ targets can call hurt again with the same already-scaled source.
    private record Callback(Entity target, DamageSource source) {}
    private static final ThreadLocal<Callback> SCALED_CALLBACK = new ThreadLocal<>();

    private ShieldCombat() {}

    private static boolean valid(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator();
    }

    private static Entity sourceEntity(DamageSource source) {
        var entity = source.getEntity();
        if (entity == null) entity = source.getDirectEntity();
        for (int i = 0; i < 8 && entity instanceof Projectile projectile; i++) {
            var owner = projectile.getOwner();
            if (owner == null || owner == entity) break;
            entity = owner;
        }
        return entity;
    }

    private static Vec3 center(Entity entity) {
        return entity.getBoundingBox().getCenter();
    }

    private static double bonus(ServerPlayer owner, Vec3 endpoint) {
        double sum = 0;
        for (var shield : ShieldBarrierIndex.get(owner.serverLevel().getServer()).active(owner)) {
            if (shield.tier() == 2 && shield.crossesLine(center(owner), endpoint)) {
                sum += shield.enhanced() ? STOCK_BONUS : ORDINARY_BONUS;
            }
        }
        return sum;
    }

    private static double reduction(ServerPlayer owner, Vec3 endpoint) {
        double sum = 0;
        for (var shield : ShieldBarrierIndex.get(owner.serverLevel().getServer()).active(owner)) {
            if (shield.enhanced() && shield.crossesLine(endpoint, center(owner))) {
                sum += STOCK_REDUCTION;
            }
        }
        return sum;
    }

    /** Shared normal and creative-direct paths. Each shield can contribute at most once. */
    public static float scale(Entity target, DamageSource source, float amount) {
        if (target == null || source == null || target.level().isClientSide
            || !Float.isFinite(amount) || amount <= 0) return amount;

        var callback = SCALED_CALLBACK.get();
        if (callback != null && callback.source() == source && callback.target() == target) return amount;
        var attacker = sourceEntity(source);
        if (attacker == target) return amount;

        double outgoing = 1;
        if (attacker instanceof ServerPlayer owner && valid(owner) && owner.level() == target.level()) {
            outgoing += bonus(owner, center(target));
        }
        double incoming = 1;
        if (target instanceof ServerPlayer owner && valid(owner)) {
            Vec3 origin = attacker == null ? source.getSourcePosition()
                : attacker.level() == owner.level() ? center(attacker) : null;
            if (origin != null) incoming -= reduction(owner, origin);
        }
        return (float) Math.max(0, Math.min(Float.MAX_VALUE, amount * outgoing * incoming));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void hurt(LivingHurtEvent event) {
        float amount = event.getAmount();
        float scaled = scale(event.getEntity(), event.getSource(), amount);
        if (scaled != amount) event.setAmount(scaled);
    }

    /** Called exactly once at the beginning of CreativeDamage's direct settlement. */
    public static float scaleDirect(LivingEntity target, DamageSource source, float amount) {
        return scale(target, source, amount);
    }

    /** Preserve custom-target callbacks while scaling a hit that may bypass LivingHurtEvent. */
    public static void projectileTarget(ITargetEntity target, Entity projectile, EntityHitResult hit,
                                        DamageSource source, float amount) {
        Entity core = CreativeTargets.resolve(hit.getEntity());
        Entity victim = core == null ? hit.getEntity() : core;
        float scaled = scale(victim, source, amount);
        if (Float.compare(amount, scaled) == 0) {
            target.onProjectileHit(projectile, hit, source, amount);
            return;
        }
        var previous = SCALED_CALLBACK.get();
        SCALED_CALLBACK.set(new Callback(victim, source));
        try {
            target.onProjectileHit(projectile, hit, source, scaled);
        } finally {
            if (previous == null) SCALED_CALLBACK.remove();
            else SCALED_CALLBACK.set(previous);
        }
    }
}
