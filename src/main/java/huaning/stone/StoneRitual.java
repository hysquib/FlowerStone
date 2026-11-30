package huaning.stone;

import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.networking.v1.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.particles.ParticleTypes;

final class StoneRitual {
    private record Cast(ServerPlayer player, ServerLevel world, BlockPos source, UUID stone, UUID target, String token, int start, boolean overlay) {}
    private static final Map<UUID,Cast> active=new HashMap<>();
    private static final Set<UUID> covered=new HashSet<>();
    private record Arrival(ServerLevel world, BlockPos pos, int start) {}
    private static final List<Arrival> arrivals=new ArrayList<>();
    static void arrive(ServerLevel world,BlockPos pos){
        arrivals.add(new Arrival(world,pos,world.getServer().getTickCount()));
    }
    static void init(){
        PayloadTypeRegistry.playS2C().register(StonePackets.Ritual.TYPE,StonePackets.Ritual.CODEC);
        PayloadTypeRegistry.playC2S().register(StonePackets.Covered.TYPE,StonePackets.Covered.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(StonePackets.Covered.TYPE,(msg,ctx)->ctx.server().execute(()->{
            var cast=active.get(ctx.player().getUUID());
            if(cast!=null && cast.player==ctx.player() && cast.token.equals(msg.json()))covered.add(ctx.player().getUUID());
        }));
        ServerPlayConnectionEvents.DISCONNECT.register((h,s)->{active.remove(h.player.getUUID());covered.remove(h.player.getUUID());});
        ServerLifecycleEvents.SERVER_STOPPED.register(s->{active.clear();covered.clear();arrivals.clear();});
        ServerTickEvents.END_SERVER_TICK.register(server->{
            arrivals.removeIf(a->{
                int age=server.getTickCount()-a.start;
                if(age==7 || age==13 || age==19)for(int i=0;i<12;i++){
                    double angle=i*Math.PI/6+age*.1,r=.4+age*.047;
                    a.world.sendParticles(i%2==0?ParticleTypes.END_ROD:ParticleTypes.WITCH,
                        a.pos.getX()+.5+Math.cos(angle)*r,a.pos.getY()+1.05+age*.024,
                        a.pos.getZ()+.5+Math.sin(angle)*r,1,0,.06,0,.025);
                }
                return age>=19;
            });
            var it = active.values().iterator();
            while (it.hasNext()) {
                Cast c = it.next();
                var p = c.player;
                int age = server.getTickCount() - c.start;
                boolean connected = server.getPlayerList().getPlayer(p.getUUID()) == p;
                var source = connected && p.serverLevel() == c.world ? StoneActions.source(p, c.source) : null;
                boolean invalid = !connected || source == null || !source.id().equals(c.stone);
                if (!invalid && age <= 20 && age % 4 == 0) ring(p, age);
                if (!invalid && age < 100 && (age < 26 || c.overlay && !covered.contains(p.getUUID()))) continue;
                it.remove();
                covered.remove(p.getUUID());
                if (!connected) continue;
                String result = invalid || age >= 100 ? "施法中断，请重新选择传送点。" : StoneActions.travel(p, c.source, c.target);
                if (c.overlay) ServerPlayNetworking.send(p, new StonePackets.Ritual("end " + c.token));
                p.displayClientMessage(Component.literal(result), false);
            }
        });
    }
    static void begin(ServerPlayer p,BlockPos pos,UUID target){
        if(active.containsKey(p.getUUID()))return;
        String error=StoneActions.checkTravel(p,pos,target,false);
        if(error!=null){p.displayClientMessage(Component.literal(error),false);return;}
        var c=new Cast(p,p.serverLevel(),pos,StoneActions.source(p,pos).id(),target,UUID.randomUUID().toString(),
            p.serverLevel().getServer().getTickCount(),ServerPlayNetworking.canSend(p,StonePackets.Ritual.TYPE));
        active.put(p.getUUID(),c);
        if(c.overlay)ServerPlayNetworking.send(p,new StonePackets.Ritual("start "+c.token));
    }
    private static void ring(ServerPlayer p,int age){
        double radius=1.35-age*.045;
        for(int i=0;i<10;i++){
            double angle=i*Math.PI/5+age*.12;
            p.serverLevel().sendParticles(i%3==0?ParticleTypes.END_ROD:ParticleTypes.WITCH,
                p.getX()+Math.cos(angle)*radius,p.getY()+.15+age*.065,p.getZ()+Math.sin(angle)*radius,1,0,.02,0,0);
        }
    }
}
