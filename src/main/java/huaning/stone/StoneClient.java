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
        PlacesClient.init(); Navigation.init(); ClientState.init();
        ClientPlayNetworking.registerGlobalReceiver(StonePackets.Menu.TYPE, (payload, context) ->
            context.client().execute(() -> {
                try { var menu=JsonParser.parseString(payload.json()).getAsJsonObject();
                    ClientState.INSTANCE.onMenu(menu);
                    if(menu.has("focus") && menu.get("focus").getAsBoolean())AtlasScreen.focus(menu.get("dim").getAsString(),menu.get("x").getAsInt(),menu.get("z").getAsInt());
                    else context.client().setScreen(new StoneScreen(menu)); }
                catch (RuntimeException ignored) { }
            }));
    }
    private static final class StoneScreen extends Screen {
        private final JsonObject data;
        private final long opened = net.minecraft.Util.getMillis();
        private boolean plaza;
        private int page;
        private String search = "";
        private int searchDelay;
        private static String pendingSearch;
        private static int pendingCursor = -1;
        StoneScreen(JsonObject data) {
            super(Component.literal("✦ 花柠魔法石 ✦"));
            this.data = data;
            this.plaza = data.get("plaza").getAsBoolean();
            this.page = data.get("page").getAsInt();
            this.search = data.has("search") ? data.get("search").getAsString() : "";
        }
        private String coords() { return data.get("x").getAsInt() + "|" + data.get("y").getAsInt() + "|" + data.get("z").getAsInt(); }
        private void send(String action, String value) { ClientPlayNetworking.send(new StonePackets.Action(action + "|" + coords() + "|" + value.replace("|", ""))); }
        @Override protected void init() {
            clearWidgets();
            int left = Math.max(4, (width - 280) / 2), top = Math.max(6, (height - 232) / 2);
            var personalBtn = addRenderableWidget(Button.builder(Component.literal("我的传送点"), b -> send("page", "personal:0")).bounds(left, top + 25, 138, 20).build());
            personalBtn.active = plaza;
            var plazaBtn = addRenderableWidget(Button.builder(Component.literal("共享传送广场"), b -> send("page", "public:0")).bounds(left + 142, top + 25, 138, 20).build());
            plazaBtn.active = !plaza;
            var searchBox = new net.minecraft.client.gui.components.EditBox(font, left, top + 48, 280, 18, Component.literal("搜索传送点"));
            searchBox.setMaxLength(24);
            searchBox.setHint(Component.literal("搜索传送点名称（收藏优先置顶）"));
            String boxVal = pendingSearch != null ? pendingSearch : search;
            searchBox.setValue(boxVal);
            searchBox.setResponder(v -> {
                search = v;
                searchDelay = 5;
            });
            addRenderableWidget(searchBox);
            if (pendingCursor >= 0) {
                setFocused(searchBox);
                searchBox.setCursorPosition(Math.min(pendingCursor, boxVal.length()));
                pendingSearch = null;
                pendingCursor = -1;
            }
            JsonArray list = data.getAsJsonArray("entries");
            int perPage = 5;
            int pages = Math.max(1, data.get("pages").getAsInt());
            String currentDim = data.has("dim") ? data.get("dim").getAsString() : "";
            for (int i = 0; i < perPage; i++) {
                if (i >= list.size()) break;
                JsonObject item = list.get(i).getAsJsonObject();
                boolean fav = item.has("fav") && item.get("fav").getAsBoolean();
                String itemDim = item.has("world") ? item.get("world").getAsString() : "";
                String dimTag = !itemDim.isEmpty() && !itemDim.equals(currentDim) ? "[" + Navigation.dimName(itemDim) + "] " : "";
                String label = (fav ? "★ " : "")
                        + dimTag
                        + (item.has("status") ? "[" + item.get("status").getAsString() + "] " : "")
                        + item.get("name").getAsString() + "  (" + item.get("x").getAsInt() + ", " + item.get("z").getAsInt() + ")";
                String id = item.get("id").getAsString();
                boolean canUnlist = plaza && data.get("moderator").getAsBoolean();
                int rowY = top + 70 + i * 23;
                addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(label, canUnlist ? 190 : 256)), b -> {
                    PlacesClient.detail(this, data, item);
                }).bounds(left, rowY, canUnlist ? 215 : 280, 20).build());
                if (canUnlist) addRenderableWidget(Button.builder(Component.literal("下架"), b -> send("unlist", id)).bounds(left + 220, rowY, 60, 20).build());
            }
            int foot = Math.min(height - 46, top + 70 + perPage * 23 + 3);
            var prevBtn = addRenderableWidget(Button.builder(Component.literal("‹"), b -> send("page", (plaza ? "public:" : "personal:") + Math.max(0, page - 1))).bounds(left, foot, 45, 20).build());
            prevBtn.active = page > 0;
            addRenderableWidget(Button.builder(Component.literal((page + 1) + " / " + pages), b -> {}).bounds(left + 50, foot, 80, 20).build()).active = false;
            var nextBtn = addRenderableWidget(Button.builder(Component.literal("›"), b -> send("page", (plaza ? "public:" : "personal:") + Math.min(pages - 1, page + 1))).bounds(left + 135, foot, 45, 20).build());
            nextBtn.active = page + 1 < pages;
            boolean isOwner = data.get("owner").getAsBoolean();
            if (isOwner) {
                boolean shared = data.get("shared").getAsBoolean();
                addRenderableWidget(Button.builder(Component.literal(shared ? "共享：开" : "共享：关"), b -> send("share", Boolean.toString(!shared))).bounds(left + 185, foot, 95, 20).build());
            }
            int bottom = Math.min(height - 23, foot + 23);
            if (isOwner) {
                addRenderableWidget(Button.builder(Component.literal("在地图查看"), b -> AtlasScreen.focus(data.get("dim").getAsString(), data.get("x").getAsInt(), data.get("z").getAsInt())).bounds(left, bottom, 92, 20).build());
                addRenderableWidget(Button.builder(Component.literal("管理石碑"), b -> PlacesClient.edit(this, data)).bounds(left + 94, bottom, 92, 20).build());
                addRenderableWidget(Button.builder(Component.literal("关闭"), b -> onClose()).bounds(left + 188, bottom, 92, 20).build());
            } else {
                addRenderableWidget(Button.builder(Component.literal("在地图查看"), b -> AtlasScreen.focus(data.get("dim").getAsString(), data.get("x").getAsInt(), data.get("z").getAsInt())).bounds(left, bottom, 138, 20).build());
                addRenderableWidget(Button.builder(Component.literal("关闭"), b -> onClose()).bounds(left + 142, bottom, 138, 20).build());
            }
        }
        @Override public void tick() {
            if (searchDelay > 0 && --searchDelay == 0) {
                if (getFocused() instanceof net.minecraft.client.gui.components.EditBox box) {
                    pendingSearch = box.getValue();
                    pendingCursor = box.getCursorPosition();
                }
                send("search", search);
            }
        }
        @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            g.fill(0, 0, width, height, 0xE5120923);
            int left = Math.max(4, (width - 280) / 2), top = Math.max(6, (height - 232) / 2);
            g.fill(left - 8, top - 4, left + 288, top + 234, 0x881C0E34);
            g.renderOutline(left - 8, top - 4, 296, 238, 0x66C89B58);
            g.drawCenteredString(font, title, left + 140, top + 7, 0xE8C66A);
            super.render(g, mouseX, mouseY, partialTick);
            double t = Math.min(1, (net.minecraft.Util.getMillis() - opened) / 320.0);
            int half = (int) (105 * (1 - Math.pow(1 - t, 3)));
            g.fill(left + 140 - half, top + 19, left + 140 + half, top + 20, 0xffc89b58);
            if (data.getAsJsonArray("entries").isEmpty()) {
                g.drawCenteredString(font, search.isEmpty() ? "暂无可用传送点" : "没有匹配的传送点", left + 140, top + 122, 0xBFA8D6);
            }
        }
        @Override public boolean isPauseScreen() { return false; }
    }
}
