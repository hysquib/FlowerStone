package huaning.stone;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class StoneClient implements ClientModInitializer {
    @Override public void onInitializeClient() {
        AtlasScreen.register();
        RitualOverlay.init();
        PlacesClient.init(); Navigation.init();
        ClientPlayNetworking.registerGlobalReceiver(StonePackets.Menu.TYPE, (payload, context) ->
            context.client().execute(() -> {
                try { var menu=JsonParser.parseString(payload.json()).getAsJsonObject();
                    if(menu.has("focus") && menu.get("focus").getAsBoolean())AtlasScreen.focus(menu.get("dim").getAsString(),menu.get("x").getAsInt(),menu.get("z").getAsInt());
                    else context.client().setScreen(new StoneScreen(menu)); }
                catch (RuntimeException ignored) { }
            }));
    }
    private static final class StoneScreen extends Screen {
        private final JsonObject data;
        private final long opened=net.minecraft.Util.getMillis();
        private boolean plaza;
        private int page;
        StoneScreen(JsonObject data) { super(Component.literal("✦ 花柠魔法石 ✦")); this.data = data; this.plaza = data.get("plaza").getAsBoolean(); this.page = data.get("page").getAsInt(); }
        private String coords() { return data.get("x").getAsInt()+"|"+data.get("y").getAsInt()+"|"+data.get("z").getAsInt(); }
        private void send(String action, String value) { ClientPlayNetworking.send(new StonePackets.Action(action+"|"+coords()+"|"+value)); }
        @Override protected void init() {
            clearWidgets();
            int left = Math.max(4, (width - 280) / 2), top = Math.max(6, (height - 210) / 2);
            addRenderableWidget(Button.builder(Component.literal("我的传送点"), b -> send("page", "personal:0")).bounds(left, top+25, 135, 20).build());
            addRenderableWidget(Button.builder(Component.literal("共享传送广场"), b -> send("page", "public:0")).bounds(left+140, top+25, 140, 20).build());
            JsonArray list = data.getAsJsonArray("entries");
            int perPage = 5;
            int pages = data.get("pages").getAsInt();
            for (int i = 0; i < perPage; i++) {
                int index = i;
                if (index >= list.size()) break;
                JsonObject item = list.get(index).getAsJsonObject();
                String label = (item.has("status") ? "["+item.get("status").getAsString()+"] " : "") + item.get("name").getAsString() + "  (" + item.get("x").getAsInt() + ", " + item.get("z").getAsInt() + ")";
                String id = item.get("id").getAsString();
                boolean canUnlist = plaza && data.get("moderator").getAsBoolean();
                int rowY = top+50+i*23;
                addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(label, canUnlist ? 190 : 250)), b -> {
                    PlacesClient.detail(this,data,item);
                }).bounds(left, rowY, canUnlist ? 215 : 280, 20).build());
                if (canUnlist) addRenderableWidget(Button.builder(Component.literal("下架"), b -> send("unlist", id)).bounds(left+220, rowY, 60, 20).build());
            }
            int foot = Math.min(height - 45, top + 50 + perPage*23 + 2);
            addRenderableWidget(Button.builder(Component.literal("‹"), b -> send("page", (plaza ? "public:" : "personal:") + Math.max(0, page-1))).bounds(left, foot, 45, 20).build());
            addRenderableWidget(Button.builder(Component.literal((page+1)+" / "+pages), b -> {}).bounds(left+50, foot, 80, 20).build()).active = false;
            addRenderableWidget(Button.builder(Component.literal("›"), b -> send("page", (plaza ? "public:" : "personal:") + Math.min(pages-1, page+1))).bounds(left+135, foot, 45, 20).build());
            if (data.get("owner").getAsBoolean()) {
                boolean shared = data.get("shared").getAsBoolean();
                addRenderableWidget(Button.builder(Component.literal(shared ? "共享：开" : "共享：关"), b -> send("share", Boolean.toString(!shared))).bounds(left+185, foot, 95, 20).build());
            }
            int bottom=Math.min(height-21,foot+22);
            addRenderableWidget(Button.builder(Component.literal("在地图查看"), b->AtlasScreen.focus(data.get("dim").getAsString(),data.get("x").getAsInt(),data.get("z").getAsInt())).bounds(left,bottom,94,20).build());
            if(data.get("owner").getAsBoolean())addRenderableWidget(Button.builder(Component.literal("管理石碑"), b->PlacesClient.edit(this,data)).bounds(left+96,bottom,90,20).build());
            addRenderableWidget(Button.builder(Component.literal("关闭"),b->onClose()).bounds(left+188,bottom,92,20).build());
        }
        @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            g.fill(0, 0, width, height, 0xE5120923);
            int left = Math.max(4, (width-280)/2), top = Math.max(6, (height-210)/2);
            g.drawCenteredString(font, title, left+140, top+9, 0xE8C66A);
            super.render(g, mouseX, mouseY, partialTick);
            double t=Math.min(1,(net.minecraft.Util.getMillis()-opened)/320.0);
            int half=(int)(105*(1-Math.pow(1-t,3)));
            g.fill(left+140-half,top+21,left+140+half,top+22,0xffc89b58);
        }
        @Override public boolean isPauseScreen() { return false; }
    }
}
