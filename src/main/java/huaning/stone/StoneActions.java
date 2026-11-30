package huaning.stone;

import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/** Server-authoritative actions. No client-supplied destination coordinates are trusted. */
final class StoneActions {
    private static final double MAX_USE_DISTANCE_SQUARED = 64.0;
    private static final int COOLDOWN_TICKS = 40;
    private static final java.util.Map<UUID, Integer> LAST_TRAVEL = new java.util.HashMap<>();
    private StoneActions() {}
    static void clear() { LAST_TRAVEL.clear(); }

    static StoneRegistry.Stone source(ServerPlayer player, BlockPos pos) {
        ServerLevel world = player.serverLevel();
        if (!player.isAlive() || player.isSpectator() || player.isPassenger()
                || player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > MAX_USE_DISTANCE_SQUARED
                || !world.getBlockState(pos).is(FlowerStone.MAGIC_STONE)) return null;
        var stone=StoneStorage.get(world.getServer()).at(StoneStorage.location(world, pos)).orElse(null);
        return stone!=null && StoneAccess.allowed(player,stone)?stone:null;
    }

    static boolean setShared(ServerPlayer player, BlockPos pos, boolean shared) {
        var src = source(player, pos);
        if (src == null || !src.owner().equals(player.getUUID())) return false;
        var registry = StoneStorage.get(player.serverLevel().getServer());
        registry.setShared(player.getUUID(), src.id(), shared);
        StoneStorage.save(player.serverLevel().getServer());
        return true;
    }

    /** A moderator can unlist, not delete or take ownership of, a public stone. */
    static boolean unlist(ServerPlayer player, BlockPos pos, UUID targetId) {
        if (!player.hasPermissions(2) || source(player, pos) == null) return false;
        var server = player.serverLevel().getServer();
        var registry = StoneStorage.get(server);
        var target = registry.find(targetId).orElse(null);
        if (target == null || !target.shared()) return false;
        registry.removeFromPublic(targetId);
        StoneStorage.save(server);
        return true;
    }

    // This status is advisory: don't load chunks just to populate a menu.
    static String status(ServerPlayer player, StoneRegistry.Stone stone) {
        var server=player.serverLevel().getServer();
        if(!StoneStorage.get(server).mayTravelTo(player.getUUID(),stone.id()) || !StoneAccess.allowed(player,stone)) return "无权限";
        var location=stone.location();
        var dimension=ResourceLocation.tryParse(location.dimension());
        if(dimension==null) return "维度无效";
        var world=server.getLevel(ResourceKey.create(Registries.DIMENSION,dimension));
        if(world==null) return "维度不可用";
        var pos=new BlockPos(location.x(),location.y(),location.z());
        if(!world.isInWorldBounds(pos) || !world.getWorldBorder().isWithinBounds(pos)) return "超出边界";
        if(!world.hasChunkAt(pos)) return "未加载";
        if(!world.getBlockState(pos).is(FlowerStone.MAGIC_STONE)) return "石碑已损坏";
        if(!world.isEmptyBlock(pos.above()) || !world.isEmptyBlock(pos.above(2))) return "空间不足";
        return "可用";
    }
    static String travel(ServerPlayer player, BlockPos sourcePos, UUID targetId) {
        return checkTravel(player, sourcePos, targetId, true);
    }
    static String checkTravel(ServerPlayer player, BlockPos sourcePos, UUID targetId, boolean complete) {
        var src = source(player, sourcePos);
        if (src == null) return "请靠近已放置的魔法石。";
        var server = player.serverLevel().getServer();
        var registry = StoneStorage.get(server);
        if (!registry.mayTravelTo(player.getUUID(), targetId)) return "目标不存在或你没有传送权限。";
        var target = registry.find(targetId).orElse(null);
        if (target != null && !StoneAccess.allowed(player,target)) return "你没有使用这块魔法石的权限。";
        if (target == null || target.id().equals(src.id())) return "请选择另一块有效的魔法石。";
        Integer previous = LAST_TRAVEL.get(player.getUUID());
        if (previous != null && server.getTickCount() - previous < COOLDOWN_TICKS) return "魔力正在恢复，请稍后再试。";
        ResourceLocation dim = ResourceLocation.tryParse(target.location().dimension());
        if (dim == null) return "目标维度无效。";
        ServerLevel destination = server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        if (destination == null) return "目标维度不可用。";
        var location = target.location();
        BlockPos pos = new BlockPos(location.x(), location.y(), location.z());
        if (!destination.isInWorldBounds(pos) || !destination.getWorldBorder().isWithinBounds(pos)
                || !destination.getBlockState(pos).is(FlowerStone.MAGIC_STONE)
                || !destination.isEmptyBlock(pos.above()) || !destination.isEmptyBlock(pos.above(2))) {
            return "目标魔法石已损坏或上方空间不足。";
        }
        return complete ? move(player, destination, pos, target) : null;
    }
    private static String move(ServerPlayer player, ServerLevel destination, BlockPos pos, StoneRegistry.Stone target) {
        if (!player.teleportTo(destination, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
                Set.of(), player.getYRot(), player.getXRot())) return "传送失败。";
        player.fallDistance = 0;
        MagicEffects.burst(destination, pos);
        StoneRitual.arrive(destination, pos);
        LAST_TRAVEL.put(player.getUUID(), destination.getServer().getTickCount());
        TravelBook.arrived(player, target);
        return "✦ 已传送到 " + target.name();
    }
}
