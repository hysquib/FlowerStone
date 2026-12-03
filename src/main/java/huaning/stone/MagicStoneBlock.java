package huaning.stone;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

final class MagicStoneBlock extends Block {
    private static final VoxelShape MODEL = Shapes.or(
            Block.box(1,0,1,15,2,15), Block.box(2,2,2,14,3,14),
            Block.box(4,3,4,12,13,12), Block.box(5,4,3.9,11,11,4),
            Block.box(3,13,3,13,14,13), Block.box(5,14,5,11,16,11));
    @Override protected VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
        return MODEL;
    }
    MagicStoneBlock(Properties properties) { super(properties); }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level instanceof ServerLevel world) || !(placer instanceof Player player)) return;
        var server = world.getServer();
        var registry = StoneStorage.get(server);
        var location = StoneStorage.location(world, pos);
        int limit = FlowerConfig.get().maxStonesPerPlayer;
        if (limit > 0 && !player.hasPermissions(2) && registry.countOwned(player.getUUID()) >= limit) {
            world.removeBlock(pos, false);
            if (!player.isCreative()) {
                var refund = new ItemStack(FlowerStone.MAGIC_STONE);
                if (!player.getInventory().add(refund)) player.drop(refund, false);
            }
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("你最多只能放置 " + limit + " 块魔法石。"), true);
            return;
        }
        // Clean a stale registry record when a block was replaced by external means.
        registry.removeAt(location);
        String rawName = player.getGameProfile().getName().replaceAll("[\\p{Cntrl}§]", "").strip();
        String suffix = "的魔法石";
        int maxOwner = 32 - suffix.codePointCount(0, suffix.length());
        if (rawName.codePointCount(0, rawName.length()) > maxOwner) {
            rawName = rawName.substring(0, rawName.offsetByCodePoints(0, maxOwner));
        }
        String defaultName = rawName.isEmpty() ? "魔法石" : rawName + suffix;
        registry.register(player.getUUID(), defaultName, location);
        StoneStorage.save(server);
    }
    @Override public void animateTick(BlockState state, Level level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (random.nextInt(8) == 0) {
            level.addParticle(net.minecraft.core.particles.ParticleTypes.ENCHANT,
                    pos.getX() + 0.3 + random.nextDouble() * 0.4,
                    pos.getY() + 0.8 + random.nextDouble() * 0.3,
                    pos.getZ() + 0.3 + random.nextDouble() * 0.4,
                    0.0, 0.025, 0.0);
        }
    }
    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!state.is(next.getBlock()) && level instanceof ServerLevel world) {
            var server = world.getServer();
            var registry = StoneStorage.get(server);
            var location = StoneStorage.location(world, pos);
            var removed = registry.at(location);
            if (registry.removeAt(location)) {
                StoneStorage.save(server);
                if (removed.isPresent()) {
                    StoneAccess.removeStone(server, removed.get().id());
                    try { Places.store(server).remove(removed.get().id()); }
                    catch (java.io.IOException e) { com.mojang.logging.LogUtils.getLogger().warn("Failed to remove stone cover", e); }
                }
            }
        }
        super.onRemove(state, level, pos, next, moved);
    }
}
