package huaning.stone;

import net.fabricmc.fabric.api.client.networking.v1.*;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.Util;

final class RitualOverlay {
    private static String token;
    private static long start,release,stampStart;
    private static String stamp;
    private static boolean rendered,ack;
    private static double releaseAlpha;
    static void init(){
        ClientPlayNetworking.registerGlobalReceiver(StonePackets.Ritual.TYPE,(msg,ctx)->ctx.client().execute(()->{
            String[] parts=msg.json().split(" ",2);if(parts.length!=2)return;
            if(parts[0].equals("stamp")){stamp=parts[1];stampStart=0;return;}
            if(parts[0].equals("start")){
                token=parts[1];start=Util.getMillis();release=0;rendered=false;ack=false;
            }else if(parts[0].equals("end") && parts[1].equals(token)){release=Util.getMillis();releaseAlpha=Math.clamp((release-start-680)/440.0,0,1);}
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((h,c)->{token=null;stamp=null;});
        HudRenderCallback.EVENT.register((g,delta)->{
            if(token==null){
                if(stamp!=null){
                    long time=Util.getMillis();
                    if(stampStart==0)stampStart=time;
                    long age=time-stampStart;
                    if(age>=2400){stamp=null;return;}
                    var font=Minecraft.getInstance().font;
                    String label="✿ 初访 · "+stamp;
                    int x=g.guiWidth()-font.width(label)-12,y=12+(int)(Math.max(0,180-age)/30);
                    g.fill(x-4,y-4,g.guiWidth()-5,y+12,0xdb452955);
                    g.drawString(font,label,x,y,0xffffd985);
                }
                return;
            }
            long now=Util.getMillis();
            double alpha=release==0?Math.clamp((now-start-680)/440.0,0,1):releaseAlpha*Math.clamp(1-(now-release)/520.0,0,1);
            if(release!=0 && alpha==0 || now-start>6500){token=null;return;}
            if(alpha>0){g.fill(0,0,g.guiWidth(),g.guiHeight(),((int)(255*alpha)<<24)|0xffffff);if(alpha>=1)rendered=true;}
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc->{
            if(token!=null && !ack && rendered && release==0){ack=true;ClientPlayNetworking.send(new StonePackets.Covered(token));}
        });
    }
}
