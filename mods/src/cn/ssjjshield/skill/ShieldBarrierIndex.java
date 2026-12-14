package cn.ssjjshield.skill;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/** The overworld keeps the ordered slots even when a barrier's chunk or dimension is unloaded. */
public final class ShieldBarrierIndex extends SavedData {
    private static final int LIMIT = 2;
    private final Map<UUID, ArrayDeque<Entry>> owners = new HashMap<>();

    private record Entry(UUID entity, ResourceKey<Level> dimension, long until) {}

    public static ShieldBarrierIndex get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
            ShieldBarrierIndex::load, ShieldBarrierIndex::new, "ssjj_shield_barriers");
    }

    private static ShieldBarrierIndex load(CompoundTag tag) {
        var data = new ShieldBarrierIndex();
        for (Tag raw : tag.getList("barriers", Tag.TAG_COMPOUND)) {
            var item = (CompoundTag) raw;
            var dimension = ResourceLocation.tryParse(item.getString("dimension"));
            if (dimension == null || !item.hasUUID("owner") || !item.hasUUID("entity")) continue;
            var entries = data.owners.computeIfAbsent(item.getUUID("owner"), ignored -> new ArrayDeque<>());
            entries.addLast(new Entry(item.getUUID("entity"), ResourceKey.create(Registries.DIMENSION, dimension),
                item.getLong("until")));
            if (entries.size() > LIMIT) entries.removeFirst();
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        var list = new ListTag();
        for (var row : owners.entrySet()) {
            for (var entry : row.getValue()) {
                var item = new CompoundTag();
                item.putUUID("owner", row.getKey());
                item.putUUID("entity", entry.entity);
                item.putString("dimension", entry.dimension.location().toString());
                item.putLong("until", entry.until);
                list.add(item);
            }
        }
        tag.put("barriers", list);
        return tag;
    }

    void add(MinecraftServer server, UUID owner, ShieldBarrier barrier) {
        long time = server.overworld().getGameTime();
        for (var slots : owners.values()) slots.removeIf(entry -> entry.until <= time);
        owners.values().removeIf(ArrayDeque::isEmpty);
        var slots = owners.computeIfAbsent(owner, ignored -> new ArrayDeque<>());
        if (slots.size() >= LIMIT) {
            var oldest = slots.removeFirst();
            var oldLevel = server.getLevel(oldest.dimension);
            if (oldLevel != null && oldLevel.getEntity(oldest.entity) instanceof ShieldBarrier old) old.discard();
        }
        slots.addLast(new Entry(barrier.getUUID(), barrier.level().dimension(), barrier.expiresAt()));
        setDirty();
    }

    boolean contains(UUID owner, UUID barrier, long now) {
        var slots = owners.get(owner);
        return slots != null && slots.stream().anyMatch(entry -> entry.entity.equals(barrier) && entry.until > now);
    }

    void expire(UUID owner, UUID barrier) {
        var slots = owners.get(owner);
        if (slots == null || !slots.removeIf(entry -> entry.entity.equals(barrier))) return;
        if (slots.isEmpty()) owners.remove(owner);
        setDirty();
    }

    boolean covers(ServerPlayer owner) {
        var slots = owners.get(owner.getUUID());
        if (slots == null) return false;
        var level = owner.serverLevel();
        long now = level.getGameTime();
        for (var entry : slots) {
            if (entry.until > now && entry.dimension.equals(level.dimension())
                && level.getEntity(entry.entity) instanceof ShieldBarrier barrier
                && barrier.isAlive() && barrier.intersects(owner.getBoundingBox())) return true;
        }
        return false;
    }

    /** Only loaded, alive owner shields within their current lifetime can affect an attack. */
    public List<ShieldBarrier> active(ServerPlayer owner) {
        var slots = owners.get(owner.getUUID());
        if (slots == null) return List.of();
        var level = owner.serverLevel();
        long now = level.getGameTime();
        var result = new ArrayList<ShieldBarrier>(slots.size());
        for (var entry : slots) {
            if (entry.until > now && entry.dimension.equals(level.dimension())
                && level.getEntity(entry.entity) instanceof ShieldBarrier barrier
                && barrier.isAlive() && barrier.isOwnedBy(owner.getUUID())) result.add(barrier);
        }
        return List.copyOf(result);
    }
}
