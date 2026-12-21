package cn.ssjjrebirth;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** The surviving blue screen is flush with the start room's boundary.
 * Both sides use the same position for interaction and range checks. */
public final class DifficultyMenu extends AbstractContainerMenu {
    public static final Vec3 SCREEN=new Vec3(-70.46,64.94,-108.53);
    public static final BlockPos CONSOLE=BlockPos.containing(SCREEN);
    private final DataSlot choice=DataSlot.standalone();
    private final DataSlot locked=DataSlot.standalone();
    private final ServerPlayer owner;

    public DifficultyMenu(int containerId,Inventory inventory) {
        super(Rebirth.difficulty,containerId);
        owner=inventory.player instanceof ServerPlayer p?p:null;
        addDataSlot(choice);
        addDataSlot(locked);
        update();
    }

    public static boolean console(BlockPos at) {
        return at.equals(CONSOLE) || at.equals(CONSOLE.above());
    }

    public static void show(ServerPlayer p) {
        if (canUse(p)) p.openMenu(new SimpleMenuProvider(
            (id,inv,player)->new DifficultyMenu(id,inv),Component.translatable("rebirth.difficulty.title")));
    }

    private static boolean canUse(Player p) {
        return p.isAlive() && !p.isSpectator() && Rebirth.inside(p.level())
            && p.getEyePosition().distanceToSqr(SCREEN)<=36
            && p.level().getBlockState(CONSOLE).is(Rebirth.trim);
    }

    private void update() {
        if (owner==null || !Rebirth.inside(owner.level())) return;
        var raid=Raid.get(owner.serverLevel());
        // Send a small ordinal. The source IDs exceed a signed menu short.
        choice.set(raid.difficulty().ordinal());
        locked.set(raid.canSelectDifficulty()?0:1);
    }

    public int selected() { return choice.get(); }
    public boolean locked() { return locked.get()!=0; }

    @Override public void broadcastChanges() {
        update();
        super.broadcastChanges();
    }
    @Override public boolean stillValid(Player p) { return canUse(p); }
    @Override public ItemStack quickMoveStack(Player p,int slot) { return ItemStack.EMPTY; }

    @Override public boolean clickMenuButton(Player player,int id) {
        if (player!=owner || owner==null || owner.containerMenu!=this || !canUse(owner)) return false;
        var options=ArenaDifficulty.values();
        if (id<0 || id>=options.length) return false;
        var option=options[id];
        var raid=Raid.get(owner.serverLevel());
        if (!raid.select(option)) {
            broadcastChanges();
            return false;
        }
        for (var p:owner.serverLevel().players())
            p.displayClientMessage(Component.translatable("rebirth.difficulty.changed",option.label())
                .withStyle(ChatFormatting.AQUA),true);
        owner.closeContainer();
        return true;
    }
}
