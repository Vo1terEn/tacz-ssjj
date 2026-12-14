package cn.ssjjshield.skill;

import cn.judgfire.BurstStun;
import cn.ssjjshield.ShieldScopes;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;
import net.minecraftforge.registries.RegistryObject;

public final class ShieldDeployment {
    public static final String MOD = "eye_judgment_arsenal";
    private static final ResourceLocation BEACON_ID = new ResourceLocation("ssjj_shield", "shield_beacon");
    private static final ResourceLocation BARRIER_ID = new ResourceLocation("ssjj_shield", "shield_barrier");
    private static final ResourceLocation BEACON_TIER_ONE_ID = new ResourceLocation("ssjj_shield", "beacon_tier_one");
    private static final ResourceLocation BEACON_TIER_TWO_ID = new ResourceLocation("ssjj_shield", "beacon_tier_two");
    public static final RegistryObject<EntityType<ShieldBeacon>> BEACON =
        RegistryObject.create(BEACON_ID, ForgeRegistries.ENTITY_TYPES);
    public static final RegistryObject<EntityType<ShieldBarrier>> BARRIER =
        RegistryObject.create(BARRIER_ID, ForgeRegistries.ENTITY_TYPES);
    private static final RegistryObject<SoundEvent> BEACON_TIER_ONE =
        RegistryObject.create(BEACON_TIER_ONE_ID, ForgeRegistries.SOUND_EVENTS);
    private static final RegistryObject<SoundEvent> BEACON_TIER_TWO =
        RegistryObject.create(BEACON_TIER_TWO_ID, ForgeRegistries.SOUND_EVENTS);

    private ShieldDeployment() {}

    @Mod.EventBusSubscriber(modid = MOD, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Registration {
        @SubscribeEvent
        public static void register(RegisterEvent event) {
            event.register(Registries.ENTITY_TYPE, helper -> {
                helper.register(BEACON_ID, EntityType.Builder.<ShieldBeacon>of(ShieldBeacon::new, MobCategory.MISC)
                    .sized(.28f, .28f).clientTrackingRange(8).updateInterval(1).build(BEACON_ID.toString()));
                helper.register(BARRIER_ID, EntityType.Builder.<ShieldBarrier>of(ShieldBarrier::new, MobCategory.MISC)
                    .sized(.2f, ShieldBarrier.HEIGHT).clientTrackingRange(8).updateInterval(20).build(BARRIER_ID.toString()));
            });
            event.register(Registries.SOUND_EVENT, helper -> {
                helper.register(BEACON_TIER_ONE_ID, SoundEvent.createVariableRangeEvent(BEACON_TIER_ONE_ID));
                helper.register(BEACON_TIER_TWO_ID, SoundEvent.createVariableRangeEvent(BEACON_TIER_TWO_ID));
            });
        }
    }

    public static boolean launch(ServerPlayer owner, int tier) {
        if ((tier != 1 && tier != 2) || !owner.isAlive() || owner.isSpectator() || !ShieldBeacon.launch(owner, tier)) {
            return false;
        }
        var sound = (tier == 2 ? BEACON_TIER_TWO : BEACON_TIER_ONE).get();
        owner.serverLevel().playSound(null, owner.getX(), owner.getY(), owner.getZ(), sound, SoundSource.PLAYERS, 1, 1);
        return true;
    }

    static String activeSkin(ServerPlayer player) {
        var stack = player.getMainHandItem();
        var gun = IGun.getIGunOrNull(stack);
        if (gun != null) {
            var scope = gun.getAttachmentId(stack, AttachmentType.SCOPE);
            for (String skin : ShieldScopes.SKINS) {
                if (ShieldScopes.id(skin + "_scope").equals(scope)) return skin;
            }
        }
        return "base";
    }

    /** Single spatial test for all control paths, including the existing SSJJ stun state. */
    public static boolean isProtected(LivingEntity entity) {
        return entity instanceof ServerPlayer owner && owner.isAlive() && !owner.isSpectator()
            && ShieldBarrierIndex.get(owner.serverLevel().getServer()).covers(owner);
    }

    public static void clearLegacyStun(LivingEntity entity) {
        entity.removeEffect(BurstStun.STUN.get());
    }

    public static void applyForcedMotion(Entity entity, Vec3 velocity) {
        if (!(entity instanceof LivingEntity living) || !isProtected(living)) entity.setDeltaMovement(velocity);
    }

    public static void applyForcedPush(Entity entity, double x, double y, double z) {
        if (!(entity instanceof LivingEntity living) || !isProtected(living)) entity.push(x, y, z);
    }

    public static boolean canRemainRooted(LivingEntity entity) {
        return entity.isAlive() && !isProtected(entity);
    }

    public static Object recordExplosionMotion(Map<Object, Object> motions, Object target, Object velocity) {
        return target instanceof LivingEntity living && isProtected(living) ? null : motions.put(target, velocity);
    }

    @Mod.EventBusSubscriber(modid = MOD)
    public static final class ControlEvents {
        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void knockback(LivingKnockBackEvent event) {
            if (isProtected(event.getEntity())) event.setCanceled(true);
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void applyEffect(MobEffectEvent.Applicable event) {
            var effect = event.getEffectInstance().getEffect();
            if ((effect == MobEffects.LEVITATION || effect == BurstStun.STUN.get())
                && isProtected(event.getEntity())) event.setResult(Event.Result.DENY);
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void removeLevitation(TickEvent.PlayerTickEvent event) {
            if (event.phase == TickEvent.Phase.START && event.player.hasEffect(MobEffects.LEVITATION)
                && isProtected(event.player)) event.player.removeEffect(MobEffects.LEVITATION);
        }
    }
}
