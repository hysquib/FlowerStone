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
    private record BackPoint(String dimension, double x, double y, double z, float yRot, float xRot) {}
    private static final java.util.Map<UUID, Integer> LAST_TRAVEL = new java.util.HashMap<>();
    private static final java.util.Map<UUID, BackPoint> LAST_BACK = new java.util.HashMap<>();
    private StoneActions() {}
    static void clear() {
        LAST_TRAVEL.clear();
        LAST_BACK.clear();
    }
    static void recordBack(ServerPlayer player) {
        LAST_BACK.put(player.getUUID(), new BackPoint(
                player.serverLevel().dimension().location().toString(),
                player.getX(), player.getY(), player.getZ(),
                player.getYRot(), player.getXRot()));
    }

    static StoneRegistry.Stone source(ServerPlayer player, BlockPos pos) {
        ServerLevel world = player.serverLevel();
        if (!player.isAlive() || player.isSpectator() || player.isPassenger()
                || player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > MAX_USE_DISTANCE_SQUARED
                || !world.getBlockState(pos).is(FlowerStone.MAGIC_STONE)) return null;
        var stone = StoneStorage.get(world.getServer()).at(StoneStorage.location(world, pos)).orElse(null);
        return stone != null && StoneAccess.allowed(player, stone) ? stone : null;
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
        var server = player.serverLevel().getServer();
        if (!StoneStorage.get(server).mayTravelTo(player.getUUID(), stone.id()) || !StoneAccess.allowed(player, stone)) return "无权限";
        var location = stone.location();
        if (!FlowerConfig.get().allowCrossDimension && !player.hasPermissions(2)
                && !player.serverLevel().dimension().location().toString().equals(location.dimension())) return "禁止跨维";
        var dimension = ResourceLocation.tryParse(location.dimension());
        if (dimension == null) return "维度无效";
        var world = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
        if (world == null) return "维度不可用";
        var pos = new BlockPos(location.x(), location.y(), location.z());
        if (!world.isInWorldBounds(pos) || !world.getWorldBorder().isWithinBounds(pos)) return "超出边界";
        if (!world.hasChunkAt(pos)) return "未加载";
        if (!world.getBlockState(pos).is(FlowerStone.MAGIC_STONE)) return "石碑已损坏";
        if (!world.isEmptyBlock(pos.above()) || !world.isEmptyBlock(pos.above(2))) return "空间不足";
        return "可用";
    }
    static String travel(ServerPlayer player, BlockPos sourcePos, UUID targetId) {
        return checkTravel(player, sourcePos, targetId, true);
    }
    static String checkTravel(ServerPlayer player, BlockPos sourcePos, UUID targetId, boolean complete) {
        var src = source(player, sourcePos);
        if (src == null) return "请靠近已放置的魔法石。";
        var server = player.serverLevel().getServer();
        var cfg = FlowerConfig.get();
        var registry = StoneStorage.get(server);
        if (!registry.mayTravelTo(player.getUUID(), targetId)) return "目标不存在或你没有传送权限。";
        var target = registry.find(targetId).orElse(null);
        if (target != null && !StoneAccess.allowed(player, target)) return "你没有使用这块魔法石的权限。";
        if (target == null || target.id().equals(src.id())) return "请选择另一块有效的魔法石。";
        if (!cfg.allowCrossDimension && !player.hasPermissions(2)
                && !player.serverLevel().dimension().location().toString().equals(target.location().dimension())) {
            return "服务器当前未开启跨维度传送。";
        }
        int cooldown = cfg.cooldownTicks();
        Integer previous = LAST_TRAVEL.get(player.getUUID());
        if (cooldown > 0 && previous != null && server.getTickCount() - previous < cooldown) return "魔力正在恢复，请稍后再试。";
        int expCost = cfg.teleportExpCost;
        if (expCost > 0 && !player.isCreative() && totalExperiencePoints(player) < expCost) {
            return "经验不足（本次传送需要 " + expCost + " 点经验）。";
        }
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
        return complete ? move(player, destination, pos, target, expCost) : null;
    }
    private static String move(ServerPlayer player, ServerLevel destination, BlockPos pos, StoneRegistry.Stone target, int expCost) {
        recordBack(player);
        if (!player.teleportTo(destination, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
                Set.of(), player.getYRot(), player.getXRot())) return "传送失败。";
        if (expCost > 0 && !player.isCreative()) player.giveExperiencePoints(-expCost);
        player.fallDistance = 0;
        MagicEffects.burst(destination, pos);
        StoneRitual.arrive(destination, pos);
        LAST_TRAVEL.put(player.getUUID(), destination.getServer().getTickCount());
        TravelBook.arrived(player, target);
        return "✦ 已传送到 " + target.name();
    }
    static String back(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || player.isPassenger()) return "当前状态无法返回。";
        BackPoint bp = LAST_BACK.get(player.getUUID());
        if (bp == null) return "还没有可返回的上次传送位置。";
        var server = player.serverLevel().getServer();
        var cfg = FlowerConfig.get();
        if (!cfg.allowCrossDimension && !player.hasPermissions(2)
                && !player.serverLevel().dimension().location().toString().equals(bp.dimension())) {
            return "服务器当前未开启跨维度传送。";
        }
        int cooldown = cfg.cooldownTicks();
        Integer previous = LAST_TRAVEL.get(player.getUUID());
        if (cooldown > 0 && previous != null && server.getTickCount() - previous < cooldown) return "魔力正在恢复，请稍后再试。";
        int expCost = cfg.teleportExpCost;
        if (expCost > 0 && !player.isCreative() && totalExperiencePoints(player) < expCost) {
            return "经验不足（本次返回需要 " + expCost + " 点经验）。";
        }
        ResourceLocation dim = ResourceLocation.tryParse(bp.dimension());
        if (dim == null) return "目标维度无效。";
        ServerLevel destination = server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        if (destination == null) return "目标维度不可用。";
        BlockPos pos = BlockPos.containing(bp.x(), bp.y(), bp.z());
        double tx = bp.x(), ty = bp.y(), tz = bp.z();
        boolean adjusted = false;
        if (!isSafePlayerPos(destination, pos, false)) {
            BlockPos safe = findSafeSpot(destination, pos);
            if (safe == null) return "返回位置已不安全（半空或岩浆附近），已取消返回。";
            tx = safe.getX() + 0.5;
            ty = safe.getY();
            tz = safe.getZ() + 0.5;
            adjusted = true;
        }
        recordBack(player);
        if (!player.teleportTo(destination, tx, ty, tz, Set.of(), bp.yRot(), bp.xRot())) return "返回失败。";
        if (expCost > 0 && !player.isCreative()) player.giveExperiencePoints(-expCost);
        player.fallDistance = 0;
        MagicEffects.burst(destination, BlockPos.containing(tx, ty, tz));
        LAST_TRAVEL.put(player.getUUID(), server.getTickCount());
        return adjusted ? "✦ 原位置较危险，已微调并安全返回。" : "✦ 已返回上次传送前的位置。";
    }
    static int totalExperiencePoints(ServerPlayer player) {
        int level = player.experienceLevel;
        int base;
        if (level <= 16) base = level * level + 6 * level;
        else if (level <= 31) base = (int) (2.5 * level * level - 40.5 * level + 360);
        else base = (int) (4.5 * level * level - 162.5 * level + 2220);
        return base + Math.round(player.experienceProgress * player.getXpNeededForNextLevel());
    }
    static boolean isSafePlayerPos(ServerLevel world, BlockPos pos, boolean onGround) {
        if (!world.isInWorldBounds(pos) || !world.getWorldBorder().isWithinBounds(pos)) return false;
        if (isHazard(world, pos) || isHazard(world, pos.above()) || isLava(world, pos.below())) return false;
        if (onGround) return true;
        return !world.getBlockState(pos.below()).getCollisionShape(world, pos.below()).isEmpty()
                || !world.getBlockState(pos.below(2)).getCollisionShape(world, pos.below(2)).isEmpty();
    }
    static BlockPos findSafeSpot(ServerLevel world, BlockPos center) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -3; dy <= 2; dy++) {
                    var p = center.offset(dx, dy, dz);
                    if (!world.isInWorldBounds(p) || !world.getWorldBorder().isWithinBounds(p)) continue;
                    if (isHazard(world, p) || isHazard(world, p.above()) || isLava(world, p.below())) continue;
                    if (!world.getBlockState(p).getCollisionShape(world, p).isEmpty()) continue;
                    if (!world.getBlockState(p.above()).getCollisionShape(world, p.above()).isEmpty()) continue;
                    if (world.getBlockState(p.below()).getCollisionShape(world, p.below()).isEmpty()) continue;
                    double dist = dx * dx + dy * dy + dz * dz;
                    if (dist < bestDist) { bestDist = dist; best = p; }
                }
            }
        }
        return best;
    }
    static boolean isLava(ServerLevel world, BlockPos pos) {
        return world.getFluidState(pos).is(net.minecraft.tags.FluidTags.LAVA);
    }
    static boolean isHazard(ServerLevel world, BlockPos pos) {
        var state = world.getBlockState(pos);
        return isLava(world, pos)
                || state.is(net.minecraft.world.level.block.Blocks.FIRE)
                || state.is(net.minecraft.world.level.block.Blocks.SOUL_FIRE)
                || state.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK);
    }
}
