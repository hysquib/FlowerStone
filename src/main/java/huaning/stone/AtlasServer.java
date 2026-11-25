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
    private static final Map<UUID,Request> requests = new HashMap<>();
    private static final Map<ServerPlayer,Integer> reads = new WeakHashMap<>(), sends = new WeakHashMap<>();
    static void init() {
        PayloadTypeRegistry.playC2S().register(StonePackets.AtlasAction.TYPE,StonePackets.AtlasAction.CODEC);
        PayloadTypeRegistry.playS2C().register(StonePackets.Atlas.TYPE,StonePackets.Atlas.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(StonePackets.AtlasAction.TYPE,(msg,ctx)->ctx.server().execute(()->handle(ctx.player(),msg.json())));
        ServerPlayConnectionEvents.DISCONNECT.register((handler,s)->requests.values().removeIf(r->r.from.equals(handler.player.getUUID()) || r.to.equals(handler.player.getUUID())));
        ServerLifecycleEvents.SERVER_STOPPED.register(s->{requests.clear(); reads.clear(); sends.clear();});
        CommandRegistrationCallback.EVENT.register((dispatcher,access,env)->{
            var root=Commands.literal("flowertravel");
            for(String verb:List.of("accept","deny")) root.then(Commands.literal(verb).then(Commands.argument("id",StringArgumentType.word()).executes(ctx->{
                decide(ctx.getSource().getPlayerOrException(),verb,StringArgumentType.getString(ctx,"id")); return 1;
            })));
            dispatcher.register(root);
        });
    }
    private static void decide(ServerPlayer target,String verb,String id) {
        var server=target.serverLevel().getServer();
        var r=requests.values().stream().filter(v->v.to.equals(target.getUUID()) && v.token.toString().equals(id)).findFirst().orElse(null);
        if(r==null){say(target,"申请已失效");return;}
        requests.remove(r.from);
        var from=server.getPlayerList().getPlayer(r.from);
        if(from==null || r.expires<System.nanoTime()){say(target,"申请已失效");return;}
        if(verb.equals("accept")) {if(r.invite)travel(target,from);else travel(from,target);}
        else {say(from,"对方拒绝了传送申请");say(target,"已拒绝");}
    }
    private static void say(ServerPlayer p,String s){p.sendSystemMessage(Component.literal(s));}
    private static void travel(ServerPlayer from,ServerPlayer to){
        if(!to.isAlive() || !from.isAlive() || from.isPassenger() || to.isSpectator() || !to.serverLevel().getWorldBorder().isWithinBounds(to.blockPosition())){say(from,"当前无法传送");return;}
        if(from.teleportTo(to.serverLevel(),to.getX(),to.getY(),to.getZ(),Set.of(),from.getYRot(),from.getXRot())){
            from.fallDistance=0; say(from,"已传送到 "+to.getGameProfile().getName());say(to,from.getGameProfile().getName()+" 已传送到你身边");
        }
    }
    private static void handle(ServerPlayer p,String action){
        var server=p.serverLevel().getServer();
        String[] a=action.split(" ",-1);
        if(action.startsWith("mark ")) {
            if(p.tickCount-sends.getOrDefault(p,-100)<5)return;
            sends.put(p,p.tickCount); MapMarkers.change(p,action.substring(5)); return;
        }
        if(action.equals("clear-death")) {
            try { var file=TravelBook.path(p); var book=TravelBook.load(file); book.remove("death"); TravelBook.save(file,book); say(p,"已清除死亡地点"); }
            catch (java.io.IOException | RuntimeException e) { say(p,"清除死亡地点失败"); }
            return;
        }
        if(a.length==2 && (a[0].equals("go") || a[0].equals("invite"))){
            if(p.tickCount-sends.getOrDefault(p,-100)<40)return;
            sends.put(p,p.tickCount);
            UUID id;
            try{id=UUID.fromString(a[1]);}catch(IllegalArgumentException e){return;}
            var to=server.getPlayerList().getPlayer(id);
            if(to==null || to==p || to.isSpectator()){say(p,"目标玩家不可用");return;}
            boolean invite=a[0].equals("invite");
            if(!invite && p.hasPermissions(2)){travel(p,to);return;}
            var req=new Request(p.getUUID(),id,UUID.randomUUID(),System.nanoTime()+60_000_000_000L,invite);
            requests.put(p.getUUID(),req);
            var prompt=Component.literal(p.getGameProfile().getName()+(invite?" 邀请你传送到 TA 身边（60 秒有效） ":" 想传送到你身边（60 秒有效） "));
            for(String verb:List.of("accept","deny")) prompt.append(Component.literal(verb.equals("accept")?"[同意] ":"[拒绝]").withStyle(s->s.withColor(verb.equals("accept")?0x72df97:0xf48484).withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,"/flowertravel "+verb+" "+req.token))));
            to.sendSystemMessage(prompt);say(p,"已向 "+to.getGameProfile().getName()+" 发出申请");return;
        }
        if(a.length!=5 || !a[0].equals("map") || p.tickCount-reads.getOrDefault(p,-100)<10)return;
        reads.put(p,p.tickCount);
        double x,z,r;
        try{x=Integer.parseInt(a[2]);z=Integer.parseInt(a[3]);r=Math.clamp(Integer.parseInt(a[4]),16,30_000_000);}catch(NumberFormatException e){return;}
        JsonArray pins=new JsonArray(), players=new JsonArray();
        for(var q:server.getPlayerList().getPlayers()){
            if(q.isSpectator() && q!=p)continue;
            players.add(pin(q.getGameProfile().getName(),q.serverLevel().dimension().location().toString(),q.getBlockX(),q.getBlockZ(),q.getUUID().toString()));
        }
        var db=StoneStorage.get(server);
        var stones=new LinkedHashSet<>(db.personal(p.getUUID()));stones.addAll(db.publicStones());
        int total=0;
        for(var s:stones){if(!StoneAccess.allowed(p,s))continue;var l=s.location();if(!l.dimension().equals(a[1]) || Math.abs(l.x()-x)>r || Math.abs(l.z()-z)>r)continue;
            if(++total<=120)pins.add(pin(s.name(),l.dimension(),l.x(),l.z(),s.id().toString()));
        }
        var data=new JsonObject();
        try { var book=TravelBook.load(TravelBook.path(p)); if(book.has("death")) data.add("death",book.get("death")); }
        catch (java.io.IOException | RuntimeException e) { }
        data.add("stones",pins);data.add("players",players);data.add("markers",MapMarkers.visible(p,a[1],x,z,r));data.addProperty("more",total>120);data.addProperty("op",p.hasPermissions(2));data.addProperty("dimension",a[1]);
        ServerPlayNetworking.send(p,new StonePackets.Atlas(data.toString()));
    }
    private static JsonObject pin(String name,String dim,int x,int z,String id){
        var o=new JsonObject();o.addProperty("name",name);o.addProperty("dim",dim);o.addProperty("x",x);o.addProperty("z",z);o.addProperty("id",id);return o;
    }
}
