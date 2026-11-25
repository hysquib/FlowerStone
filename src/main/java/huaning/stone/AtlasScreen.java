package huaning.stone;

import com.google.gson.*;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class AtlasScreen extends Screen {
    private static KeyMapping key;
    private double x,z,scale=1;
    private String dim;
    private JsonObject data;
    static void focus(String dim,int x,int z){
        var mc=Minecraft.getInstance();var map=new AtlasScreen(mc);map.dim=dim;map.x=x;map.z=z;mc.setScreen(map);
    }
    private boolean stoneSelected;
    private int age;
    private JsonObject selected;
    private AtlasScreen(Minecraft mc){super(Component.literal("花柠星图"));center(mc);}
    private void center(Minecraft mc){x=mc.player.getX();z=mc.player.getZ();dim=mc.level.dimension().location().toString();selected=null;}
    static void register(){
        AtlasTerrain.register();
        key=KeyBindingHelper.registerKeyBinding(new KeyMapping("key.flowerstone.atlas",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_M,"key.categories.misc"));
        ClientTickEvents.END_CLIENT_TICK.register(mc->{
            AtlasTerrain.tick(mc);
            while(key.consumeClick())if(mc.screen==null && mc.player!=null)mc.setScreen(new AtlasScreen(mc));
        });
        ClientPlayNetworking.registerGlobalReceiver(StonePackets.Atlas.TYPE,(p,c)->c.client().execute(()->{
            if(c.client().screen instanceof AtlasScreen screen){var reply=JsonParser.parseString(p.json()).getAsJsonObject();
                if(reply.has("dimension") && screen.dim.equals(reply.get("dimension").getAsString()))screen.data=reply;}
        }));
    }
    private void send(String msg){if(ClientPlayNetworking.canSend(StonePackets.AtlasAction.TYPE))ClientPlayNetworking.send(new StonePackets.AtlasAction(msg));}
    private void refresh(){send("map "+dim+" "+(int)Math.floor(x)+" "+(int)Math.floor(z)+" "+(int)(Math.max(width,height)/scale+16));}
    @Override protected void init(){refresh();}
    @Override public void tick(){if(++age%20==0)refresh();}
    private int sx(double wx){return (int)Math.floor(width/2.0+(wx-x)*scale);}
    private int sz(double wz){return (int)Math.floor(height/2.0+(wz-z)*scale);}
    private double wx(double pixel){return x+(pixel-width/2.0)/scale;}
    private double wz(double pixel){return z+(pixel-height/2.0)/scale;}
    private List<JsonObject> pins(String type){var list=new ArrayList<JsonObject>();if(data!=null)for(var item:data.getAsJsonArray(type))list.add(item.getAsJsonObject());return list;}
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        g.fill(0,0,width,height,0xff191326);
        var layer=AtlasTerrain.layer(dim);
        int left=(int)Math.floor(wx(0)/16),right=(int)Math.floor(wx(width)/16),top=(int)Math.floor(wz(0)/16),bottom=(int)Math.floor(wz(height)/16);
        // Iterate the smaller set when viewing a large, mostly unexplored area.
        if((long)(right-left+1)*(bottom-top+1)>layer.size()){
            for(var e:layer.entrySet()){long k=e.getKey();int a=(int)(k>>32),b=(int)k;if(a>=left&&a<=right&&b>=top&&b<=bottom)drawTile(g,a,b,e.getValue());}
        }else for(int a=left;a<=right;a++)for(int b=top;b<=bottom;b++){var colors=AtlasTerrain.tile(layer,a,b);if(colors!=null)drawTile(g,a,b,colors);}
        for(String type:List.of("stones","players"))for(var p:pins(type)){
            if(!dim.equals(p.get("dim").getAsString()))continue;
            int a=sx(p.get("x").getAsInt()),b=sz(p.get("z").getAsInt());if(a<0||b<20||a>width||b>height-24)continue;
            boolean player=type.equals("players");int color=player?0xff78eedb:0xffffcc71;
            if(player && p.get("id").getAsString().equals(minecraft.player.getUUID().toString())){
                double phase=(net.minecraft.Util.getMillis()%1800L)/1800.0;
                int radius=4+(int)(phase*5),alpha=(int)(120*(1-phase));
                g.renderOutline(a-radius,b-radius,radius*2+1,radius*2+1,(alpha<<24)|0x78eedb);
            }
            g.fill(a-3,b-3,a+4,b+4,0xff261932);g.fill(a-2,b-2,a+3,b+3,color);
            if(!player)g.drawString(font,PlaceIcons.icon(p.get("name").getAsString()),a-3,b-4,color);
            if(player || Math.abs(a-mx)+Math.abs(b-my)<18)g.drawString(font,p.get("name").getAsString(),a+5,b-4,color);
        }
        if(data!=null && data.has("markers")) for(var element:data.getAsJsonArray("markers")) {
            var marker=element.getAsJsonObject();
            int px=sx(marker.get("x").getAsInt()), pz=sz(marker.get("z").getAsInt());
            if(px>=0 && px<width && pz>=20 && pz<height-23) {
                g.drawString(font,marker.get("icon").getAsString(),px-3,pz-4,0xffffafda);
                if(Math.abs(px-mx)+Math.abs(pz-my)<18)
                    g.drawString(font,marker.get("name").getAsString()+(marker.get("shared").getAsBoolean()?" [共享]":""),px+6,pz-4,0xffffddec);
            }
        }
        if(data!=null && data.has("death")) {
            var death=data.getAsJsonObject("death");
            if(dim.equals(death.get("dim").getAsString())) {
                int dx=sx(death.get("x").getAsInt()), dz=sz(death.get("z").getAsInt());
                if(dx>=0 && dx<width && dz>=20 && dz<height-23) {
                    g.fill(dx-4,dz-4,dx+5,dz+5,0xffa83b66);
                    g.drawString(font,"✝",dx-3,dz-4,0xffffeeee);
                    if(Math.abs(dx-mx)+Math.abs(dz-my)<18) g.drawString(font,"上次死亡 Y="+death.get("y").getAsInt(),dx+7,dz-4,0xffffc8cf);
                }
            }
        }
        g.fill(0,0,width,19,0xf0322045);g.drawString(font,"✦ 花柠星图  "+dim,6,6,0xffe7bb);
        g.fill(width-86,0,width,19,0xff443057);g.drawString(font,"☆ 收藏",width-82,6,0xffe7bb);g.drawString(font,"✿ 手账",width-41,6,0xffe7bb);
        g.fill(0,height-23,width,height,0xf0322045);
        String footer=selected==null?"拖动平移 · 滚轮缩放 · R 回到自己 · Tab 切换维度 · Del 清死亡点 · 右键标记 · V 光效":(stoneSelected?"导航到 "+selected.get("name").getAsString():"去找 "+selected.get("name").getAsString());
        g.drawString(font,footer,5,height-15,0xffecbd);
        if(selected!=null && stoneSelected)g.drawString(font,"☆ 收藏地点",width-72,height-15,0xffe7bb);
        if(selected!=null && !stoneSelected)g.drawString(font,"邀请对方过来",width/2+4,height-15,0xffecbd);
        if(selected==null && Navigation.active())g.drawString(font,"N 取消导航",width-70,24,0xffecbd);
        if(data!=null && data.get("more").getAsBoolean())g.drawString(font,"石点较多，请放大",5,22,0xffecbd);
    }
    private void drawTile(GuiGraphics g,int cx,int cz,int[] t){
        if(scale<=0.125){g.fill(sx(cx*16),sz(cz*16),sx(cx*16+16),sz(cz*16+16),t[5]);return;}
        for(int i=0;i<16;i++){int a=cx*16+(i%4)*4,b=cz*16+(i/4)*4;g.fill(sx(a),sz(b),sx(a+4),sz(b+4),t[i]);}
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        double a=wx(mx),b=wz(my);scale=Math.clamp(scale*Math.pow(1.5,dy),1.0/64,8);x+=a-wx(mx);z+=b-wz(my);return true;
    }
    @Override public boolean mouseDragged(double mx,double my,int button,double dx,double dy){
        if(button!=0)return false;x=Math.clamp(x-dx/scale,-30000000,30000000);z=Math.clamp(z-dy/scale,-30000000,30000000);return true;
    }
    @Override public boolean mouseClicked(double mx,double my,int button){
        if(button==1 && my>=19 && my<height-23) {
            if(hasShiftDown() && data!=null && data.has("markers")) {
                for(var element:data.getAsJsonArray("markers")) {
                    var marker=element.getAsJsonObject();
                    double distance=Math.pow(sx(marker.get("x").getAsInt())-mx,2)+Math.pow(sz(marker.get("z").getAsInt())-my,2);
                    if(distance<81 && marker.get("mine").getAsBoolean()) {
                        var q=new JsonObject();q.addProperty("op","remove");q.add("id",marker.get("id"));send("mark "+q);return true;
                    }
                }
                return true;
            }
            minecraft.setScreen(new MarkerEditor(this,dim,(int)Math.floor(wx(mx)),(int)Math.floor(wz(my))));return true;
        }
        if(button!=0)return false;
        if(my<19 && mx>=width-86){BookScreen.open(this,mx>=width-43,null);return true;}
        if(my>=height-23 && mx>=width-75 && selected!=null && stoneSelected){BookScreen.open(this,false,selected);return true;}
        if(my>=height-23 && selected!=null){if(stoneSelected)Navigation.start(dim,selected.get("x").getAsInt(),selected.get("z").getAsInt(),selected.get("name").getAsString());else send((mx<width/2?"go ":"invite ")+selected.get("id").getAsString());onClose();return true;}
        selected=null;double best=81;
        for(String type:List.of("players","stones"))for(var p:pins(type)){if(!dim.equals(p.get("dim").getAsString())||p.get("id").getAsString().equals(minecraft.player.getUUID().toString()))continue;
            double d=Math.pow(sx(p.get("x").getAsInt())-mx,2)+Math.pow(sz(p.get("z").getAsInt())-my,2);
            if(d<best){selected=p;stoneSelected=type.equals("stones");best=d;}
        }return true;
    }
    @Override public boolean keyPressed(int code,int scan,int mods){
        if(code==GLFW.GLFW_KEY_V){RitualOverlay.nextStyle();minecraft.player.displayClientMessage(Component.literal("传送光效："+RitualOverlay.styleName()),true);return true;}
        if(code==GLFW.GLFW_KEY_N){Navigation.stop();return true;}
        if(code==GLFW.GLFW_KEY_DELETE && data!=null && data.has("death")){send("clear-death");data.remove("death");return true;}
        if(key.matches(code,scan)){onClose();return true;}
        if(code==GLFW.GLFW_KEY_R){center(minecraft);refresh();return true;}
        if(code==GLFW.GLFW_KEY_TAB && data!=null){
            var dims=new TreeSet<String>();dims.add(minecraft.level.dimension().location().toString());for(var p:pins("players"))dims.add(p.get("dim").getAsString());
            if(data.has("death"))dims.add(data.getAsJsonObject("death").get("dim").getAsString());
            String next=dims.higher(dim);dim=next==null?dims.first():next;selected=null;
            for(var p:pins("players"))if(dim.equals(p.get("dim").getAsString())){x=p.get("x").getAsInt();z=p.get("z").getAsInt();break;}
            data=null;refresh();return true;
        }return super.keyPressed(code,scan,mods);
    }
    private static final class MarkerEditor extends Screen {
        private final AtlasScreen parent; private final String dim; private final int x,z;
        private net.minecraft.client.gui.components.EditBox name;
        private int icon; private boolean shared;
        private final String[] icons={"◆","⌂","✿","★"};
        MarkerEditor(AtlasScreen parent,String dim,int x,int z){super(Component.literal("添加地图标记"));this.parent=parent;this.dim=dim;this.x=x;this.z=z;}
        @Override protected void init(){
            int x0=width/2-100,y=height/2-35;
            name=new net.minecraft.client.gui.components.EditBox(font,x0,y,200,20,Component.literal("标记名称"));
            name.setMaxLength(24);name.setValue("新地点");addRenderableWidget(name);
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.literal("图标: "+icons[icon]),b->{icon=(icon+1)%icons.length;b.setMessage(Component.literal("图标: "+icons[icon]));}).bounds(x0,y+25,95,20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.literal("私人"),b->{shared=!shared;b.setMessage(Component.literal(shared?"共享":"私人"));}).bounds(x0+105,y+25,95,20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.literal("保存"),b->{
                var q=new JsonObject();q.addProperty("op","add");q.addProperty("name",name.getValue());
                q.addProperty("dim",dim);q.addProperty("x",x);q.addProperty("z",z);q.addProperty("icon",icons[icon]);q.addProperty("shared",shared);
                parent.send("mark "+q);minecraft.setScreen(parent);
            }).bounds(x0,y+50,95,20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.literal("取消"),b->onClose()).bounds(x0+105,y+50,95,20).build());
        }
        @Override public void render(GuiGraphics g,int mx,int my,float dt){super.render(g,mx,my,dt);g.drawCenteredString(font,title,width/2,height/2-50,0xffe7bb);}
        @Override public void onClose(){minecraft.setScreen(parent);}
        @Override public boolean isPauseScreen(){return false;}
    }
    @Override public boolean isPauseScreen(){return false;}
}
