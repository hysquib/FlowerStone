package huaning.stone;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.network.chat.Component;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

final class StoneAccess {
    private static final Map<MinecraftServer,JsonObject> DATA=new IdentityHashMap<>();
    private static Path path(MinecraftServer s){return s.getWorldPath(LevelResource.ROOT).resolve("data/flowerstone-access.json");}
    static void start(MinecraftServer s){
        try { Path f=path(s); DATA.put(s,Files.exists(f)?JsonParser.parseString(Files.readString(f)).getAsJsonObject():new JsonObject()); }
        catch(IOException | RuntimeException e){throw new IllegalStateException("Cannot read FlowerStone access settings",e);}
    }
    static void stop(MinecraftServer s){DATA.remove(s);}
    private static void save(MinecraftServer s) throws IOException {
        Path f=path(s);Files.createDirectories(f.getParent());Path tmp=Files.createTempFile(f.getParent(),"flower-access-",".tmp");
        try { Files.writeString(tmp,DATA.get(s).toString());
            try{Files.move(tmp,f,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp,f,StandardCopyOption.REPLACE_EXISTING);}
        } finally {Files.deleteIfExists(tmp);}
    }
    static boolean allowed(ServerPlayer p,StoneRegistry.Stone stone){
        if(stone.owner().equals(p.getUUID())) return true;
        JsonObject data=DATA.get(p.serverLevel().getServer());
        if(data==null) return false;
        if(!data.has(stone.id().toString())) return true;
        JsonArray list=data.getAsJsonArray(stone.id().toString());
        for(var e:list) if(e.getAsString().equals(p.getUUID().toString()))return true;
        return false;
    }
    private static StoneRegistry.Stone nearby(ServerPlayer p) {
        return StoneStorage.get(p.serverLevel().getServer()).personal(p.getUUID()).stream()
            .filter(s->s.owner().equals(p.getUUID()) && s.location().dimension().equals(p.serverLevel().dimension().location().toString()))
            .filter(s->p.distanceToSqr(s.location().x()+.5,s.location().y()+.5,s.location().z()+.5)<=64)
            .min(Comparator.comparingDouble(s->p.distanceToSqr(s.location().x()+.5,s.location().y()+.5,s.location().z()+.5))).orElse(null);
    }
    private static int update(ServerPlayer p,String op,ServerPlayer target){
        var stone=nearby(p);
        if(stone==null){p.sendSystemMessage(Component.literal("请站在自己的魔法石 8 格范围内"));return 0;}
        var server=p.serverLevel().getServer(); var data=DATA.get(server); String id=stone.id().toString();
        if(data==null)return 0;
        JsonObject before=data.deepCopy();
        if(op.equals("legacy"))data.remove(id);
        else {
            JsonArray list=op.equals("private") ? new JsonArray() : data.has(id)?data.getAsJsonArray(id):new JsonArray();
            if(target!=null){
                String uuid=target.getUUID().toString();
                JsonArray filtered=new JsonArray(); for(var e:list)if(!e.getAsString().equals(uuid))filtered.add(e);
                if(op.equals("allow"))filtered.add(uuid);
                list=filtered;
            }
            data.add(id,list);
        }
        try{save(server);}catch(IOException e){DATA.put(server,before);p.sendSystemMessage(Component.literal("权限保存失败"));return 0;}
        p.sendSystemMessage(Component.literal(op.equals("legacy")?"已恢复原有访问规则":"已启用指定玩家模式："+stone.name()));
        return 1;
    }
    static void init(){
        CommandRegistrationCallback.EVENT.register((d,a,e)->d.register(Commands.literal("floweraccess")
            .then(Commands.literal("allow").then(Commands.argument("player",EntityArgument.player()).executes(c->update(c.getSource().getPlayerOrException(),"allow",EntityArgument.getPlayer(c,"player")))))
            .then(Commands.literal("remove").then(Commands.argument("player",EntityArgument.player()).executes(c->update(c.getSource().getPlayerOrException(),"remove",EntityArgument.getPlayer(c,"player")))))
            .then(Commands.literal("private").executes(c->update(c.getSource().getPlayerOrException(),"private",null)))
            .then(Commands.literal("legacy").executes(c->update(c.getSource().getPlayerOrException(),"legacy",null)))
        ));
    }
}
