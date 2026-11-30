package huaning.stone;

import com.google.gson.*;
import java.util.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.network.chat.Component;

final class Places {
    private static final Map<UUID, Integer> last = new HashMap<>();
    private static final Map<UUID, Integer> lastPhoto = new HashMap<>();
    static StoneSnapshotStore store(net.minecraft.server.MinecraftServer server) {
        return new StoneSnapshotStore(server.getWorldPath(LevelResource.ROOT).resolve("data/flowerstone-covers"));
    }
    static void init() {
        PayloadTypeRegistry.playC2S().register(StonePackets.Place.TYPE, StonePackets.Place.CODEC);
        PayloadTypeRegistry.playS2C().register(StonePackets.PlaceReply.TYPE, StonePackets.PlaceReply.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(StonePackets.Place.TYPE, (m, c) -> c.server().execute(() -> handle(c.player(), m.json())));
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((h, s) -> {
            last.remove(h.player.getUUID());
            lastPhoto.remove(h.player.getUUID());
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
            last.clear();
            lastPhoto.clear();
        });
    }
    private static void handle(ServerPlayer p, String json) {
        if (json.length() > 22500) return;

        try {
            var data = JsonParser.parseString(json).getAsJsonObject();
            String action = data.get("op").getAsString();
            var server = p.serverLevel().getServer();
            int tick = server.getTickCount();
            if (tick - last.getOrDefault(p.getUUID(), -100) < 2) return;
            last.put(p.getUUID(), tick);
            if (action.startsWith("book-")) { TravelBook.handle(p, data, action); return; }
            UUID id = UUID.fromString(data.get("id").getAsString());
            var db = StoneStorage.get(server);
            var stone = db.find(id).orElse(null);
            if (stone == null || !db.mayTravelTo(p.getUUID(), id) || !StoneAccess.allowed(p, stone)) return;
            var snapshots = store(server);
            if (action.equals("view")) {
                byte[] image = snapshots.get(id);
                var reply = new JsonObject();
                reply.addProperty("id", id.toString());
                reply.addProperty("photo", image == null ? "" : Base64.getEncoder().encodeToString(image));
                ServerPlayNetworking.send(p, new StonePackets.PlaceReply(reply.toString()));
                return;
            }
            var l = stone.location();
            var pos = new BlockPos(l.x(), l.y(), l.z());
            if (!stone.owner().equals(p.getUUID()) || !stone.equals(StoneActions.source(p, pos))) return;
            if (action.equals("rename")) {
                String icon = data.get("icon").getAsString();
                if (!PlaceIcons.ALL.contains(icon)) return;
                String name = data.get("name").getAsString().strip();
                if (name.isEmpty()) return;
                db.rename(p.getUUID(), id, icon + " " + name);
                StoneStorage.save(server);
                StoneNetwork.open(p, pos);
            } else if (action.equals("photo")) {
                if (tick - lastPhoto.getOrDefault(p.getUUID(), -100) < 10) return;
                lastPhoto.put(p.getUUID(), tick);
                snapshots.put(id, Base64.getDecoder().decode(data.get("photo").getAsString()));
                p.displayClientMessage(Component.literal("地点封面已保存"), false);
            } else if (action.equals("access-view") || action.equals("access-mode") || action.equals("access-toggle")) {
                if (action.equals("access-mode")) {
                    boolean restricted = data.has("restricted") && data.get("restricted").getAsBoolean();
                    StoneAccess.setAccess(p, stone, restricted ? "private" : "legacy", null);
                } else if (action.equals("access-toggle")) {
                    UUID target = UUID.fromString(data.get("target").getAsString());
                    boolean allow = data.has("allow") && data.get("allow").getAsBoolean();
                    StoneAccess.setAccess(p, stone, allow ? "allow" : "remove", target);
                }
                sendAccessReply(p, server, stone);
            }
        } catch (RuntimeException | java.io.IOException e) {
            p.displayClientMessage(Component.literal("地点信息无效或保存失败"), false);
        }
    }
    private static void sendAccessReply(ServerPlayer owner, net.minecraft.server.MinecraftServer server, StoneRegistry.Stone stone) {
        boolean restricted = StoneAccess.isRestricted(server, stone.id());
        Set<UUID> allowed = StoneAccess.allowedSet(server, stone.id());
        Set<UUID> seen = new HashSet<>();
        var players = new JsonArray();
        for (var online : server.getPlayerList().getPlayers()) {
            UUID uid = online.getUUID();
            if (uid.equals(owner.getUUID())) continue;
            seen.add(uid);
            var entry = new JsonObject();
            entry.addProperty("id", uid.toString());
            entry.addProperty("name", online.getGameProfile().getName());
            entry.addProperty("allowed", allowed.contains(uid));
            players.add(entry);
        }
        for (UUID uid : allowed) {
            if (uid.equals(owner.getUUID()) || seen.contains(uid)) continue;
            var entry = new JsonObject();
            entry.addProperty("id", uid.toString());
            entry.addProperty("name", "离线玩家 (" + uid.toString().substring(0, 8) + ")");
            entry.addProperty("allowed", true);
            players.add(entry);
        }
        var reply = new JsonObject();
        reply.addProperty("id", stone.id().toString());
        reply.addProperty("access", true);
        reply.addProperty("restricted", restricted);
        reply.add("players", players);
        ServerPlayNetworking.send(owner, new StonePackets.PlaceReply(reply.toString()));
    }
}
