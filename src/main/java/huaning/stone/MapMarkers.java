package huaning.stone;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

final class MapMarkers {
    private static final Map<net.minecraft.server.MinecraftServer, JsonObject> CACHE = new IdentityHashMap<>();
    static void clear(net.minecraft.server.MinecraftServer server) { CACHE.remove(server); }
    private static Path path(net.minecraft.server.MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data/flowerstone-markers.json");
    }
    private static JsonObject load(net.minecraft.server.MinecraftServer server) throws IOException {
        JsonObject cached = CACHE.get(server);
        if (cached != null) return cached;
        Path file = path(server);
        JsonObject loaded = Files.exists(file) ? JsonParser.parseString(Files.readString(file)).getAsJsonObject() : new JsonObject();
        CACHE.put(server, loaded);
        return loaded;
    }
    private static void save(net.minecraft.server.MinecraftServer server, JsonObject data) throws IOException {
        Path file = path(server); Files.createDirectories(file.getParent());
        Path tmp = Files.createTempFile(file.getParent(), "flower-marker-", ".tmp");
        try {
            Files.writeString(tmp, data.toString());
            try { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(tmp); }
    }
    static void change(ServerPlayer p, String action) {
        try {
            var server = p.serverLevel().getServer();
            JsonObject req = JsonParser.parseString(action).getAsJsonObject();
            JsonObject all = load(server); String owner = p.getUUID().toString();
            JsonObject own = all.has(owner) && all.get(owner).isJsonObject()
                    ? all.getAsJsonObject(owner).deepCopy() : new JsonObject();
            String op = req.get("op").getAsString();
            if (op.equals("remove")) {
                UUID id = UUID.fromString(req.get("id").getAsString());
                own.remove(id.toString());
            } else if (op.equals("edit")) {
                String id = UUID.fromString(req.get("id").getAsString()).toString();
                if (!own.has(id) || !own.get(id).isJsonObject()) return;
                String name = req.get("name").getAsString().strip(), icon = req.get("icon").getAsString();
                if (name.isEmpty() || name.length() > 24 || name.chars().anyMatch(c -> Character.isISOControl(c) || c == 167)
                    || !Set.of("◆", "⌂", "✿", "★").contains(icon)) return;
                var pin = own.getAsJsonObject(id).deepCopy();
                pin.addProperty("name", name);
                pin.addProperty("icon", icon);
                pin.addProperty("shared", req.get("shared").getAsBoolean());
                own.add(id, pin);
            } else if (op.equals("add")) {
                if (own.size() >= 100) { p.sendSystemMessage(net.minecraft.network.chat.Component.literal("最多保存100个地图标记")); return; }
                String name = req.get("name").getAsString().strip(), dim = req.get("dim").getAsString(), icon = req.get("icon").getAsString();
                int x = req.get("x").getAsInt(), z = req.get("z").getAsInt();
                var d = net.minecraft.resources.ResourceLocation.tryParse(dim);
                if (name.isEmpty() || name.length() > 24 || name.chars().anyMatch(c -> Character.isISOControl(c) || c == 167)
                    || !Set.of("◆", "⌂", "✿", "★").contains(icon)
                    || d == null || server.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, d)) == null
                    || Math.abs((long) x) > 30000000 || Math.abs((long) z) > 30000000) return;
                String id = UUID.randomUUID().toString(); var pin = new JsonObject();
                pin.addProperty("id", id); pin.addProperty("name", name); pin.addProperty("dim", dim);
                pin.addProperty("x", x); pin.addProperty("z", z); pin.addProperty("icon", icon);
                pin.addProperty("shared", req.get("shared").getAsBoolean()); own.add(id, pin);
            } else return;
            JsonElement previous = all.get(owner);
            all.add(owner, own);
            try {
                save(server, all);
            } catch (IOException e) {
                if (previous == null) all.remove(owner); else all.add(owner, previous);
                throw e;
            }
        } catch (RuntimeException | IOException e) {
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal("地图标记保存失败"));
        }
    }
    static JsonArray visible(ServerPlayer p, String dim, double x, double z, double radius) {
        JsonArray out = new JsonArray();
        try {
            JsonObject all = load(p.serverLevel().getServer());
            for (var group : all.entrySet()) {
                if (!group.getValue().isJsonObject()) continue;
                boolean mine = group.getKey().equals(p.getUUID().toString());
                for (var item : group.getValue().getAsJsonObject().entrySet()) {
                    if (!item.getValue().isJsonObject()) continue;
                    JsonObject pin = item.getValue().getAsJsonObject();
                    if (!mine && (!pin.has("shared") || !pin.get("shared").getAsBoolean())) continue;
                    if (!pin.has("dim") || !pin.has("x") || !pin.has("z")) continue;
                    if (!dim.equals(pin.get("dim").getAsString()) || Math.abs(pin.get("x").getAsInt() - x) > radius || Math.abs(pin.get("z").getAsInt() - z) > radius) continue;
                    JsonObject copy = pin.deepCopy(); copy.addProperty("mine", mine); out.add(copy);
                    if (out.size() >= 200) return out;
                }
            }
        } catch (RuntimeException | IOException e) {
            com.mojang.logging.LogUtils.getLogger().warn("Failed to load map markers", e);
        }
        return out;
    }
    static JsonArray allVisible(ServerPlayer p) {
        JsonArray out = new JsonArray();
        String currentDim = p.serverLevel().dimension().location().toString();
        List<JsonObject> otherDim = new ArrayList<>();
        try {
            JsonObject all = load(p.serverLevel().getServer());
            for (var group : all.entrySet()) {
                if (!group.getValue().isJsonObject()) continue;
                boolean mine = group.getKey().equals(p.getUUID().toString());
                for (var item : group.getValue().getAsJsonObject().entrySet()) {
                    if (!item.getValue().isJsonObject()) continue;
                    JsonObject pin = item.getValue().getAsJsonObject();
                    if (!mine && (!pin.has("shared") || !pin.get("shared").getAsBoolean())) continue;
                    if (!pin.has("dim") || !pin.has("x") || !pin.has("z")) continue;
                    JsonObject copy = pin.deepCopy();
                    copy.addProperty("mine", mine);
                    if (currentDim.equals(pin.get("dim").getAsString())) {
                        out.add(copy);
                        if (out.size() >= 200) return out;
                    } else {
                        otherDim.add(copy);
                    }
                }
            }
            for (var copy : otherDim) {
                if (out.size() >= 200) break;
                out.add(copy);
            }
        } catch (RuntimeException | IOException e) {
            com.mojang.logging.LogUtils.getLogger().warn("Failed to load map markers", e);
        }
        return out;
    }
}
