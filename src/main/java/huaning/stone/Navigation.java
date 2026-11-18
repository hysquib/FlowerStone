package huaning.stone;

import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

final class Navigation {
    private record Goal(String dim,int x,int z,String name){}
    private static Goal goal;
    static boolean active(){return goal!=null;}
    static void start(String dim,int x,int z,String name){goal=new Goal(dim,x,z,name);}
    static void stop(){goal=null;}
    static void init(){
        ClientPlayConnectionEvents.DISCONNECT.register((h,c)->stop());
        HudRenderCallback.EVENT.register((g,t)->{
            var mc=Minecraft.getInstance();var p=mc.player;if(goal==null || p==null || mc.level==null || mc.screen!=null)return;
            String label=goal.name+" · "+goal.dim;
            if(mc.level.dimension().location().toString().equals(goal.dim)){
                double dx=goal.x+.5-p.getX(),dz=goal.z+.5-p.getZ(),distance=Math.hypot(dx,dz);
                if(distance<=4){p.displayClientMessage(Component.literal("已抵达 "+goal.name),true);stop();return;}
                int step=Math.floorMod((int)Math.round(Mth.wrapDegrees(Math.toDegrees(Math.atan2(-dx,dz))-p.getYRot())/45),8);
                label="↑↗→↘↓↙←↖".substring(step,step+1)+"  "+goal.name+" · "+Math.round(distance)+" 格";
            }
            int x=g.guiWidth()/2,w=mc.font.width(label)/2+8;
            g.fill(x-w,5,x+w,23,0xcd281936);g.drawCenteredString(mc.font,label,x,10,0xffe9af);
        });
    }
}
