package huaning.stone;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

/** Each visited chunk contributes sixteen surface samples. Unseen chunks stay blank. */
final class AtlasTerrain {
    private static final Map<String,Map<Long,int[]>> layers=new HashMap<>();
    private static final Set<Long> queue=new LinkedHashSet<>();
    private static ClientLevel level;
    private static Path directory;
    private static long key(int x,int z){return ((long)x<<32)|(z&0xffffffffL);}
    static void register(){
        ClientChunkEvents.CHUNK_LOAD.register((w,c)->{
            if(w!=level){level=w;queue.clear();}
            queue.add(key(c.getPos().x,c.getPos().z));
        });
        ClientPlayConnectionEvents.DISCONNECT.register((h,c)->{level=null;directory=null;queue.clear();layers.clear();});
    }
    private static Path file(String dim){
        return directory.resolve(UUID.nameUUIDFromBytes(dim.getBytes(java.nio.charset.StandardCharsets.UTF_8))+".bin");
    }
    static Map<Long,int[]> layer(String dim){
        return layers.computeIfAbsent(dim,d->{
            var m=new HashMap<Long,int[]>();if(directory==null || !Files.isRegularFile(file(d)))return m;
            try(var in=new DataInputStream(new BufferedInputStream(Files.newInputStream(file(d))))){
                while(true){long k=in.readLong();int[] colors=new int[16];for(int i=0;i<16;i++)colors[i]=in.readInt();m.put(k,colors);}
            }catch(EOFException done){}catch(IOException e){com.mojang.logging.LogUtils.getLogger().warn("Cannot read atlas",e);}
            return m;
        });
    }
    static void tick(Minecraft mc){
        if(level==null || level!=mc.level || queue.isEmpty())return;
        if(directory==null){
            String server=mc.getCurrentServer()!=null?"mp:"+mc.getCurrentServer().ip:
                mc.getSingleplayerServer()!=null?"sp:"+mc.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT):"";
            if(server.isEmpty())return;
            directory=mc.gameDirectory.toPath().resolve("flowerstone-atlas").resolve(UUID.nameUUIDFromBytes(server.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString());
            layers.clear();
        }
        String dim=level.dimension().location().toString();
        var cache=layer(dim);
        try{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            var out=new DataOutputStream(bytes);
            for(int n=0;n<4 && !queue.isEmpty();n++){
                var it=queue.iterator();long k=it.next();it.remove();int cx=(int)(k>>32),cz=(int)k;
                var c=level.getChunkSource().getChunkNow(cx,cz);if(c==null)continue;
                int[] tile=new int[16];for(int i=0;i<16;i++){
                    int x=(i%4)*4+2,z=(i/4)*4+2;
                    int y=c.getHeight(Heightmap.Types.WORLD_SURFACE,x,z);
                    if(level.dimensionType().hasCeiling()){
                        y=Math.min(y,level.getMinBuildHeight()+120);
                        while(y>level.getMinBuildHeight() && !c.getBlockState(new BlockPos(cx*16+x,y,cz*16+z)).isAir())y--;
                        while(y>level.getMinBuildHeight() && c.getBlockState(new BlockPos(cx*16+x,y,cz*16+z)).isAir())y--;
                    }
                    var pos=new BlockPos(cx*16+x,y,cz*16+z);
                    tile[i]=0xff000000|c.getBlockState(pos).getMapColor(level,pos).col;
                }
                if(Arrays.equals(cache.put(k,tile),tile))continue;
                out.writeLong(k);for(int color:tile)out.writeInt(color);
            }
            if(bytes.size()>0){Files.createDirectories(directory);Files.write(file(dim),bytes.toByteArray(),StandardOpenOption.CREATE,StandardOpenOption.APPEND);}
        }catch(IOException e){com.mojang.logging.LogUtils.getLogger().warn("Cannot save atlas",e);}
    }
    static int[] tile(Map<Long,int[]> layer,int x,int z){return layer.get(key(x,z));}
}
