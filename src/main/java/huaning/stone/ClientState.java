package huaning.stone;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * Client-side perception cache and native packet dispatcher for {@link huaning.stone.api.FlowerStoneClientApi}.
 * Internal to FlowerStone; external callers should use {@code huaning.stone.api.FlowerStoneClientApi}.
 */
public final class ClientState {
    private static final long SYNC_MIN_INTERVAL_MS = 500L;
    private static final double MAX_USE_DIST_SQR = 64.0;
    private static final Set<String> MARKER_ICONS = Set.of("◆", "⌂", "✿", "★");

    private record PendingRequest(String token, String from, String fromId, boolean invite, long expiresAtMs) {
        JsonObject toJson(long nowMs) {
            int rem = Math.max(0, (int) ((expiresAtMs - nowMs + 999L) / 1000L));
            var o = new JsonObject();
            o.addProperty("token", token);
            o.addProperty("from", from);
            o.addProperty("fromId", fromId);
            o.addProperty("invite", invite);
            o.addProperty("type", invite ? "invite_me" : "come_to_me");
            o.addProperty("remainingSeconds", rem);
            return o;
        }
    }

    public static final ClientState INSTANCE = new ClientState();

    private final Object lock = new Object();
    private final CopyOnWriteArrayList<Consumer<String>> pendingListeners = new CopyOnWriteArrayList<>();
    private JsonArray personalStones = new JsonArray();
    private JsonArray publicStones = new JsonArray();
    private final List<PendingRequest> pendingRequests = new ArrayList<>();
    private JsonObject deathPoint;
    private JsonArray markers = new JsonArray();
    private JsonArray onlinePlayers = new JsonArray();
    private JsonObject nearbyStone;
    private JsonObject lastMenu;
    private long lastSyncMillis;
    private long lastSyncRequestMillis;
    private long pendingSeq;
    private static volatile boolean needsInitialSync;

    ClientState() {}

    static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            INSTANCE.reset();
            needsInitialSync = true;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            needsInitialSync = false;
            INSTANCE.reset();
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (needsInitialSync && mc.player != null && mc.level != null
                    && ClientPlayNetworking.canSend(StonePackets.AtlasAction.TYPE)) {
                needsInitialSync = false;
                requestSync();
            }
        });
    }

    public void reset() {
        synchronized (lock) {
            personalStones = new JsonArray();
            publicStones = new JsonArray();
            pendingRequests.clear();
            deathPoint = null;
            markers = new JsonArray();
            onlinePlayers = new JsonArray();
            nearbyStone = null;
            lastMenu = null;
            lastSyncMillis = 0L;
            lastSyncRequestMillis = 0L;
        }
    }

    public void addPendingListener(Consumer<String> listener) {
        if (listener != null) pendingListeners.addIfAbsent(listener);
    }

    public void removePendingListener(Consumer<String> listener) {
        if (listener != null) pendingListeners.remove(listener);
    }

    void onAtlas(JsonObject reply) {
        onAtlas(reply, System.currentTimeMillis());
    }

    void onAtlas(JsonObject reply, long nowMs) {
        if (reply == null) return;
        List<String> newlyArrived = List.of();
        synchronized (lock) {
            boolean hasPendingField = reply.has("pendingUpdate") || reply.has("pendingList") || reply.has("pending")
                    || reply.has("sync") || reply.has("dimension");
            if (hasPendingField) {
                newlyArrived = updatePendingLocked(reply, nowMs);
            }
            boolean isSync = reply.has("sync") && reply.get("sync").getAsBoolean();
            boolean isMap = reply.has("dimension");
            if (isSync) {
                if (reply.has("personalStones") && reply.get("personalStones").isJsonArray()) {
                    personalStones = reply.getAsJsonArray("personalStones").deepCopy();
                }
                if (reply.has("publicStones") && reply.get("publicStones").isJsonArray()) {
                    publicStones = reply.getAsJsonArray("publicStones").deepCopy();
                }
                if (reply.has("markers") && reply.get("markers").isJsonArray()) {
                    markers = reply.getAsJsonArray("markers").deepCopy();
                }
                if (reply.has("players") && reply.get("players").isJsonArray()) {
                    onlinePlayers = reply.getAsJsonArray("players").deepCopy();
                }
                deathPoint = reply.has("death") && reply.get("death").isJsonObject()
                        ? reply.getAsJsonObject("death").deepCopy() : null;
                nearbyStone = reply.has("nearbyStone") && reply.get("nearbyStone").isJsonObject()
                        ? reply.getAsJsonObject("nearbyStone").deepCopy() : null;
                lastSyncMillis = nowMs;
            } else if (isMap) {
                if (reply.has("markers") && reply.get("markers").isJsonArray()) {
                    markers = reply.getAsJsonArray("markers").deepCopy();
                }
                if (reply.has("players") && reply.get("players").isJsonArray()) {
                    onlinePlayers = reply.getAsJsonArray("players").deepCopy();
                }
                deathPoint = reply.has("death") && reply.get("death").isJsonObject()
                        ? reply.getAsJsonObject("death").deepCopy() : null;
                lastSyncMillis = nowMs;
            }
        }
        for (String payload : newlyArrived) {
            for (var listener : pendingListeners) {
                try { listener.accept(payload); }
                catch (RuntimeException ignored) { }
            }
        }
    }

    private List<String> updatePendingLocked(JsonObject reply, long nowMs) {
        Set<String> oldTokens = new HashSet<>();
        for (var pr : pendingRequests) {
            if (pr.expiresAtMs > nowMs) oldTokens.add(pr.token);
        }
        List<PendingRequest> next = new ArrayList<>();
        if (reply.has("pendingList") && reply.get("pendingList").isJsonArray()) {
            for (JsonElement el : reply.getAsJsonArray("pendingList")) {
                if (!el.isJsonObject()) continue;
                PendingRequest pr = parsePending(el.getAsJsonObject(), nowMs);
                if (pr != null) next.add(pr);
            }
        } else if (reply.has("pending") && reply.get("pending").isJsonObject()) {
            PendingRequest pr = parsePending(reply.getAsJsonObject("pending"), nowMs);
            if (pr != null) next.add(pr);
        }
        pendingRequests.clear();
        pendingRequests.addAll(next);

        List<String> newlyArrived = new ArrayList<>();
        for (var pr : next) {
            if (!oldTokens.contains(pr.token)) {
                pendingSeq++;
                newlyArrived.add(pr.toJson(nowMs).toString());
            }
        }
        return newlyArrived;
    }

    private static PendingRequest parsePending(JsonObject o, long nowMs) {
        if (!o.has("token") || !o.has("from")) return null;
        String token = o.get("token").getAsString();
        String from = o.get("from").getAsString();
        String fromId = o.has("fromId") ? o.get("fromId").getAsString() : "";
        boolean invite = o.has("invite") && o.get("invite").getAsBoolean();
        int remSec = o.has("remainingSeconds") ? Math.max(0, o.get("remainingSeconds").getAsInt()) : 60;
        if (remSec <= 0) return null;
        return new PendingRequest(token, from, fromId, invite, nowMs + remSec * 1000L);
    }

    void onMenu(JsonObject menu) {
        if (menu == null) return;
        synchronized (lock) {
            lastMenu = menu.deepCopy();
            if (menu.has("sourceId") && menu.has("name") && menu.has("dim")
                    && menu.has("x") && menu.has("y") && menu.has("z")) {
                String sourceId = menu.get("sourceId").getAsString();
                String name = menu.get("name").getAsString();
                boolean owner = menu.has("owner") && menu.get("owner").getAsBoolean();
                boolean shared = menu.has("shared") && menu.get("shared").getAsBoolean();
                var ns = new JsonObject();
                ns.addProperty("id", sourceId);
                ns.addProperty("name", name);
                ns.addProperty("dim", menu.get("dim").getAsString());
                ns.addProperty("x", menu.get("x").getAsInt());
                ns.addProperty("y", menu.get("y").getAsInt());
                ns.addProperty("z", menu.get("z").getAsInt());
                ns.addProperty("shared", shared);
                ns.addProperty("mine", owner);
                nearbyStone = ns;

                for (JsonElement el : personalStones) {
                    if (!el.isJsonObject()) continue;
                    JsonObject stone = el.getAsJsonObject();
                    if (stone.has("id") && sourceId.equals(stone.get("id").getAsString())) {
                        stone.addProperty("name", name);
                        stone.addProperty("shared", shared);
                    }
                }
            }
        }
    }

    void clearPending(String token) {
        synchronized (lock) {
            if (token == null) pendingRequests.clear();
            else pendingRequests.removeIf(p -> p.token.equals(token));
        }
    }

    void clearDeath() {
        synchronized (lock) {
            deathPoint = null;
        }
    }

    public long getLastSyncMillis() {
        synchronized (lock) { return lastSyncMillis; }
    }

    public long getPendingSeq() {
        synchronized (lock) { return pendingSeq; }
    }

    public boolean hasPendingRequest() {
        return hasPendingRequest(System.currentTimeMillis());
    }

    boolean hasPendingRequest(long nowMs) {
        synchronized (lock) {
            pendingRequests.removeIf(p -> p.expiresAtMs <= nowMs);
            return !pendingRequests.isEmpty();
        }
    }

    public JsonArray getPersonalStones() {
        synchronized (lock) { return personalStones.deepCopy(); }
    }

    public JsonArray getPublicStones() {
        synchronized (lock) { return publicStones.deepCopy(); }
    }

    public JsonArray getPendingRequests() {
        return getPendingRequests(System.currentTimeMillis());
    }

    JsonArray getPendingRequests(long nowMs) {
        synchronized (lock) {
            pendingRequests.removeIf(p -> p.expiresAtMs <= nowMs);
            JsonArray arr = new JsonArray();
            for (var pr : pendingRequests) arr.add(pr.toJson(nowMs));
            return arr;
        }
    }

    public JsonObject getDeathPoint() {
        synchronized (lock) { return deathPoint != null ? deathPoint.deepCopy() : null; }
    }

    public JsonArray getMarkers() {
        synchronized (lock) { return markers.deepCopy(); }
    }

    public JsonArray getOnlinePlayers() {
        synchronized (lock) { return onlinePlayers.deepCopy(); }
    }

    public JsonObject getNearbyStone() {
        synchronized (lock) { return nearbyStone != null ? nearbyStone.deepCopy() : null; }
    }

    JsonObject buildState(boolean available, JsonObject navJson, long nowMs) {
        synchronized (lock) {
            pendingRequests.removeIf(p -> p.expiresAtMs <= nowMs);
            var root = new JsonObject();
            root.addProperty("apiVersion", 1);
            root.addProperty("available", available);
            root.addProperty("lastSyncMillis", lastSyncMillis);
            root.addProperty("pendingSeq", pendingSeq);
            root.add("personalStones", personalStones.deepCopy());
            root.add("publicStones", publicStones.deepCopy());
            JsonArray pArr = new JsonArray();
            for (var pr : pendingRequests) pArr.add(pr.toJson(nowMs));
            if (!pArr.isEmpty()) root.add("pending", pArr.get(0));
            else root.add("pending", com.google.gson.JsonNull.INSTANCE);
            root.add("pendingRequests", pArr);
            root.add("deathPoint", deathPoint != null ? deathPoint.deepCopy() : com.google.gson.JsonNull.INSTANCE);
            root.add("markers", markers.deepCopy());
            root.add("navigation", navJson != null ? navJson : new JsonObject());
            root.add("nearbyStone", nearbyStone != null ? nearbyStone.deepCopy() : com.google.gson.JsonNull.INSTANCE);
            root.add("onlinePlayers", onlinePlayers.deepCopy());
            if (lastMenu != null) root.add("lastMenu", lastMenu.deepCopy());
            return root;
        }
    }

    String resolveStoneId(String idOrName) {
        if (idOrName == null) return null;
        String q = idOrName.strip();
        if (q.isEmpty()) return null;
        if (isUuid(q)) return q;
        String lower = q.toLowerCase(Locale.ROOT);
        synchronized (lock) {
            String found = findStoneIdIn(personalStones, q, lower);
            if (found != null) return found;
            return findStoneIdIn(publicStones, q, lower);
        }
    }

    private static String findStoneIdIn(JsonArray list, String exact, String lower) {
        String ciExact = null;
        String contains = null;
        for (JsonElement el : list) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            if (!o.has("id") || !o.has("name")) continue;
            String id = o.get("id").getAsString();
            String name = o.get("name").getAsString();
            String plain = PlaceIcons.plain(name);
            if (name.equals(exact) || plain.equals(exact)) return id;
            if (ciExact == null && (name.equalsIgnoreCase(exact) || plain.equalsIgnoreCase(exact))) ciExact = id;
            if (contains == null && (name.toLowerCase(Locale.ROOT).contains(lower) || plain.toLowerCase(Locale.ROOT).contains(lower))) contains = id;
        }
        return ciExact != null ? ciExact : contains;
    }

    String resolveStoneIcon(String stoneId) {
        synchronized (lock) {
            if (nearbyStone != null && nearbyStone.has("id") && stoneId.equals(nearbyStone.get("id").getAsString()) && nearbyStone.has("name")) {
                return PlaceIcons.icon(nearbyStone.get("name").getAsString());
            }
            for (JsonElement el : personalStones) {
                if (!el.isJsonObject()) continue;
                JsonObject o = el.getAsJsonObject();
                if (o.has("id") && stoneId.equals(o.get("id").getAsString()) && o.has("name")) {
                    return PlaceIcons.icon(o.get("name").getAsString());
                }
            }
        }
        return "✦";
    }

    String resolveMarkerId(String idOrName) {
        if (idOrName == null) return null;
        String q = idOrName.strip();
        if (q.isEmpty()) return null;
        if (isUuid(q)) return q;
        synchronized (lock) {
            String ciMatch = null;
            for (JsonElement el : markers) {
                if (!el.isJsonObject()) continue;
                JsonObject o = el.getAsJsonObject();
                if (!o.has("id") || !o.has("name")) continue;
                if (o.has("mine") && !o.get("mine").getAsBoolean()) continue;
                String name = o.get("name").getAsString();
                if (name.equals(q)) return o.get("id").getAsString();
                if (ciMatch == null && name.equalsIgnoreCase(q)) ciMatch = o.get("id").getAsString();
            }
            return ciMatch;
        }
    }

    String resolvePlayerIdFromCache(String uuidOrName) {
        if (uuidOrName == null) return null;
        String q = uuidOrName.strip();
        if (q.isEmpty()) return null;
        if (isUuid(q)) return q;
        synchronized (lock) {
            String ciMatch = null;
            for (JsonElement el : onlinePlayers) {
                if (!el.isJsonObject()) continue;
                JsonObject o = el.getAsJsonObject();
                if (!o.has("id") || !o.has("name")) continue;
                String name = o.get("name").getAsString();
                if (name.equals(q)) return o.get("id").getAsString();
                if (ciMatch == null && name.equalsIgnoreCase(q)) ciMatch = o.get("id").getAsString();
            }
            return ciMatch;
        }
    }

    JsonObject findNearbyOwnedStone(String playerDim, double px, double py, double pz) {
        if (playerDim == null) return null;
        synchronized (lock) {
            if (nearbyStone != null && nearbyStone.has("mine") && nearbyStone.get("mine").getAsBoolean()
                    && matchesNearby(nearbyStone, playerDim, px, py, pz)) {
                return nearbyStone.deepCopy();
            }
            if (lastMenu != null && lastMenu.has("owner") && lastMenu.get("owner").getAsBoolean()
                    && lastMenu.has("sourceId") && matchesNearby(lastMenu, playerDim, px, py, pz)) {
                var o = new JsonObject();
                o.addProperty("id", lastMenu.get("sourceId").getAsString());
                o.addProperty("name", lastMenu.has("name") ? lastMenu.get("name").getAsString() : "");
                o.addProperty("dim", lastMenu.get("dim").getAsString());
                o.addProperty("x", lastMenu.get("x").getAsInt());
                o.addProperty("y", lastMenu.get("y").getAsInt());
                o.addProperty("z", lastMenu.get("z").getAsInt());
                return o;
            }
            JsonObject best = null;
            double bestDist = Double.MAX_VALUE;
            for (JsonElement el : personalStones) {
                if (!el.isJsonObject()) continue;
                JsonObject o = el.getAsJsonObject();
                if (!o.has("mine") || !o.get("mine").getAsBoolean()) continue;
                if (!o.has("dim") || !playerDim.equals(o.get("dim").getAsString())) continue;
                if (!o.has("x") || !o.has("y") || !o.has("z")) continue;
                double d = distSqr(px, py, pz, o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt());
                if (d <= MAX_USE_DIST_SQR && d < bestDist) {
                    bestDist = d;
                    best = o;
                }
            }
            return best != null ? best.deepCopy() : null;
        }
    }

    private static boolean matchesNearby(JsonObject o, String dim, double px, double py, double pz) {
        if (!o.has("dim") || !dim.equals(o.get("dim").getAsString())) return false;
        if (!o.has("x") || !o.has("y") || !o.has("z")) return false;
        return distSqr(px, py, pz, o.get("x").getAsInt(), o.get("y").getAsInt(), o.get("z").getAsInt()) <= MAX_USE_DIST_SQR;
    }

    private static double distSqr(double px, double py, double pz, int bx, int by, int bz) {
        double dx = px - (bx + 0.5), dy = py - (by + 0.5), dz = pz - (bz + 0.5);
        return dx * dx + dy * dy + dz * dz;
    }

    private static boolean isUuid(String s) {
        try { UUID.fromString(s); return true; }
        catch (IllegalArgumentException e) { return false; }
    }

    // ---- Live Minecraft Client Operations (all strictly use native StonePackets) ----

    public static boolean isAvailable() {
        var mc = Minecraft.getInstance();
        return mc != null && mc.player != null && mc.level != null
                && ClientPlayNetworking.canSend(StonePackets.AtlasAction.TYPE);
    }

    public static boolean requestSync() {
        if (!isAvailable()) return false;
        long now = System.currentTimeMillis();
        synchronized (INSTANCE.lock) {
            if (now - INSTANCE.lastSyncRequestMillis < SYNC_MIN_INTERVAL_MS) return false;
            INSTANCE.lastSyncRequestMillis = now;
        }
        runOnClient(() -> {
            if (ClientPlayNetworking.canSend(StonePackets.AtlasAction.TYPE)) {
                ClientPlayNetworking.send(new StonePackets.AtlasAction("sync"));
            }
        });
        return true;
    }

    public static JsonObject buildNavigationJson() {
        var nav = new JsonObject();
        boolean active = Navigation.active();
        nav.addProperty("active", active);
        if (!active) return nav;
        String dim = Navigation.goalDim();
        int gx = Navigation.goalX();
        int gz = Navigation.goalZ();
        nav.addProperty("dim", dim != null ? dim : "");
        nav.addProperty("x", gx);
        nav.addProperty("z", gz);
        nav.addProperty("name", Navigation.goalName() != null ? Navigation.goalName() : "");
        var mc = Minecraft.getInstance();
        if (mc != null && mc.player != null && mc.level != null
                && dim != null && dim.equals(mc.level.dimension().location().toString())) {
            double dist = Math.hypot(gx + 0.5 - mc.player.getX(), gz + 0.5 - mc.player.getZ());
            nav.addProperty("distance", Math.round(dist));
        }
        return nav;
    }

    public static String getStateJson() {
        return INSTANCE.buildState(isAvailable(), buildNavigationJson(), System.currentTimeMillis()).toString();
    }

    public static boolean isNavigating() {
        return Navigation.active();
    }

    public static boolean startNavigation(String dim, int x, int z, String name) {
        if (dim == null || dim.isBlank() || name == null || name.isBlank()) return false;
        runOnClient(() -> Navigation.start(dim.strip(), x, z, name.strip()));
        return true;
    }

    public static boolean stopNavigation() {
        if (!Navigation.active()) return false;
        runOnClient(Navigation::stop);
        return true;
    }

    public static boolean navigateToDeathPoint() {
        JsonObject death = INSTANCE.getDeathPoint();
        if (death == null || !death.has("dim") || !death.has("x") || !death.has("z")) return false;
        return startNavigation(death.get("dim").getAsString(), death.get("x").getAsInt(), death.get("z").getAsInt(), "✝ 上次死亡点");
    }

    public static boolean clearDeathPoint() {
        if (!isAvailable()) return false;
        INSTANCE.clearDeath();
        runOnClient(() -> {
            if (ClientPlayNetworking.canSend(StonePackets.AtlasAction.TYPE)) {
                ClientPlayNetworking.send(new StonePackets.AtlasAction("clear-death"));
            }
        });
        return true;
    }

    public static boolean renameStone(String stoneId, String newName, String icon) {
        if (!isAvailable() || stoneId == null || !isUuid(stoneId.strip()) || newName == null) return false;
        String trimmed = newName.strip();
        if (trimmed.isEmpty() || trimmed.length() > 30) return false;
        String id = stoneId.strip();
        String resolvedIcon = (icon != null && PlaceIcons.ALL.contains(icon.strip()))
                ? icon.strip() : INSTANCE.resolveStoneIcon(id);
        var q = new JsonObject();
        q.addProperty("op", "rename");
        q.addProperty("id", id);
        q.addProperty("name", trimmed);
        q.addProperty("icon", resolvedIcon);
        String payload = q.toString();
        runOnClient(() -> {
            if (ClientPlayNetworking.canSend(StonePackets.Place.TYPE)) {
                ClientPlayNetworking.send(new StonePackets.Place(payload));
            }
        });
        return true;
    }

    public static boolean renameNearbyStone(String newName, String icon) {
        var mc = Minecraft.getInstance();
        if (!isAvailable() || mc.player == null || mc.level == null) return false;
        String dim = mc.level.dimension().location().toString();
        JsonObject owned = INSTANCE.findNearbyOwnedStone(dim, mc.player.getX(), mc.player.getY(), mc.player.getZ());
        if (owned == null || !owned.has("id")) return false;
        return renameStone(owned.get("id").getAsString(), newName, icon);
    }

    public static boolean setStoneShared(int x, int y, int z, boolean shared) {
        if (!isAvailable()) return false;
        String value = "share|" + x + "|" + y + "|" + z + "|" + shared;
        runOnClient(() -> {
            if (ClientPlayNetworking.canSend(StonePackets.Action.TYPE)) {
                ClientPlayNetworking.send(new StonePackets.Action(value));
            }
        });
        return true;
    }

    public static boolean setNearbyStoneShared(boolean shared) {
        var mc = Minecraft.getInstance();
        if (!isAvailable() || mc.player == null || mc.level == null) return false;
        String dim = mc.level.dimension().location().toString();
        JsonObject owned = INSTANCE.findNearbyOwnedStone(dim, mc.player.getX(), mc.player.getY(), mc.player.getZ());
        if (owned == null) return false;
        return setStoneShared(owned.get("x").getAsInt(), owned.get("y").getAsInt(), owned.get("z").getAsInt(), shared);
    }

    public static boolean travel(int sourceX, int sourceY, int sourceZ, String targetIdOrName) {
        if (!isAvailable()) return false;
        String targetId = INSTANCE.resolveStoneId(targetIdOrName);
        if (targetId == null) return false;
        String value = "travel|" + sourceX + "|" + sourceY + "|" + sourceZ + "|" + targetId;
        runOnClient(() -> {
            if (ClientPlayNetworking.canSend(StonePackets.Action.TYPE)) {
                ClientPlayNetworking.send(new StonePackets.Action(value));
            }
        });
        return true;
    }

    public static boolean travelFromNearbyStone(String targetIdOrName) {
        var mc = Minecraft.getInstance();
        if (!isAvailable() || mc.player == null || mc.level == null) return false;
        String targetId = INSTANCE.resolveStoneId(targetIdOrName);
        if (targetId == null) return false;
        BlockPos sourcePos = findNearestMagicStoneBlock(mc);
        if (sourcePos == null) return false;
        return travel(sourcePos.getX(), sourcePos.getY(), sourcePos.getZ(), targetId);
    }

    private static BlockPos findNearestMagicStoneBlock(Minecraft mc) {
        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null) return null;
        String dim = level.dimension().location().toString();
        // Fast path: check cached nearbyStone if still intact and within 8 blocks.
        JsonObject cached = INSTANCE.getNearbyStone();
        if (cached != null && cached.has("dim") && dim.equals(cached.get("dim").getAsString())
                && cached.has("x") && cached.has("y") && cached.has("z")) {
            BlockPos p = new BlockPos(cached.get("x").getAsInt(), cached.get("y").getAsInt(), cached.get("z").getAsInt());
            if (player.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5) <= MAX_USE_DIST_SQR
                    && level.getBlockState(p).is(FlowerStone.MAGIC_STONE)) {
                return p;
            }
        }
        // Scan client-loaded blocks within 8 blocks of the player.
        BlockPos origin = player.blockPosition();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -8; dx <= 8; dx++) {
            for (int dy = -8; dy <= 8; dy++) {
                for (int dz = -8; dz <= 8; dz++) {
                    BlockPos p = origin.offset(dx, dy, dz);
                    double d = player.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
                    if (d > MAX_USE_DIST_SQR || d >= bestDist) continue;
                    if (level.getBlockState(p).is(FlowerStone.MAGIC_STONE)) {
                        bestDist = d;
                        best = p;
                    }
                }
            }
        }
        return best;
    }

    public static boolean acceptTravelRequest(String token) {
        return decideTravelRequest("travel-accept", token);
    }

    public static boolean denyTravelRequest(String token) {
        return decideTravelRequest("travel-deny", token);
    }

    private static boolean decideTravelRequest(String verb, String token) {
        if (!isAvailable()) return false;
        String resolved = token != null ? token.strip() : null;
        if (resolved == null || resolved.isEmpty()) {
            JsonArray pending = INSTANCE.getPendingRequests();
            if (pending.isEmpty()) return false;
            resolved = pending.get(0).getAsJsonObject().get("token").getAsString();
        }
        if (!isUuid(resolved)) return false;
        final String tok = resolved;
        INSTANCE.clearPending(tok);
        runOnClient(() -> {
            if (ClientPlayNetworking.canSend(StonePackets.AtlasAction.TYPE)) {
                ClientPlayNetworking.send(new StonePackets.AtlasAction(verb + " " + tok));
            }
        });
        return true;
    }

    public static boolean requestGoToPlayer(String playerUuidOrName) {
        return sendPlayerTravel("go", playerUuidOrName);
    }

    public static boolean requestInvitePlayer(String playerUuidOrName) {
        return sendPlayerTravel("invite", playerUuidOrName);
    }

    private static boolean sendPlayerTravel(String verb, String playerUuidOrName) {
        if (!isAvailable() || playerUuidOrName == null || playerUuidOrName.isBlank()) return false;
        String uuid = resolveOnlinePlayerUuid(playerUuidOrName);
        if (uuid == null) return false;
        runOnClient(() -> {
            if (ClientPlayNetworking.canSend(StonePackets.AtlasAction.TYPE)) {
                ClientPlayNetworking.send(new StonePackets.AtlasAction(verb + " " + uuid));
            }
        });
        return true;
    }

    private static String resolveOnlinePlayerUuid(String uuidOrName) {
        String cached = INSTANCE.resolvePlayerIdFromCache(uuidOrName);
        if (cached != null) return cached;
        var mc = Minecraft.getInstance();
        if (mc == null || mc.getConnection() == null) return null;
        String q = uuidOrName.strip();
        String ciMatch = null;
        for (var info : mc.getConnection().getOnlinePlayers()) {
            String name = info.getProfile().getName();
            if (name.equals(q)) return info.getProfile().getId().toString();
            if (ciMatch == null && name.equalsIgnoreCase(q)) ciMatch = info.getProfile().getId().toString();
        }
        return ciMatch;
    }

    public static boolean teleportBack() {
        if (!isAvailable()) return false;
        runOnClient(() -> {
            if (ClientPlayNetworking.canSend(StonePackets.AtlasAction.TYPE)) {
                ClientPlayNetworking.send(new StonePackets.AtlasAction("back"));
            }
        });
        return true;
    }

    public static boolean addMarker(String name, String icon, boolean shared) {
        var mc = Minecraft.getInstance();
        if (!isAvailable() || mc.player == null || mc.level == null) return false;
        String dim = mc.level.dimension().location().toString();
        return addMarkerAt(dim, mc.player.getBlockX(), mc.player.getBlockZ(), name, icon, shared);
    }

    public static boolean addMarkerAt(String dim, int x, int z, String name, String icon, boolean shared) {
        if (!isAvailable() || dim == null || dim.isBlank() || name == null) return false;
        String cleanName = name.strip();
        if (cleanName.isEmpty() || cleanName.length() > 24) return false;
        String resolvedIcon = (icon != null && MARKER_ICONS.contains(icon.strip())) ? icon.strip() : "◆";
        var q = new JsonObject();
        q.addProperty("op", "add");
        q.addProperty("dim", dim.strip());
        q.addProperty("x", x);
        q.addProperty("z", z);
        q.addProperty("name", cleanName);
        q.addProperty("icon", resolvedIcon);
        q.addProperty("shared", shared);
        String msg = "mark " + q;
        runOnClient(() -> {
            if (ClientPlayNetworking.canSend(StonePackets.AtlasAction.TYPE)) {
                ClientPlayNetworking.send(new StonePackets.AtlasAction(msg));
            }
        });
        return true;
    }

    public static boolean editMarker(String markerIdOrName, String name, String icon, boolean shared) {
        if (!isAvailable() || name == null) return false;
        String id = INSTANCE.resolveMarkerId(markerIdOrName);
        if (id == null) return false;
        String cleanName = name.strip();
        if (cleanName.isEmpty() || cleanName.length() > 24) return false;
        String resolvedIcon = (icon != null && MARKER_ICONS.contains(icon.strip())) ? icon.strip() : "◆";
        var q = new JsonObject();
        q.addProperty("op", "edit");
        q.addProperty("id", id);
        q.addProperty("name", cleanName);
        q.addProperty("icon", resolvedIcon);
        q.addProperty("shared", shared);
        String msg = "mark " + q;
        runOnClient(() -> {
            if (ClientPlayNetworking.canSend(StonePackets.AtlasAction.TYPE)) {
                ClientPlayNetworking.send(new StonePackets.AtlasAction(msg));
            }
        });
        return true;
    }

    public static boolean removeMarker(String markerIdOrName) {
        if (!isAvailable()) return false;
        String id = INSTANCE.resolveMarkerId(markerIdOrName);
        if (id == null) return false;
        var q = new JsonObject();
        q.addProperty("op", "remove");
        q.addProperty("id", id);
        String msg = "mark " + q;
        runOnClient(() -> {
            if (ClientPlayNetworking.canSend(StonePackets.AtlasAction.TYPE)) {
                ClientPlayNetworking.send(new StonePackets.AtlasAction(msg));
            }
        });
        return true;
    }

    public static boolean closeFlowerStoneScreen() {
        var mc = Minecraft.getInstance();
        if (mc == null || mc.screen == null) return false;
        String cls = mc.screen.getClass().getName();
        if (!cls.startsWith("huaning.stone.")) return false;
        runOnClient(() -> {
            if (mc.screen != null && mc.screen.getClass().getName().startsWith("huaning.stone.")) {
                mc.setScreen(null);
            }
        });
        return true;
    }

    private static void runOnClient(Runnable task) {
        var mc = Minecraft.getInstance();
        if (mc == null) return;
        if (mc.isSameThread()) task.run();
        else mc.execute(task);
    }
}
