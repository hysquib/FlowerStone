package huaning.stone;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

final class StoneStorage {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<MinecraftServer, StoneRegistry> REGISTRIES = Collections.synchronizedMap(new IdentityHashMap<>());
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
        catch (IOException e) { LOGGER.error("Failed to save FlowerStone data to {}", path(server), e); }
    }
    static void stop(MinecraftServer server) {
        StoneRegistry registry = REGISTRIES.remove(server);
        if (registry != null) {
            try { registry.save(path(server)); }
            catch (IOException e) { LOGGER.error("Failed to save FlowerStone data on shutdown", e); }
        }
    }
}
