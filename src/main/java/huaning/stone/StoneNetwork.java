package huaning.stone;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

final class StoneNetwork {
    private static final Map<UUID, Integer> LAST_ACTION = new HashMap<>();
    private static final Map<UUID, int[]> LAST_VIEW = new HashMap<>();
    private static final Map<UUID, String> LAST_SEARCH = new HashMap<>();
    private StoneNetwork() {}
    static void init() {
        Places.init();
        StoneRitual.init();
        PayloadTypeRegistry.playS2C().register(StonePackets.Menu.TYPE, StonePackets.Menu.CODEC);
        PayloadTypeRegistry.playC2S().register(StonePackets.Action.TYPE, StonePackets.Action.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(StonePackets.Action.TYPE, (payload, context) -> {
            context.server().execute(() -> handle(context.player(), payload.value()));
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID id = handler.player.getUUID();
            LAST_ACTION.remove(id);
            LAST_VIEW.remove(id);
            LAST_SEARCH.remove(id);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            LAST_ACTION.clear();
            LAST_VIEW.clear();
            LAST_SEARCH.clear();
            StoneActions.clear();
        });
    }
    static void open(ServerPlayer player, BlockPos pos) {
        LAST_SEARCH.remove(player.getUUID());
        open(player, pos, false, 0, "");
    }
    private static void reopen(ServerPlayer player, BlockPos pos) {
        int[] view = LAST_VIEW.get(player.getUUID());
        String search = LAST_SEARCH.getOrDefault(player.getUUID(), "");
        if (view == null) open(player, pos, false, 0, search);
        else open(player, pos, view[0] == 1, view[1], search);
    }
    private static void open(ServerPlayer player, BlockPos pos, boolean plaza, int requestedPage, String rawSearch) {
        var source = StoneActions.source(player, pos);
        if (source == null) return;
        String search = rawSearch == null ? "" : rawSearch.strip();
        if (search.length() > 24) search = search.substring(0, 24);
        LAST_SEARCH.put(player.getUUID(), search);
        final String query = search.toLowerCase(java.util.Locale.ROOT);
        var favs = favoriteIds(player);
        var registry = StoneStorage.get(player.serverLevel().getServer());
        var stones = (plaza ? registry.publicStones().stream().filter(s -> !s.owner().equals(player.getUUID()))
                            : registry.personal(player.getUUID()).stream())
                .filter(s -> !s.id().equals(source.id()) && StoneAccess.allowed(player, s))
                .filter(s -> query.isEmpty() || s.name().toLowerCase(java.util.Locale.ROOT).contains(query))
                .sorted(java.util.Comparator.comparing((StoneRegistry.Stone s) -> !favs.contains(s.id().toString())))
                .toList();
        int pageSize = 5;
        int pages = Math.max(1, (stones.size() + pageSize - 1) / pageSize);
        int page = Math.max(0, Math.min(requestedPage, pages - 1));
        LAST_VIEW.put(player.getUUID(), new int[] { plaza ? 1 : 0, page });
        int from = page * pageSize;
        int to = Math.min(stones.size(), from + pageSize);
        JsonObject root = new JsonObject();
        root.addProperty("x", pos.getX()); root.addProperty("y", pos.getY()); root.addProperty("z", pos.getZ());
        root.addProperty("sourceId", source.id().toString()); root.addProperty("name", source.name());
        root.addProperty("dim", source.location().dimension()); root.addProperty("focus", player.isShiftKeyDown());
        root.addProperty("owner", source.owner().equals(player.getUUID()));
        root.addProperty("shared", source.shared());
        root.addProperty("moderator", player.hasPermissions(2));
        root.addProperty("plaza", plaza);
        root.addProperty("page", page);
        root.addProperty("pages", pages);
        root.addProperty("search", search);
        root.add("entries", entries(player, stones.subList(from, to), favs));
        ServerPlayNetworking.send(player, new StonePackets.Menu(root.toString()));
    }
    static java.util.Set<String> favoriteIds(ServerPlayer player) {
        try {
            var book = TravelBook.get(player);
            if (book.has("favorites") && book.get("favorites").isJsonObject()) {
                return book.getAsJsonObject("favorites").keySet();
            }
        } catch (java.io.IOException | RuntimeException ignored) { }
        return java.util.Set.of();
    }
    private static JsonArray entries(ServerPlayer player, java.util.List<StoneRegistry.Stone> stones, java.util.Set<String> favs) {
        JsonArray values = new JsonArray();
        UUID pid = player.getUUID();
        for (var stone : stones) {
            JsonObject e = new JsonObject();
            e.addProperty("id", stone.id().toString()); e.addProperty("name", stone.name());
            e.addProperty("world", stone.location().dimension()); e.addProperty("status", StoneActions.status(player, stone));
            e.addProperty("fav", favs.contains(stone.id().toString()));
            e.addProperty("shared", stone.shared());
            e.addProperty("mine", stone.owner().equals(pid));
            e.addProperty("x", stone.location().x()); e.addProperty("y", stone.location().y()); e.addProperty("z", stone.location().z());
            values.add(e);
        }
        return values;
    }
    private static void handle(ServerPlayer player, String message) {
        if (message.length() > 200) return;
        int tick = player.serverLevel().getServer().getTickCount();
        Integer last = LAST_ACTION.get(player.getUUID());
        if (last != null && tick - last < 3) return;
        LAST_ACTION.put(player.getUUID(), tick);
        try {
            String[] parts = message.split("\\|", -1);
            if (parts.length != 5) return;
            BlockPos source = new BlockPos(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
            if (StoneActions.source(player, source) == null) return;
            switch (parts[0]) {
                case "travel" -> StoneRitual.begin(player, source, UUID.fromString(parts[4]));
                case "share" -> {
                    if (!parts[4].equals("true") && !parts[4].equals("false")) return;
                    if (StoneActions.setShared(player, source, Boolean.parseBoolean(parts[4]))) reopen(player, source);
                }
                case "unlist" -> {
                    if (StoneActions.unlist(player, source, UUID.fromString(parts[4]))) {
                        player.displayClientMessage(Component.literal("已从共享广场下架。"), false);
                        reopen(player, source);
                    }
                }
                case "page" -> {
                    String[] pageParts = parts[4].split(":", -1);
                    if (pageParts.length != 2 || !(pageParts[0].equals("public") || pageParts[0].equals("personal"))) return;
                    String search = LAST_SEARCH.getOrDefault(player.getUUID(), "");
                    open(player, source, pageParts[0].equals("public"), Integer.parseInt(pageParts[1]), search);
                }
                case "search" -> {
                    int[] view = LAST_VIEW.getOrDefault(player.getUUID(), new int[] { 0, 0 });
                    open(player, source, view[0] == 1, 0, parts[4]);
                }
                case "refresh" -> reopen(player, source);
                default -> { }
            }
        } catch (IllegalArgumentException e) {
            com.mojang.logging.LogUtils.getLogger().debug("Ignored invalid stone action from {}: {}", player.getGameProfile().getName(), e.getMessage());
        }
    }
}
