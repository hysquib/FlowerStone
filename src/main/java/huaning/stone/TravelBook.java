package huaning.stone;

import com.google.gson.*;
import java.nio.file.*;
import java.io.IOException;
import java.time.LocalDate;
import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

final class TravelBook {
    static Path path(ServerPlayer player) {
        return player.serverLevel().getServer().getWorldPath(LevelResource.ROOT)
            .resolve("data/flowerstone-books").resolve(player.getUUID() + ".json");
    }
    static JsonObject load(Path file) throws IOException {
        if (Files.exists(file)) {
            var book = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            if (!book.has("recent")) book.add("recent", new JsonObject());
            return book;
        }
        var book = new JsonObject();
        book.add("favorites", new JsonObject());
        book.add("visits", new JsonObject());
        book.add("recent", new JsonObject());
        return book;
    }
    static void save(Path file, JsonObject book) throws IOException {
        Files.createDirectories(file.getParent());
        var tmp = Files.createTempFile(file.getParent(), "book-", ".tmp");
        try {
            Files.writeString(tmp, book.toString());
            try { Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(tmp); }
    }
    static JsonObject entry(StoneRegistry.Stone stone) {
        var e = new JsonObject();
        var loc = stone.location();
        e.addProperty("id", stone.id().toString());
        e.addProperty("name", stone.name());
        e.addProperty("dim", loc.dimension());
        e.addProperty("x", loc.x()); e.addProperty("z", loc.z());
        return e;
    }
    static boolean stamp(JsonObject book, StoneRegistry.Stone stone, LocalDate date) {
        var visits = book.getAsJsonObject("visits");
        if (visits.has(stone.id().toString())) return false;
        var e = entry(stone); e.addProperty("date", date.toString());
        visits.add(stone.id().toString(), e);
        return true;
    }
    static void arrived(ServerPlayer p, StoneRegistry.Stone stone) {
        try {
            var file = path(p); var book = load(file);
            boolean first = stamp(book, stone, LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")));
            var recent = book.getAsJsonObject("recent");
            recent.remove(stone.id().toString());
            var latest = entry(stone); latest.addProperty("date", java.time.ZonedDateTime.now(java.time.ZoneId.of("Asia/Shanghai")).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
            recent.add(stone.id().toString(), latest);
            while (recent.size() > 50) recent.remove(recent.keySet().iterator().next());
            save(file, book);
            if (first && ServerPlayNetworking.canSend(p, StonePackets.Ritual.TYPE))
                ServerPlayNetworking.send(p,new StonePackets.Ritual("stamp " + stone.name()));
        } catch (IOException | RuntimeException e) {
            p.displayClientMessage(net.minecraft.network.chat.Component.literal("已抵达，但手账记录失败"), false);
        }
    }
    static void recordDeath(ServerPlayer p) {
        try {
            var file=path(p); var book=load(file); var death=new JsonObject();
            death.addProperty("dim",p.serverLevel().dimension().location().toString());
            death.addProperty("x",p.getBlockX()); death.addProperty("y",p.getBlockY()); death.addProperty("z",p.getBlockZ());
            book.add("death",death); save(file,book);
        } catch (IOException | RuntimeException e) {
            p.displayClientMessage(net.minecraft.network.chat.Component.literal("无法保存死亡地点"),false);
        }
    }
    static void handle(ServerPlayer p, JsonObject q, String op) throws IOException {
        var file = path(p); var book = load(file);
        var db = StoneStorage.get(p.serverLevel().getServer());
        var favorites = book.getAsJsonObject("favorites");
        if (op.equals("book-save") || op.equals("book-remove")) {
            UUID id = UUID.fromString(q.get("id").getAsString());
            if (op.equals("book-remove")) favorites.remove(id.toString());
            else {
                var stone = db.find(id).orElse(null);
                if (stone == null || !db.mayTravelTo(p.getUUID(), id) || !StoneAccess.allowed(p,stone)) {
                    p.displayClientMessage(net.minecraft.network.chat.Component.literal("地点已不可用"), false); return;
                }
                String note = q.get("note").getAsString().strip();
                if (note.length()>32 || note.chars().anyMatch(c -> Character.isISOControl(c) || c==167)) return;
                var e = entry(stone); e.addProperty("note", note);
                favorites.add(id.toString(), e);
            }
            save(file, book);
        }
        boolean journal = q.has("journal") && q.get("journal").getAsBoolean();
        boolean recentMode = q.has("recent") && q.get("recent").getAsBoolean() && journal;
        var entries = new ArrayList<>((recentMode ? book.getAsJsonObject("recent") : journal ? book.getAsJsonObject("visits") : favorites).entrySet());
        String search = q.has("search") ? q.get("search").getAsString().strip() : "";
        if (search.length() > 32) search = search.substring(0, 32);
        final String query = search.toLowerCase(Locale.ROOT);
        if (!query.isEmpty()) entries.removeIf(pair -> {
            var entry = pair.getValue().getAsJsonObject();
            String name = entry.has("name") ? entry.get("name").getAsString() : "";
            String note = entry.has("note") ? entry.get("note").getAsString() : "";
            return !name.toLowerCase(Locale.ROOT).contains(query) && !note.toLowerCase(Locale.ROOT).contains(query);
        });
        Collections.reverse(entries);
        int pages = Math.max(1,(entries.size()+3)/4);
        int page = Math.clamp(q.get("page").getAsInt(),0,pages-1);
        var rows = new JsonArray();
        for (int i=page*4;i<Math.min(entries.size(),page*4+4);i++) {
            var pair = entries.get(i); var e = pair.getValue().getAsJsonObject().deepCopy();
            UUID stoneId=UUID.fromString(pair.getKey());
            var target=db.find(stoneId).orElse(null);
            e.addProperty("available",target!=null && db.mayTravelTo(p.getUUID(), stoneId) && StoneAccess.allowed(p,target));
            rows.add(e);
        }
        var reply = new JsonObject(); reply.add("rows",rows); reply.addProperty("page",page);
        reply.addProperty("pages",pages); reply.addProperty("journal",journal); reply.addProperty("search",search); reply.addProperty("recent",recentMode);
        ServerPlayNetworking.send(p,new StonePackets.PlaceReply(reply.toString()));
    }
}
