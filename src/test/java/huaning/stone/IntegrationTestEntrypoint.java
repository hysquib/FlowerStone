package huaning.stone;

import java.nio.file.Path;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

/** Test-only companion mod; never shipped with FlowerStone itself. */
public final class IntegrationTestEntrypoint implements ModInitializer {
    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> server.execute(() -> run(server)));
    }
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }
    private static void run(MinecraftServer server) {
        try {
            ServerLevel world = server.overworld();
            BlockPos pos = world.getSharedSpawnPos().above(8);
            UUID owner = UUID.randomUUID(), visitor = UUID.randomUUID(), stranger = UUID.randomUUID();
            check(world.setBlock(pos, FlowerStone.MAGIC_STONE.defaultBlockState(), 3), "place block");
            var registry = StoneStorage.get(server);
            var loc = StoneStorage.location(world, pos);
            var stone = registry.register(owner, "自动测试石", loc);
            check(registry.at(loc).isPresent(), "location lookup");
            check(registry.mayTravelTo(owner, stone.id()), "owner activated");
            check(!registry.mayTravelTo(visitor, stone.id()), "private stone");
            boolean rejected = false;
            try { registry.setShared(visitor, stone.id(), true); } catch (SecurityException expected) { rejected = true; }
            check(rejected, "non-owner cannot share");
            registry.setShared(owner, stone.id(), true);
            check(registry.mayTravelTo(stranger, stone.id()), "public stone");
            registry.activate(visitor, stone.id());
            registry.setShared(owner, stone.id(), false);
            check(!registry.mayTravelTo(stranger, stone.id()), "revoked public permission");
            check(registry.mayTravelTo(visitor, stone.id()), "activated visitor retains access");
            StoneStorage.save(server);
            Path file = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve("flowerstone.dat");
            var loaded = StoneRegistry.load(file);
            check(loaded.at(loc).isPresent() && loaded.mayTravelTo(visitor, stone.id()), "save and reload");
            check(world.removeBlock(pos, false), "remove block");
            check(registry.at(loc).isEmpty(), "block removal clears registry");
            check(registry.personal(visitor).isEmpty(), "block removal clears activation");
            check(StoneRegistry.load(file).at(loc).isEmpty(), "removal persisted");
            System.out.println("FLOWERSTONE_INTEGRATION_PASS");
        } catch (Throwable e) {
            System.err.println("FLOWERSTONE_INTEGRATION_FAIL");
            e.printStackTrace();
        }
    }
}
