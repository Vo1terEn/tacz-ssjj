package cn.judgfire;

import cn.ssjjdark.DarkLiberationBypass;
import java.util.Collection;
import java.util.IdentityHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/** Limits the defense bypass to the targets resolved by the authorized vanilla command. */
public final class CommandSelfKill {
  private static final ThreadLocal<Scope> ACTIVE = new ThreadLocal<>();

  private CommandSelfKill() {}

  public static Scope open(CommandSourceStack command, Collection<? extends Entity> targets) {
    if (!command.hasPermission(2)) return null;
    Scope scope = new Scope(ACTIVE.get());
    try {
      for (Entity target : targets) {
        if (target instanceof ServerPlayer player)
          scope.protections.computeIfAbsent(player, DarkLiberationBypass::open);
      }
    } catch (RuntimeException | Error failure) {
      closeAfterFailure(failure, scope);
      throw failure;
    }
    ACTIVE.set(scope);
    return scope;
  }

  public static void close(Scope scope) {
    if (scope == null) return;
    Throwable failure = null;
    try {
      for (var protection : scope.protections.values()) {
        try {
          protection.close();
        } catch (RuntimeException | Error error) {
          if (failure == null) failure = error;
          else if (failure != error) failure.addSuppressed(error);
        }
      }
    } finally {
      if (scope.previous == null) ACTIVE.remove();
      else ACTIVE.set(scope.previous);
    }
    if (failure instanceof RuntimeException exception) throw exception;
    if (failure instanceof Error error) throw error;
  }

  public static void closeAfterFailure(Throwable failure, Scope scope) {
    try {
      close(scope);
    } catch (RuntimeException | Error cleanup) {
      if (failure != cleanup) failure.addSuppressed(cleanup);
    }
  }

  public static boolean applies(LivingEntity target, DamageSource source) {
    if (source == null || !(target instanceof ServerPlayer player)) return false;
    var scope = ACTIVE.get();
    return scope != null && scope.protections.containsKey(player) && source == player.damageSources().genericKill();
  }

  /** Existing callers of the old self-target helper keep their original permission boundary. */
  public static void kill(Entity target, CommandSourceStack command) {
    Scope scope = command.getEntity() == target && target instanceof ServerPlayer
        ? open(command, java.util.List.of(target)) : null;
    try {
      target.kill();
    } catch (RuntimeException | Error failure) {
      closeAfterFailure(failure, scope);
      throw failure;
    }
    close(scope);
  }

  public static final class Scope {
    private final Scope previous;
    private final IdentityHashMap<ServerPlayer, DarkLiberationBypass.Scope> protections = new IdentityHashMap<>();

    private Scope(Scope previous) {
      this.previous = previous;
    }
  }
}
