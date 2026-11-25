package huaning.stone;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

final class MapMarkers {
    private static Path path(ServerPlayer p) {
        return p.server.getWorldPath(LevelResource.ROOT).resolve("data/flowerstone-markers.json");
    }
    private static JsonObject load(ServerPlayer p) throws IOException {
        Path path=path(p);
        return Files.exists(path) ? JsonParser.parseString(Files.readString(path)).getAsJsonObject() : new JsonObject();
    }
    private static void save(ServerPlayer p, JsonObject data) throws IOException {
        Path file=path(p); Files.createDirectories(file.getParent());
        Path tmp=Files.createTempFile(file.getParent(),"flower-marker-",".tmp");
        try {
            Files.writeString(tmp,data.toString());
            try { Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(tmp); }
    }
    static void change(ServerPlayer p,String action) {
        try {
            JsonObject req=JsonParser.parseString(action).getAsJsonObject();
            JsonObject all=load(p); String owner=p.getUUID().toString();
            JsonObject own=all.has(owner) ? all.getAsJsonObject(owner) : new JsonObject();
            String op=req.get("op").getAsString();
            if(op.equals("remove")) {
                UUID id=UUID.fromString(req.get("id").getAsString());
                own.remove(id.toString());
            } else if(op.equals("add")) {
                if(own.size()>=100) { p.sendSystemMessage(net.minecraft.network.chat.Component.literal("最多保存100个地图标记")); return; }
                String name=req.get("name").getAsString().strip(), dim=req.get("dim").getAsString(), icon=req.get("icon").getAsString();
                int x=req.get("x").getAsInt(), z=req.get("z").getAsInt();
                var d=net.minecraft.resources.ResourceLocation.tryParse(dim);
                if(name.isEmpty() || name.length()>24 || name.chars().anyMatch(c->Character.isISOControl(c)||c==167)
                    || !Set.of("◆","⌂","✿","★").contains(icon)
                    || d==null || p.server.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,d))==null
                    || Math.abs((long)x)>30000000 || Math.abs((long)z)>30000000) return;
                String id=UUID.randomUUID().toString(); var pin=new JsonObject();
                pin.addProperty("id",id);pin.addProperty("name",name);pin.addProperty("dim",dim);
                pin.addProperty("x",x);pin.addProperty("z",z);pin.addProperty("icon",icon);
                pin.addProperty("shared",req.get("shared").getAsBoolean()); own.add(id,pin);
            } else return;
            all.add(owner,own); save(p,all);
        } catch (RuntimeException | IOException e) {
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal("地图标记保存失败"));
        }
    }
    static JsonArray visible(ServerPlayer p, String dim, double x, double z, double radius) {
        JsonArray out=new JsonArray();
        try {
            JsonObject all=load(p);
            for(var group:all.entrySet()) {
                boolean mine=group.getKey().equals(p.getUUID().toString());
                for(var item:group.getValue().getAsJsonObject().entrySet()) {
                    JsonObject pin=item.getValue().getAsJsonObject();
                    if(!mine && (!pin.has("shared") || !pin.get("shared").getAsBoolean())) continue;
                    if(!dim.equals(pin.get("dim").getAsString()) || Math.abs(pin.get("x").getAsInt()-x)>radius || Math.abs(pin.get("z").getAsInt()-z)>radius) continue;
                    JsonObject copy=pin.deepCopy();copy.addProperty("mine",mine);out.add(copy);
                    if(out.size()>=200)return out;
                }
            }
        } catch (RuntimeException | IOException e) { }
        return out;
    }
}
