package cn.ssjjdark;

import cn.judgfire.CommandSelfKill;
import cn.ssjjparasite2.client.ParasiteDestructionDamage;
import com.tacz.guns.api.entity.ITargetEntity;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.util.AllowAttachmentTagMatcher;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.RegisterEvent;

/** Inventory-carried Absolute Wrath; every hit reads current HP and the actual legal equipment. */
@Mod.EventBusSubscriber(modid="eye_judgment_arsenal")
public final class DarkWrath {
    public static final ResourceLocation EFFECT_ID=new ResourceLocation("ssjj_dark","absolute_wrath");
    public static final ResourceLocation BLADE_ID=new ResourceLocation("ssjj_dark","crystal_blade");
    /** Registry tombstone for saved pre20 potion instances; never grants or represents this passive. */
    @Deprecated public static final MobEffect EFFECT=new WrathEffect();
    public static final Snapshot NONE=new Snapshot(0,0,0);
    private static final ThreadLocal<DamageSource> SCALED_CALLBACK = new ThreadLocal<>();
    private static final ThreadLocal<ProjectileCallback> PROJECTILE_CALLBACK = new ThreadLocal<>();
    public record Snapshot(int layers,double damageBonus,double damageReduction){
        public Snapshot {damageReduction=Double.isFinite(damageReduction)?Math.max(0,Math.min(1,damageReduction)):0;}
        public double damageMultiplier(){return 1+damageBonus;}
        public double incomingMultiplier(){return 1-damageReduction;}
    }
    private static final class WrathEffect extends MobEffect {
        WrathEffect(){super(MobEffectCategory.BENEFICIAL,0x6D24B1);}
        @Override public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientMobEffectExtensions> consumer){
            consumer.accept(new net.minecraftforge.client.extensions.common.IClientMobEffectExtensions(){
                @Override public boolean isVisibleInInventory(MobEffectInstance ignored){return false;}
                @Override public boolean isVisibleInGui(MobEffectInstance ignored){return false;}
            });
        }
    }
    @Mod.EventBusSubscriber(modid="eye_judgment_arsenal",bus=Mod.EventBusSubscriber.Bus.MOD)
    public static final class Resources {
        @SubscribeEvent public static void registerAbsoluteWrath(RegisterEvent event){
            event.register(Registries.MOB_EFFECT,helper->helper.register(EFFECT_ID,EFFECT));
        }
    }
    private DarkWrath(){}
    public static int tier(ItemStack stack){
        if(stack==null||stack.isEmpty())return 0;
        var gun=IGun.getIGunOrNull(stack);if(gun==null)return 0;
        var id=gun.getGunId(stack);return id==null?0:DarkWrathRules.tier(id.getNamespace(),id.getPath());
    }
    /** The attachment must belong to this exact eligible weapon and match both slot and allow-tag. */
    public static boolean enhanced(ItemStack stack){
        if(tier(stack)==0)return false;
        var gun=IGun.getIGunOrNull(stack);
        return gun!=null&&BLADE_ID.equals(gun.getAttachmentId(stack,AttachmentType.MUZZLE))
            &&gun.allowAttachmentType(stack,AttachmentType.MUZZLE)
            &&AllowAttachmentTagMatcher.match(gun.getGunId(stack),BLADE_ID);
    }
    public static Snapshot snapshot(ServerPlayer player){
        if(player==null||!player.isAlive()||player.isRemoved()||player.isSpectator())return NONE;
        if(DarkLiberation.ultimateActive(player))
            return new Snapshot(0,DarkCrystalConfig.number("ultimate_wrath_bonus"),0);
        int layers=DarkWrathRules.layers(player.getHealth(),player.getMaxHealth());
        if(layers==0)return NONE;
        double damage=0,reduction=0;
        // Only the ordinary36 item slots and offhand. Nested bags and external containers do not qualify.
        for(var stack:player.getInventory().items){
            int tier=tier(stack);if(tier==0)continue;
            boolean blade=enhanced(stack);
            damage=Math.max(damage,DarkWrathRules.damagePerLayer(tier,blade));
            reduction=Math.max(reduction,DarkWrathRules.reductionPerLayer(tier,blade));
        }
        for(var stack:player.getInventory().offhand){
            int tier=tier(stack);if(tier==0)continue;
            boolean blade=enhanced(stack);
            damage=Math.max(damage,DarkWrathRules.damagePerLayer(tier,blade));
            reduction=Math.max(reduction,DarkWrathRules.reductionPerLayer(tier,blade));
        }
        return damage>0||reduction>0?new Snapshot(layers,layers*damage,layers*reduction*DarkLiberation.wrathReductionMultiplier(player)):NONE;
    }
    private static ServerPlayer attacker(DamageSource source){
        if(source.getEntity() instanceof ServerPlayer player)return player;
        Entity entity=source.getDirectEntity();
        for(int depth=0;entity!=null&&depth<4;depth++){
            if(entity instanceof ServerPlayer player)return player;
            if(entity instanceof Projectile projectile){var owner=projectile.getOwner();if(owner==entity)break;entity=owner;}
            else break;
        }
        return null;
    }
    private static double outgoingMultiplier(DamageSource source) {
        if(source==null||source instanceof ParasiteDestructionDamage||source==SCALED_CALLBACK.get())return 1;
        return snapshot(attacker(source)).damageMultiplier();
    }
    static float scaleOutgoing(DamageSource source,float amount) {
        if(!(amount>0)||!Float.isFinite(amount))return amount;
        return (float)Math.min(Float.MAX_VALUE,amount*outgoingMultiplier(source));
    }

    public static final class ProjectileCallback {
        private final ProjectileCallback previous;
        private final Entity projectile;
        private final DamageSource source;
        private final DamageSource previousScaled;
        private boolean pending = true;
        private boolean scaled;

        private ProjectileCallback(Entity projectile, DamageSource source) {
            this.previous = PROJECTILE_CALLBACK.get();
            this.projectile = projectile;
            this.source = source;
            this.previousScaled = SCALED_CALLBACK.get();
        }
    }

    /** Preserve TaCZ's native callback expression for mixins targeting the computed damage. */
    public static ProjectileCallback beginProjectileCallback(DamageSource source, Entity projectile) {
        if (projectile.level().isClientSide) return null;
        var callback = new ProjectileCallback(projectile, source);
        PROJECTILE_CALLBACK.set(callback);
        return callback;
    }

    public static float projectileCallbackDamage(float amount, Entity projectile) {
        var callback = PROJECTILE_CALLBACK.get();
        if (callback == null || !callback.pending || callback.projectile != projectile) return amount;
        callback.pending = false;
        float scaled = scaleOutgoing(callback.source, amount);
        callback.scaled = Float.compare(scaled, amount) != 0;
        if (callback.scaled) SCALED_CALLBACK.set(callback.source);
        return scaled;
    }

    public static void endProjectileCallback(ProjectileCallback callback) {
        if (callback == null) return;
        if (callback.previous == null) PROJECTILE_CALLBACK.remove();
        else PROJECTILE_CALLBACK.set(callback.previous);
        if (callback.scaled) restoreScaledCallback(callback.previousScaled);
    }

    private static void restoreScaledCallback(DamageSource previous) {
        if (previous == null) SCALED_CALLBACK.remove();
        else SCALED_CALLBACK.set(previous);
    }

    /** TaCZ custom targets may consume the projectile hit without publishing LivingHurtEvent. */
    public static void projectileTarget(ITargetEntity target,Entity projectile,EntityHitResult hit,DamageSource source,float amount) {
        float scaled=projectile.level().isClientSide?amount:scaleOutgoing(source,amount);
        if(Float.compare(amount,scaled)==0){
            target.onProjectileHit(projectile,hit,source,amount);
            return;
        }
        var previous=SCALED_CALLBACK.get();
        SCALED_CALLBACK.set(source);
        try { target.onProjectileHit(projectile,hit,source,scaled); }
        finally { restoreScaledCallback(previous); }
    }
    /** Native hurts only: never amplify or defend a replay whose constituent losses were already settled. */
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void hurt(LivingHurtEvent event){
        float amount=event.getAmount();var source=event.getSource();
        if(event.isCanceled()||event.getEntity().level().isClientSide||!(amount>0)||!Float.isFinite(amount)
            ||source==null||source instanceof ParasiteDestructionDamage||CommandSelfKill.applies(event.getEntity(),source))return;
        double scaled=amount*outgoingMultiplier(source);
        if(event.getEntity() instanceof ServerPlayer target)
            scaled*=snapshot(target).incomingMultiplier();
        event.setAmount((float)Math.max(0,Math.min(Float.MAX_VALUE,scaled)));
    }
    /** Old callers remain binary-compatible; this only removes obsolete save data. */
    public static void refresh(ServerPlayer player){removeLegacy(player);}
    public static void removeLegacy(Player player){
        if(player!=null&&player.hasEffect(EFFECT))player.removeEffect(EFFECT);
    }
    @SubscribeEvent public static void playerTick(TickEvent.PlayerTickEvent event){
        // Both sides remove any migrated instance, including its particles. No duration or periodic buff refresh.
        if(event.phase==TickEvent.Phase.END)removeLegacy(event.player);
    }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event){removeLegacy(event.getEntity());}
    @SubscribeEvent public static void clone(PlayerEvent.Clone event){removeLegacy(event.getOriginal());removeLegacy(event.getEntity());}
}
