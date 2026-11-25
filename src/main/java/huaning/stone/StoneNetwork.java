package huaning.stone;
import java.util.UUID;
import java.util.WeakHashMap;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

final class StoneNetwork {
    private static final WeakHashMap<ServerPlayer, Integer> LAST_ACTION = new WeakHashMap<>();
    private StoneNetwork() {}
    static void init() {
        Places.init();
        StoneRitual.init();
        PayloadTypeRegistry.playS2C().register(StonePackets.Menu.TYPE, StonePackets.Menu.CODEC);
        PayloadTypeRegistry.playC2S().register(StonePackets.Action.TYPE, StonePackets.Action.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(StonePackets.Action.TYPE, (payload, context) -> {
            context.server().execute(() -> handle(context.player(), payload.value()));
        });
    }
    static void open(ServerPlayer player, BlockPos pos) { open(player, pos, false, 0); }
    private static void open(ServerPlayer player, BlockPos pos, boolean plaza, int requestedPage) {
        var source = StoneActions.source(player, pos);
        if (source == null) return;
        var registry = StoneStorage.get(player.serverLevel().getServer());
        var stones = (plaza ? registry.publicStones().stream().filter(s -> !s.owner().equals(player.getUUID()))
                            : registry.personal(player.getUUID()).stream())
                .filter(s -> !s.id().equals(source.id()) && StoneAccess.allowed(player,s)).toList();
        int pageSize = 5;
        int pages = Math.max(1, (stones.size() + pageSize - 1) / pageSize);
        int page = Math.max(0, Math.min(requestedPage, pages - 1));
        int from = page * pageSize;
        int to = Math.min(stones.size(), from + pageSize);
        JsonObject root = new JsonObject();
        root.addProperty("x", pos.getX()); root.addProperty("y", pos.getY()); root.addProperty("z", pos.getZ());
        root.addProperty("sourceId",source.id().toString()); root.addProperty("name",source.name());root.addProperty("dim",source.location().dimension());root.addProperty("focus",player.isShiftKeyDown());
        root.addProperty("owner", source.owner().equals(player.getUUID()));
        root.addProperty("shared", source.shared());
        root.addProperty("moderator", player.hasPermissions(2));
        root.addProperty("plaza", plaza);
        root.addProperty("page", page);
        root.addProperty("pages", pages);
        root.add("entries", entries(player, stones.subList(from, to)));
        ServerPlayNetworking.send(player, new StonePackets.Menu(root.toString()));
    }
    private static JsonArray entries(ServerPlayer player, java.util.List<StoneRegistry.Stone> stones) {
        JsonArray values = new JsonArray();
        for (var stone : stones) {
            JsonObject e = new JsonObject();
            e.addProperty("id", stone.id().toString()); e.addProperty("name", stone.name());
            e.addProperty("world", stone.location().dimension()); e.addProperty("status", StoneActions.status(player,stone));
            e.addProperty("x", stone.location().x()); e.addProperty("y", stone.location().y()); e.addProperty("z", stone.location().z());
            values.add(e);
        }
        return values;
    }
    private static void handle(ServerPlayer player, String message) {
        if (message.length() > 200) return;
        Integer last = LAST_ACTION.get(player);
        if (last != null && player.tickCount - last < 3) return;
        LAST_ACTION.put(player, player.tickCount);
        try {
            String[] parts = message.split("\\|", -1);
            if (parts.length != 5) return;
            BlockPos source = new BlockPos(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
            if (StoneActions.source(player, source) == null) return;
            switch (parts[0]) {
                case "travel" -> {
                    StoneRitual.begin(player, source, UUID.fromString(parts[4]));
                }
                case "share" -> {
                    if (!parts[4].equals("true") && !parts[4].equals("false")) return;
                    if (StoneActions.setShared(player, source, Boolean.parseBoolean(parts[4]))) open(player, source);
                }
                case "unlist" -> {
                    if (StoneActions.unlist(player, source, UUID.fromString(parts[4]))) {
                        player.displayClientMessage(Component.literal("已从共享广场下架。"), false);
                        open(player, source);
                    }
                }
                case "page" -> {
                    String[] pageParts = parts[4].split(":", -1);
                    if (pageParts.length != 2 || !(pageParts[0].equals("public") || pageParts[0].equals("personal"))) return;
                    open(player, source, pageParts[0].equals("public"), Integer.parseInt(pageParts[1]));
                }
                case "refresh" -> open(player, source);
                default -> { }
            }
        } catch (IllegalArgumentException ignored) { }
    }
}
