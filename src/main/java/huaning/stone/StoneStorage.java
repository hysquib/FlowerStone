package huaning.stone;

import java.io.IOException;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

final class StoneStorage {
    private static final Map<MinecraftServer, StoneRegistry> REGISTRIES = new IdentityHashMap<>();
    private StoneStorage() {}
    static StoneRegistry.Location location(ServerLevel world, BlockPos pos) {
        return new StoneRegistry.Location(world.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ());
    }
    private static Path path(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve("flowerstone.dat");
    }
    static void start(MinecraftServer server) {
        try { REGISTRIES.put(server, StoneRegistry.load(path(server))); }
        catch (IOException e) { throw new IllegalStateException("FlowerStone data could not be read; refusing to overwrite it", e); }
    }
    static StoneRegistry get(MinecraftServer server) {
        StoneRegistry registry = REGISTRIES.get(server);
        if (registry == null) throw new IllegalStateException("FlowerStone storage not initialized");
        return registry;
    }
    static void save(MinecraftServer server) {
        try { get(server).save(path(server)); }
        catch (IOException e) { throw new IllegalStateException("FlowerStone data could not be saved", e); }
    }
    static void stop(MinecraftServer server) {
        if (REGISTRIES.containsKey(server)) {
            try { save(server); } finally { REGISTRIES.remove(server); }
        }
    }
}
