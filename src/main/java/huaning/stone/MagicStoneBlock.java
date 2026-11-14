package huaning.stone;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

final class MagicStoneBlock extends Block {
    MagicStoneBlock(Properties properties) { super(properties); }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level instanceof ServerLevel world) || !(placer instanceof Player player)) return;
        var server = world.getServer();
        var registry = StoneStorage.get(server);
        var location = StoneStorage.location(world, pos);
        // Clean a stale registry record when a block was replaced by external means.
        registry.removeAt(location);
        registry.register(player.getUUID(), player.getGameProfile().getName() + "的魔法石", location);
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
            if (StoneStorage.get(server).removeAt(StoneStorage.location(world, pos))) StoneStorage.save(server);
        }
        super.onRemove(state, level, pos, next, moved);
    }
}
