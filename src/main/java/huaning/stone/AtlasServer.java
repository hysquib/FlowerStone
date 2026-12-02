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
    }
    private static void say(ServerPlayer p, String s) { p.sendSystemMessage(Component.literal(s)); }
    private static void travel(ServerPlayer from, ServerPlayer to) {
        var world = to.serverLevel();
        if (!to.isAlive() || !from.isAlive() || from.isSpectator() || from.isPassenger() || to.isSpectator()
                || !world.getWorldBorder().isWithinBounds(to.blockPosition())) {
            say(from, "当前无法传送");
            return;
        }
        var targetPos = to.blockPosition();
        double tx = to.getX(), ty = to.getY(), tz = to.getZ();
        boolean adjusted = false;
        if (!isSafePlayerPos(world, targetPos, to.onGround())) {
            var safe = findSafeSpot(world, targetPos);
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
        if (from.teleportTo(world, tx, ty, tz, Set.of(), from.getYRot(), from.getXRot())) {
            from.fallDistance = 0;
            say(from, (adjusted ? "目标位置较危险，已微调至安全位置 · " : "") + "已传送到 " + to.getGameProfile().getName());
            say(to, from.getGameProfile().getName() + " 已传送到你身边");
        }
    }
    private static boolean isSafePlayerPos(net.minecraft.server.level.ServerLevel world, net.minecraft.core.BlockPos pos, boolean onGround) {
        if (!world.isInWorldBounds(pos) || !world.getWorldBorder().isWithinBounds(pos)) return false;
        if (isHazard(world, pos) || isHazard(world, pos.above()) || isLava(world, pos.below())) return false;
        if (onGround) return true;
        return !world.getBlockState(pos.below()).getCollisionShape(world, pos.below()).isEmpty()
                || !world.getBlockState(pos.below(2)).getCollisionShape(world, pos.below(2)).isEmpty();
    }
    private static net.minecraft.core.BlockPos findSafeSpot(net.minecraft.server.level.ServerLevel world, net.minecraft.core.BlockPos center) {
        net.minecraft.core.BlockPos best = null;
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
    private static boolean isLava(net.minecraft.server.level.ServerLevel world, net.minecraft.core.BlockPos pos) {
        return world.getFluidState(pos).is(net.minecraft.tags.FluidTags.LAVA);
    }
    private static boolean isHazard(net.minecraft.server.level.ServerLevel world, net.minecraft.core.BlockPos pos) {
        var state = world.getBlockState(pos);
        return isLava(world, pos)
                || state.is(net.minecraft.world.level.block.Blocks.FIRE)
                || state.is(net.minecraft.world.level.block.Blocks.SOUL_FIRE)
                || state.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK);
    }
    private static void handle(ServerPlayer p, String action) {
        var server = p.serverLevel().getServer();
        int tick = server.getTickCount();
        UUID pid = p.getUUID();
        String[] a = action.split(" ", -1);
        if (action.startsWith("mark ")) {
            if (tick - sends.getOrDefault(pid, -100) < 5) return;
            sends.put(pid, tick);
            MapMarkers.change(p, action.substring(5));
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
            if (tick - sends.getOrDefault(pid, -100) < 40) return;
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
            say(p, "已向 " + to.getGameProfile().getName() + " 发出申请");
            return;
        }
        if (a.length != 5 || !a[0].equals("map") || tick - reads.getOrDefault(pid, -100) < 10) return;
        reads.put(pid, tick);
        double x, z, r;
        try { x = Integer.parseInt(a[2]); z = Integer.parseInt(a[3]); r = Math.clamp(Integer.parseInt(a[4]), 16, 30_000_000); }
        catch (NumberFormatException e) { return; }
        JsonArray pins = new JsonArray(), players = new JsonArray();
        for (var q : server.getPlayerList().getPlayers()) {
            if (q.isSpectator() && q != p) continue;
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
        data.add("stones", pins); data.add("players", players); data.add("markers", MapMarkers.visible(p, a[1], x, z, r));
        data.addProperty("more", total > 120); data.addProperty("op", p.hasPermissions(2)); data.addProperty("dimension", a[1]);
        ServerPlayNetworking.send(p, new StonePackets.Atlas(data.toString()));
    }
    private static JsonObject pin(String name, String dim, int x, int z, String id) {
        var o = new JsonObject();
        o.addProperty("name", name); o.addProperty("dim", dim); o.addProperty("x", x); o.addProperty("z", z); o.addProperty("id", id);
        return o;
    }
}
