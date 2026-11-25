package huaning.stone;

import com.google.gson.*;
import java.util.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.network.chat.Component;

final class Places {
    private static final Map<ServerPlayer,Integer> last=new WeakHashMap<>();
    static StoneSnapshotStore store(net.minecraft.server.MinecraftServer server){
        return new StoneSnapshotStore(server.getWorldPath(LevelResource.ROOT).resolve("data/flowerstone-covers"));
    }
    static void init(){
        PayloadTypeRegistry.playC2S().register(StonePackets.Place.TYPE,StonePackets.Place.CODEC);
        PayloadTypeRegistry.playS2C().register(StonePackets.PlaceReply.TYPE,StonePackets.PlaceReply.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(StonePackets.Place.TYPE,(m,c)->c.server().execute(()->handle(c.player(),m.json())));
    }
    private static void handle(ServerPlayer p,String json){
        if(json.length()>22500)return;

        try{
            var data=JsonParser.parseString(json).getAsJsonObject();String action=data.get("op").getAsString();
            if(p.tickCount-last.getOrDefault(p,-100)<1)return;
            last.put(p,p.tickCount);
            if(action.startsWith("book-")){TravelBook.handle(p,data,action);return;}
            UUID id=UUID.fromString(data.get("id").getAsString());
            var server=p.serverLevel().getServer();var db=StoneStorage.get(server);
            var stone=db.find(id).orElse(null);if(stone==null || !db.mayTravelTo(p.getUUID(),id) || !StoneAccess.allowed(p,stone))return;
            String op=data.get("op").getAsString();var snapshots=store(server);
            if(op.equals("view")){
                byte[] image=snapshots.get(id);var reply=new JsonObject();reply.addProperty("id",id.toString());
                reply.addProperty("photo",image==null?"":Base64.getEncoder().encodeToString(image));
                ServerPlayNetworking.send(p,new StonePackets.PlaceReply(reply.toString()));return;
            }
            var l=stone.location();var pos=new BlockPos(l.x(),l.y(),l.z());
            if(!stone.owner().equals(p.getUUID()) || !stone.equals(StoneActions.source(p,pos)))return;
            if(op.equals("rename")){
                String icon=data.get("icon").getAsString();if(!PlaceIcons.ALL.contains(icon))return;
                String name=data.get("name").getAsString().strip();if(name.isEmpty())return;
                db.rename(p.getUUID(),id,icon+" "+name);StoneStorage.save(server);StoneNetwork.open(p,pos);
            }else if(op.equals("photo")){
                snapshots.put(id,Base64.getDecoder().decode(data.get("photo").getAsString()));
                p.displayClientMessage(Component.literal("地点封面已保存"),false);
            }
        }catch(RuntimeException | java.io.IOException e){p.displayClientMessage(Component.literal("地点信息无效或保存失败"),false);}
    }
}
