package huaning.stone;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;

/** Emitted only on activation and travel, never on a per-tick server loop. */
final class MagicEffects {
    private MagicEffects() {}
    static void burst(ServerLevel world, BlockPos center) {
        for (int i = 0; i < 24; i++) {
            double angle = 2.0 * Math.PI * i / 24.0;
            double x = center.getX() + 0.5 + Math.cos(angle) * 0.85;
            double z = center.getZ() + 0.5 + Math.sin(angle) * 0.85;
            world.sendParticles(ParticleTypes.ENCHANT, x, center.getY() + 1.05, z, 1, 0.0, 0.01, 0.0, 0.0);
        }
        world.sendParticles(ParticleTypes.END_ROD, center.getX()+0.5, center.getY()+1.15, center.getZ()+0.5, 5, 0.25, 0.3, 0.25, 0.01);
    }
}
