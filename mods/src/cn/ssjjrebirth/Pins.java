package cn.ssjjrebirth;

import cn.ssjjshield.skill.ShieldDeployment;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.event.common.GunMeleeEvent;
import com.tacz.guns.api.event.common.GunReloadEvent;
import com.tacz.guns.api.event.common.GunShootEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** One 20 s timer per victim, even when several spears land in a volley.
 * Immunity is checked on impact. Deploying a shield later cannot clean a pin. */
@Mod.EventBusSubscriber(modid=Rebirth.MOD)
public final class Pins {
    private static final int DURATION=400;
    private record Hold(ServerPlayer victim, Vec3 at, long until, ArrayList<ArenaTarget> spears) {}
    private final Map<UUID,Hold> victims=new HashMap<>();

    public static boolean active(LivingEntity entity) {
        if (entity==null || !Rebirth.inside(entity.level()) || Rebirth.pinned==null) return false;
        if (entity instanceof ServerPlayer p) return Raid.get(p.serverLevel()).pinned(p);
        return entity.hasEffect(Rebirth.pinned);
    }

    boolean contains(ServerPlayer p) { return victims.containsKey(p.getUUID()); }

    boolean hit(ServerPlayer p,Vec3 origin,int index) {
        if (p.isCreative() || p.isSpectator() || !p.isAlive() || ShieldDeployment.isProtected(p)) return false;
        long now=p.level().getGameTime();
        var h=victims.computeIfAbsent(p.getUUID(),id -> {
            p.stopRiding();
            p.stopUsingItem();
            p.setSprinting(false);
            p.addEffect(new MobEffectInstance(Rebirth.pinned,DURATION,0,false,false,false));
            return new Hold(p,p.position(),now+DURATION,new ArrayList<>());
        });
        // Expose a separate shaft on the attacker's side of the player. Tips
        // are fanned across the upper chest, with the next volley offset.
        float offset=(index%3-1)*.59f+(index<3?-.14f:.15f);
        Vec3 dir=AttackPattern.direction(h.at,origin).yRot(offset);
        double height=index<3?.43:.90;
        Vec3 at=h.at.add(dir.scale(index<3?.79:1.04)).add(0,height,0);
        float yaw=(float)Math.toDegrees(Math.atan2(-dir.x,dir.z));
        h.spears.add(ArenaTarget.add(p.serverLevel(),ArenaTarget.Kind.SPEAR,at,index,now,yaw));
        hold(h,now);
        return true;
    }

    boolean strike(ArenaTarget spear,ServerPlayer shooter) {
        if (!RebirthMap.room(3).contains(shooter.position())) return false;
        for (var h:victims.values()) if (h.victim!=shooter && h.spears.remove(spear)) {
            spear.discard();
            if (h.spears.isEmpty()) release(h.victim);
            else tell(h,h.victim.level().getGameTime());
            return true;
        }
        return false;
    }

    private void tell(Hold h,long now) {
        h.victim.displayClientMessage(Component.translatable("rebirth.pinned",h.spears.size(),(h.until-now+19)/20)
            .withStyle(ChatFormatting.RED),true);
    }

    private void hold(Hold h,long now) {
        var p=h.victim;
        if (p.isUsingItem()) p.stopUsingItem();
        if (!p.hasEffect(Rebirth.pinned))
            p.addEffect(new MobEffectInstance(Rebirth.pinned,(int)(h.until-now),0,false,false,false));
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance=0;
        if (p.position().distanceToSqr(h.at)>.0004)
            p.connection.teleport(h.at.x,h.at.y,h.at.z,p.getYRot(),p.getXRot());
        if ((h.until-now)%20==0) tell(h,now);
    }

    void tick(ServerLevel level) {
        if (victims.isEmpty()) return;
        long now=level.getGameTime();
        for (var h:java.util.List.copyOf(victims.values())) {
            ServerPlayer p=h.victim;
            h.spears.removeIf(ArenaTarget::isRemoved);
            if (p.isRemoved() || !p.isAlive() || p.isSpectator() || p.level()!=level || now>=h.until
                || h.spears.isEmpty()) release(p);
            else hold(h,now);
        }
    }

    void release(ServerPlayer player) {
        var h=victims.remove(player.getUUID());
        if (h!=null) {
            h.spears.forEach(ArenaTarget::discard);
            h.victim.displayClientMessage(Component.empty(),true);
        }
        player.removeEffect(Rebirth.pinned);
    }

    void clear() {
        for (var h:java.util.List.copyOf(victims.values())) release(h.victim);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void interact(PlayerInteractEvent e) {
        if (e.isCancelable() && active(e.getEntity())) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void use(LivingEntityUseItemEvent.Start e) {
        if (active(e.getEntity())) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void attack(AttackEntityEvent e) {
        if (active(e.getEntity())) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void trigger(GunShootEvent e) {
        if (e.isCancelable() && active(e.getShooter())) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void fire(GunFireEvent e) {
        if (e.isCancelable() && active(e.getShooter())) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void melee(GunMeleeEvent e) {
        if (e.isCancelable() && active(e.getShooter())) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void reload(GunReloadEvent e) {
        if (e.isCancelable() && active(e.getEntity())) e.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void death(LivingDeathEvent e) {
        if (e.getEntity() instanceof ServerPlayer p && Rebirth.inside(p.level())) Raid.get(p.serverLevel()).remove(p);
    }
}
