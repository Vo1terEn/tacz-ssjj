package cn.ssjjrebirth;

import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.FireChargeItem;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityMobGriefingEvent;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.living.LivingDestroyBlockEvent;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** World protection is dimension-scoped. Never change the player's game mode or world gamerules. */
@Mod.EventBusSubscriber(modid=Rebirth.MOD)
public final class ArenaEvents {
    private ArenaEvents() {}

    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.level instanceof ServerLevel level && Rebirth.inside(level))
            Raid.get(level).tick(level);
    }

    @SubscribeEvent
    public static void exit(RegisterCommandsEvent event) {
        // A survival player can lose the pass. This command only returns its
        // caller to their original dimension, and cannot start or skip a fight.
        event.getDispatcher().register(Commands.literal("rebirth").then(Commands.literal("leave")
            .executes(ctx -> {
                var player=ctx.getSource().getPlayerOrException();
                if (!Rebirth.inside(player.level())) return 0;
                TransitPass.leave(player);
                return 1;
            })));
    }

    @SubscribeEvent
    public static void changed(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getFrom().equals(Rebirth.WORLD) && event.getEntity() instanceof ServerPlayer p) {
            var arena=p.serverLevel().getServer().getLevel(Rebirth.WORLD);
            if (arena!=null) Raid.get(arena).remove(p);
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && Rebirth.inside(p.level()))
            Raid.get(p.serverLevel()).remove(p);
    }

    private static boolean blocked(BlockEvent event) {
        return event.getLevel() instanceof Level level && Rebirth.inside(level);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void mine(BlockEvent.BreakEvent event) {
        if (blocked(event)) event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void place(BlockEvent.EntityPlaceEvent event) {
        // Forge also dispatches EntityMultiPlaceEvent to this parent listener.
        if (blocked(event)) event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void attackBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (Rebirth.inside(event.getLevel())) event.setCanceled(true);
    }

    private static boolean changesWorld(PlayerInteractEvent event) {
        var item=event.getItemStack().getItem();
        return item instanceof BlockItem || item instanceof BucketItem || item instanceof FireChargeItem
            || item instanceof FlintAndSteelItem || item instanceof EnderpearlItem || item == Items.CHORUS_FRUIT
            || item==Items.END_CRYSTAL;
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void click(PlayerInteractEvent.RightClickBlock event) {
        if (!Rebirth.inside(event.getLevel())) return;
        if (DifficultyMenu.console(event.getPos()) && event.getLevel().getBlockState(event.getPos()).is(Rebirth.trim)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
            if (event.getEntity() instanceof ServerPlayer p && event.getHand()==net.minecraft.world.InteractionHand.MAIN_HAND)
                DifficultyMenu.show(p);
            return;
        }
        event.setUseBlock(Event.Result.DENY);
        if (changesWorld(event)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void use(PlayerInteractEvent.RightClickItem event) {
        if (Rebirth.inside(event.getLevel()) && changesWorld(event)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.FAIL);
        }
    }

    @SubscribeEvent public static void bucket(FillBucketEvent event) {
        if (Rebirth.inside(event.getLevel())) event.setCanceled(true);
    }

    @SubscribeEvent public static void transform(BlockEvent.BlockToolModificationEvent event) {
        if (blocked(event)) event.setCanceled(true);
    }

    @SubscribeEvent public static void fluid(BlockEvent.FluidPlaceBlockEvent event) {
        if (blocked(event)) event.setNewState(event.getOriginalState());
    }

    @SubscribeEvent public static void piston(PistonEvent.Pre event) {
        if (blocked(event)) event.setCanceled(true);
    }

    @SubscribeEvent public static void grief(EntityMobGriefingEvent event) {
        if (Rebirth.inside(event.getEntity().level())) event.setResult(Event.Result.DENY);
    }

    @SubscribeEvent public static void smash(LivingDestroyBlockEvent event) {
        if (Rebirth.inside(event.getEntity().level())) event.setCanceled(true);
    }

    @SubscribeEvent public static void fall(EntityJoinLevelEvent event) {
        if (Rebirth.inside(event.getLevel()) && event.getEntity() instanceof FallingBlockEntity)
            event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void blast(ExplosionEvent.Detonate event) {
        if (Rebirth.inside(event.getLevel())) event.getAffectedBlocks().clear();
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void teleport(EntityTeleportEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && Rebirth.inside(p.level()) && event.isCancelable()
                && !RebirthMap.allowed(Raid.get(p.serverLevel()).phase(),event.getTarget())) event.setCanceled(true);
    }
}
