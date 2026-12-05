package huaning.stone;

import com.google.gson.*;
import java.util.*;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import com.mojang.brigadier.arguments.StringArgumentType;

final class AtlasServer {
    private record Request(UUID from, UUID to, UUID token, long expires, boolean invite) {}
    private static final Map<UUID, Request> requests = new HashMap<>();
    private static final Map<UUID, Integer> reads = new HashMap<>(), sends = new HashMap<>();
    static void init() {
        PayloadTypeRegistry.playC2S().register(StonePackets.AtlasAction.TYPE, StonePackets.AtlasAction.CODEC);
        PayloadTypeRegistry.playS2C().register(StonePackets.Atlas.TYPE, StonePackets.Atlas.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(StonePackets.AtlasAction.TYPE, (msg, ctx) -> ctx.server().execute(() -> handle(ctx.player(), msg.json())));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, s) -> {
            UUID id = handler.player.getUUID();
            requests.values().removeIf(r -> r.from.equals(id) || r.to.equals(id));
            reads.remove(id);
            sends.remove(id);
            TravelBook.evict(handler.player);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
            requests.clear();
            reads.clear();
            sends.clear();
            MapMarkers.clear(s);
            TravelBook.clear(s);
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> {
            var root = Commands.literal("flowertravel");
            for (String verb : List.of("accept", "deny")) {
                root.then(Commands.literal(verb).then(Commands.argument("id", StringArgumentType.word()).executes(ctx -> {
                    decide(ctx.getSource().getPlayerOrException(), verb, StringArgumentType.getString(ctx, "id"));
                    return 1;
                })));
            }
            dispatcher.register(root);
        });
    }
    private static void pruneExpired(long now) {
        requests.values().removeIf(r -> r.expires < now);
    }
    private static void decide(ServerPlayer target, String verb, String id) {
        long now = System.nanoTime();
        pruneExpired(now);
        UUID token;
        try { token = UUID.fromString(id); }
        catch (IllegalArgumentException e) { say(target, "申请已失效"); return; }
        var r = requests.get(token);
        if (r == null || !r.to.equals(target.getUUID())) { say(target, "申请已失效"); return; }
        requests.remove(token);
        var server = target.serverLevel().getServer();
        var from = server.getPlayerList().getPlayer(r.from);
        if (from == null || r.expires < now) { say(target, "申请已失效"); return; }
        if (verb.equals("accept")) {
            if (r.invite) travel(target, from);
            else travel(from, target);
        } else {
            say(from, "对方拒绝了传送申请");
            say(target, "已拒绝");
        }
        pushPendingUpdate(target);
    }
    private static void say(ServerPlayer p, String s) { p.sendSystemMessage(Component.literal(s)); }
    private static void travel(ServerPlayer from, ServerPlayer to) {
        var world = to.serverLevel();
        if (!to.isAlive() || !from.isAlive() || from.isSpectator() || from.isPassenger() || to.isSpectator()
                || !world.getWorldBorder().isWithinBounds(to.blockPosition())) {
            say(from, "当前无法传送");
            return;
        }
        if (!FlowerConfig.get().allowCrossDimension && !from.hasPermissions(2) && from.serverLevel() != world) {
            say(from, "服务器当前未开启跨维度传送");
            return;
        }
        var targetPos = to.blockPosition();
        double tx = to.getX(), ty = to.getY(), tz = to.getZ();
        boolean adjusted = false;
        if (!StoneActions.isSafePlayerPos(world, targetPos, to.onGround())) {
            var safe = StoneActions.findSafeSpot(world, targetPos);
            if (safe == null) {
                say(from, "目标当前位置不安全（半空或岩浆附近），已取消传送");
                say(to, "你当前位置不安全，已取消对方的传送");
                return;
            }
            tx = safe.getX() + 0.5;
            ty = safe.getY();
            tz = safe.getZ() + 0.5;
            adjusted = true;
        }
        StoneActions.recordBack(from);
        if (from.teleportTo(world, tx, ty, tz, Set.of(), from.getYRot(), from.getXRot())) {
            from.fallDistance = 0;
            say(from, (adjusted ? "目标位置较危险，已微调至安全位置 · " : "") + "已传送到 " + to.getGameProfile().getName());
            say(to, from.getGameProfile().getName() + " 已传送到你身边");
        }
    }
    private static void handle(ServerPlayer p, String action) {
        var server = p.serverLevel().getServer();
        var cfg = FlowerConfig.get();
        int tick = server.getTickCount();
        UUID pid = p.getUUID();
        String[] a = action.split(" ", -1);
        if (action.startsWith("mark ")) {
            if (tick - sends.getOrDefault(pid, -100) < 5) return;
            sends.put(pid, tick);
            MapMarkers.change(p, action.substring(5));
            return;
        }
        if (action.equals("back")) {
            if (tick - sends.getOrDefault(pid, -100) < 10) return;
            sends.put(pid, tick);
            say(p, StoneActions.back(p));
            return;
        }
        if (a.length == 2 && (a[0].equals("travel-accept") || a[0].equals("travel-deny"))) {
            if (tick - sends.getOrDefault(pid, -100) < 5) return;
            sends.put(pid, tick);
            decide(p, a[0].equals("travel-accept") ? "accept" : "deny", a[1]);
            return;
        }
        if (action.equals("cfg-reload")) {
            if (!p.hasPermissions(2)) return;
            boolean ok = FlowerConfig.reload();
            say(p, ok ? "✦ FlowerStone 配置已重载。" : "⚠ FlowerStone 配置重载失败，已保留当前配置。");
            return;
        }
        if (action.startsWith("cfg-set ")) {
            if (!p.hasPermissions(2)) return;
            try {
                var obj = JsonParser.parseString(action.substring(8)).getAsJsonObject();
                boolean ok = FlowerConfig.updateFromJson(obj);
                say(p, ok ? "✦ 服务器配置已保存并生效。" : "⚠ 服务器配置保存失败。");
            } catch (RuntimeException e) {
                say(p, "⚠ 配置格式无效。");
            }
            return;
        }
        if (action.equals("clear-death")) {
            try {
                var book = TravelBook.get(p);
                book.remove("death");
                TravelBook.save(TravelBook.path(p), book);
                say(p, "已清除死亡地点");
            } catch (java.io.IOException | RuntimeException e) {
                say(p, "清除死亡地点失败");
            }
            return;
        }
        if (a.length == 2 && (a[0].equals("go") || a[0].equals("invite"))) {
            if (!cfg.allowPlayerTeleport && !p.hasPermissions(2)) {
                say(p, "服务器当前未开启玩家互传功能");
                return;
            }
            int cd = Math.max(20, cfg.cooldownTicks());
            if (tick - sends.getOrDefault(pid, -1000) < cd) return;
            sends.put(pid, tick);
            UUID id;
            try { id = UUID.fromString(a[1]); }
            catch (IllegalArgumentException e) { return; }
            var to = server.getPlayerList().getPlayer(id);
            if (to == null || to == p || to.isSpectator() || p.isSpectator()) { say(p, "目标玩家不可用"); return; }
            boolean invite = a[0].equals("invite");
            if (!invite && p.hasPermissions(2)) { travel(p, to); return; }
            long now = System.nanoTime();
            pruneExpired(now);
            requests.values().removeIf(r -> r.from.equals(pid) && r.to.equals(id));
            var req = new Request(pid, id, UUID.randomUUID(), now + 60_000_000_000L, invite);
            requests.put(req.token, req);
            var prompt = Component.literal(p.getGameProfile().getName() + (invite ? " 邀请你传送到 TA 身边（60 秒有效） " : " 想传送到你身边（60 秒有效） "));
            for (String verb : List.of("accept", "deny")) {
                prompt.append(Component.literal(verb.equals("accept") ? "[同意] " : "[拒绝]")
                    .withStyle(s -> s.withColor(verb.equals("accept") ? 0x72df97 : 0xf48484)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/flowertravel " + verb + " " + req.token))));
            }
            to.sendSystemMessage(prompt);
            pushPendingUpdate(to);
            say(p, "已向 " + to.getGameProfile().getName() + " 发出申请");
            return;
        }
        if (action.equals("sync")) {
            if (tick - reads.getOrDefault(pid, -100) < 10) return;
            reads.put(pid, tick);
            sendSync(p);
            return;
        }
        if (a.length != 5 || !a[0].equals("map") || tick - reads.getOrDefault(pid, -100) < 10) return;
        reads.put(pid, tick);
        double x, z, r;
        try { x = Integer.parseInt(a[2]); z = Integer.parseInt(a[3]); r = Math.clamp(Integer.parseInt(a[4]), 16, 30_000_000); }
        catch (NumberFormatException e) { return; }
        boolean showOthers = cfg.showOtherPlayersOnAtlas || p.hasPermissions(2);
        JsonArray pins = new JsonArray(), players = new JsonArray();
        for (var q : server.getPlayerList().getPlayers()) {
            if (q != p && (!showOthers || q.isSpectator())) continue;
            players.add(pin(q.getGameProfile().getName(), q.serverLevel().dimension().location().toString(), q.getBlockX(), q.getBlockZ(), q.getUUID().toString()));
        }
        var db = StoneStorage.get(server);
        var stones = new LinkedHashSet<>(db.personal(pid));
        stones.addAll(db.publicStones());
        int total = 0;
        for (var s : stones) {
            if (!StoneAccess.allowed(p, s)) continue;
            var l = s.location();
            if (!l.dimension().equals(a[1]) || Math.abs(l.x() - x) > r || Math.abs(l.z() - z) > r) continue;
            if (++total <= 120) pins.add(pin(s.name(), l.dimension(), l.x(), l.z(), s.id().toString()));
        }
        var data = new JsonObject();
        try {
            var book = TravelBook.get(p);
            if (book.has("death")) data.add("death", book.get("death"));
        } catch (java.io.IOException | RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("Failed to read travel book for {}", p.getGameProfile().getName(), e);
        }
        var nearby = StoneAccess.nearby(p);
        if (nearby != null) {
            var ns = new JsonObject();
            ns.addProperty("id", nearby.id().toString());
            ns.addProperty("name", nearby.name());
            data.add("nearbyStone", ns);
        }
        long now = System.nanoTime();
        pruneExpired(now);
        JsonArray pendingList = pendingJsonList(p, now);
        if (!pendingList.isEmpty()) data.add("pending", pendingList.get(0));
        data.add("pendingList", pendingList);
        boolean isOp = p.hasPermissions(2);
        if (isOp) data.add("config", FlowerConfig.toJson(cfg));
        data.add("stones", pins); data.add("players", players); data.add("markers", MapMarkers.visible(p, a[1], x, z, r));
        data.addProperty("more", total > 120); data.addProperty("op", isOp); data.addProperty("dimension", a[1]);
        ServerPlayNetworking.send(p, new StonePackets.Atlas(data.toString()));
    }
    private static JsonArray pendingJsonList(ServerPlayer target, long now) {
        var server = target.serverLevel().getServer();
        UUID pid = target.getUUID();
        JsonArray list = new JsonArray();
        for (var req : requests.values()) {
            if (req.to.equals(pid) && req.expires >= now) {
                var sender = server.getPlayerList().getPlayer(req.from);
                if (sender != null) {
                    var pr = new JsonObject();
                    pr.addProperty("token", req.token.toString());
                    pr.addProperty("from", sender.getGameProfile().getName());
                    pr.addProperty("fromId", sender.getUUID().toString());
                    pr.addProperty("invite", req.invite);
                    pr.addProperty("type", req.invite ? "invite_me" : "come_to_me");
                    pr.addProperty("remainingSeconds", Math.max(0, (int) ((req.expires - now + 999_999_999L) / 1_000_000_000L)));
                    list.add(pr);
                }
            }
        }
        return list;
    }
    private static void pushPendingUpdate(ServerPlayer target) {
        if (!ServerPlayNetworking.canSend(target, StonePackets.Atlas.TYPE)) return;
        long now = System.nanoTime();
        pruneExpired(now);
        JsonArray pendingList = pendingJsonList(target, now);
        var data = new JsonObject();
        data.addProperty("pendingUpdate", true);
        if (!pendingList.isEmpty()) data.add("pending", pendingList.get(0));
        data.add("pendingList", pendingList);
        ServerPlayNetworking.send(target, new StonePackets.Atlas(data.toString()));
    }
    private static void sendSync(ServerPlayer p) {
        if (!ServerPlayNetworking.canSend(p, StonePackets.Atlas.TYPE)) return;
        var server = p.serverLevel().getServer();
        var cfg = FlowerConfig.get();
        UUID pid = p.getUUID();
        var db = StoneStorage.get(server);
        var favs = StoneNetwork.favoriteIds(p);
        String playerDim = p.serverLevel().dimension().location().toString();

        JsonArray personal = new JsonArray();
        int count = 0;
        for (var s : db.personal(pid)) {
            if (!StoneAccess.allowed(p, s)) continue;
            if (++count > 300) break;
            personal.add(stoneEntry(p, s, favs, pid));
        }
        JsonArray pub = new JsonArray();
        count = 0;
        for (var s : db.publicStones()) {
            if (s.owner().equals(pid) || !StoneAccess.allowed(p, s)) continue;
            if (++count > 300) break;
            pub.add(stoneEntry(p, s, favs, pid));
        }

        boolean showOthers = cfg.showOtherPlayersOnAtlas || p.hasPermissions(2);
        JsonArray players = new JsonArray();
        for (var q : server.getPlayerList().getPlayers()) {
            if (q != p && (!showOthers || q.isSpectator())) continue;
            players.add(pin(q.getGameProfile().getName(), q.serverLevel().dimension().location().toString(), q.getBlockX(), q.getBlockZ(), q.getUUID().toString()));
        }

        var data = new JsonObject();
        data.addProperty("sync", true);
        data.addProperty("playerDim", playerDim);
        data.add("personalStones", personal);
        data.add("publicStones", pub);
        data.add("players", players);
        data.add("markers", MapMarkers.allVisible(p));

        try {
            var book = TravelBook.get(p);
            if (book.has("death") && book.get("death").isJsonObject()) data.add("death", book.get("death"));
        } catch (java.io.IOException | RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("Failed to read travel book for {}", p.getGameProfile().getName(), e);
        }

        // Nearest usable magic stone within 8 blocks (prefers owned if tied/present, or closest usable).
        StoneRegistry.Stone nearestUsable = null;
        double bestDist = Double.MAX_VALUE;
        var allVisible = new LinkedHashSet<>(db.personal(pid));
        allVisible.addAll(db.publicStones());
        for (var s : allVisible) {
            var l = s.location();
            if (!playerDim.equals(l.dimension())) continue;
            double d = p.distanceToSqr(l.x() + 0.5, l.y() + 0.5, l.z() + 0.5);
            if (d > 64.0) continue;
            var pos = new net.minecraft.core.BlockPos(l.x(), l.y(), l.z());
            if (StoneActions.source(p, pos) == null) continue;
            if (d < bestDist) {
                bestDist = d;
                nearestUsable = s;
            }
        }
        if (nearestUsable != null) {
            data.add("nearbyStone", stoneEntry(p, nearestUsable, favs, pid));
        }

        long now = System.nanoTime();
        pruneExpired(now);
        JsonArray pendingList = pendingJsonList(p, now);
        if (!pendingList.isEmpty()) data.add("pending", pendingList.get(0));
        data.add("pendingList", pendingList);

        ServerPlayNetworking.send(p, new StonePackets.Atlas(data.toString()));
    }
    private static JsonObject stoneEntry(ServerPlayer p, StoneRegistry.Stone s, Set<String> favs, UUID pid) {
        var l = s.location();
        var o = new JsonObject();
        o.addProperty("id", s.id().toString());
        o.addProperty("name", s.name());
        o.addProperty("dim", l.dimension());
        o.addProperty("x", l.x());
        o.addProperty("y", l.y());
        o.addProperty("z", l.z());
        o.addProperty("fav", favs.contains(s.id().toString()));
        o.addProperty("shared", s.shared());
        o.addProperty("mine", s.owner().equals(pid));
        o.addProperty("status", StoneActions.status(p, s));
        return o;
    }
    private static JsonObject pin(String name, String dim, int x, int z, String id) {
        var o = new JsonObject();
        o.addProperty("name", name); o.addProperty("dim", dim); o.addProperty("x", x); o.addProperty("z", z); o.addProperty("id", id);
        return o;
    }
}
