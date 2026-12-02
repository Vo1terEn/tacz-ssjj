package cn.judgfire;

import cn.ssjjdark.DarkLiberationBypass;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/** Scope the defense bypass to the vanilla command's self-targeted damage. */
public final class CommandSelfKill {
  private static final ThreadLocal<ServerPlayer> TARGET = new ThreadLocal<>();

  private CommandSelfKill() {}

  public static void kill(Entity target, CommandSourceStack command) {
    if (!(target instanceof ServerPlayer player) || command.getEntity() != player || !command.hasPermission(2)) {
      target.kill();
      return;
    }
    ServerPlayer previous = TARGET.get();
    TARGET.set(player);
    try {
      DarkLiberationBypass.run(player, player::kill);
    } finally {
      if (previous == null) TARGET.remove();
      else TARGET.set(previous);
    }
  }

  public static boolean applies(LivingEntity target, DamageSource source) {
    return source != null && TARGET.get() == target && source == target.damageSources().genericKill();
  }
}
