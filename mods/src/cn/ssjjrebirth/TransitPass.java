package cn.ssjjrebirth;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.player.Player;

public final class TransitPass extends Item {
    private static final String HOME = "ssjjrpg_rebirth_origin";

    public TransitPass() {
        super(new Item.Properties().stacksTo(1).rarity(Rarity.RARE));
    }

    @Override public void appendHoverText(ItemStack item, Level world, List<Component> lines, TooltipFlag flags) {
        if (!Rebirth.entryEnabled()) {
            if (Rebirth.inside(world)) lines.add(Component.translatable("rebirth.pass.leave").withStyle(ChatFormatting.GRAY));
            return;
        }
        lines.add(Component.translatable("rebirth.pass.enter").withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable("rebirth.pass.leave").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("rebirth.pass.note").withStyle(ChatFormatting.DARK_GRAY));
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player user, InteractionHand hand) {
        ItemStack item=user.getItemInHand(hand);
        if (!Rebirth.entryEnabled() && !Rebirth.inside(level)) return InteractionResultHolder.pass(item);
        if (user instanceof ServerPlayer p) {
            if (!Rebirth.inside(level)) enter(p);
            else if (p.isShiftKeyDown()) leave(p);
            else p.displayClientMessage(Component.translatable("rebirth.pass.leave"),true);
            p.getCooldowns().addCooldown(this,15);
        }
        return InteractionResultHolder.sidedSuccess(item,level.isClientSide);
    }

    public static void enter(ServerPlayer p) {
        if (!Rebirth.entryEnabled() || Rebirth.inside(p.level())) return;
        var target=p.serverLevel().getServer().getLevel(Rebirth.WORLD);
        if (target==null) {
            p.sendSystemMessage(Component.translatable("rebirth.unavailable").withStyle(ChatFormatting.RED));
            return;
        }
        var session=Raid.get(target);
        session.prepare(target);
        int phase=session.phase();
        Vec3 to=RebirthMap.checkpoint(phase);
        var origin=new CompoundTag();
        origin.putString("world",p.level().dimension().location().toString());
        origin.putDouble("x",p.getX());
        origin.putDouble("y",p.getY());
        origin.putDouble("z",p.getZ());
        origin.putFloat("yaw",p.getYRot());
        origin.putFloat("pitch",p.getXRot());
        p.getPersistentData().put(HOME,origin);
        teleport(p,target,to,phase==3 ? -90 : 0,0);
        if (Rebirth.inside(p.level())) {
            p.sendSystemMessage(Component.translatable("rebirth.arrival",phase).withStyle(ChatFormatting.AQUA));
        }
    }

    public static void leave(ServerPlayer p) {
        if (!Rebirth.inside(p.level())) return;
        var server=p.serverLevel().getServer();
        var tag=p.getPersistentData().getCompound(HOME);
        var key=ResourceLocation.tryParse(tag.getString("world"));
        var level=key==null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION,key));
        Vec3 at=new Vec3(tag.getDouble("x"),tag.getDouble("y"),tag.getDouble("z"));
        if (level==null || Rebirth.inside(level) || !level.getWorldBorder().isWithinBounds(BlockPos.containing(at))
                || !level.isInWorldBounds(BlockPos.containing(at))) {
            level=server.overworld();
            at=Vec3.atBottomCenterOf(level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,level.getSharedSpawnPos()));
        }
        level.getChunkAt(BlockPos.containing(at));
        // Preserve the exact origin if clear. A block may have been placed there
        // by somebody else during the fight. Search nearby without editing terrain.
        if (!clear(p,level,at)) {
            Vec3 safe=null;
            for (BlockPos b : BlockPos.withinManhattan(BlockPos.containing(at),5,6,5)) {
                var candidate=Vec3.atBottomCenterOf(b);
                if (clear(p,level,candidate) && level.getBlockState(b.below()).isSolidRender(level,b.below())) {
                    safe=candidate;
                    break;
                }
            }
            if (safe==null) {
                level=server.overworld();
                safe=Vec3.atBottomCenterOf(level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,level.getSharedSpawnPos()));
            }
            at=safe;
        }
        teleport(p,level,at,tag.getFloat("yaw"),tag.getFloat("pitch"));
        if (!Rebirth.inside(p.level())) p.getPersistentData().remove(HOME);
    }

    private static boolean clear(ServerPlayer p,ServerLevel level,Vec3 pos) {
        return level.getWorldBorder().isWithinBounds(BlockPos.containing(pos)) &&
            level.noCollision(p,p.getBoundingBox().move(pos.subtract(p.position()))) &&
            level.getFluidState(BlockPos.containing(pos)).isEmpty();
    }

    private static void teleport(ServerPlayer p,ServerLevel to,Vec3 pos,float yaw,float pitch) {
        p.stopRiding();
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance=0;
        p.teleportTo(to,pos.x,pos.y,pos.z,yaw,pitch);
        p.fallDistance=0;
        p.setDeltaMovement(Vec3.ZERO);
        to.playSound(null,BlockPos.containing(pos),SoundEvents.ENDERMAN_TELEPORT,SoundSource.PLAYERS,.65f,1.35f);
    }
}
