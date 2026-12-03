package huaning.stone;

import com.google.gson.*;
import com.mojang.blaze3d.platform.NativeImage;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Base64;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;

final class PlacesClient {
    private record Shot(PlacePage page,int ticks){}
    private static Shot shot;
    static void init(){
        ClientPlayConnectionEvents.DISCONNECT.register((h,c)->shot=null);
        ClientPlayNetworking.registerGlobalReceiver(StonePackets.PlaceReply.TYPE, (m, c) -> c.client().execute(() -> {
            if (c.client().screen instanceof BookScreen book) {
                try {
                    var reply = JsonParser.parseString(m.json()).getAsJsonObject();
                    if (reply.has("rows")) book.receive(reply);
                } catch (RuntimeException ignored) { }
                return;
            }
            if (c.client().screen instanceof AccessPage access) {
                try {
                    var r = JsonParser.parseString(m.json()).getAsJsonObject();
                    if (r.has("access") && r.get("access").getAsBoolean() && r.has("id") && access.id.equals(r.get("id").getAsString())) {
                        access.receive(r);
                    }
                } catch (RuntimeException ignored) { }
                return;
            }
            if (!(c.client().screen instanceof PlacePage page)) return;
            try {
                var r = JsonParser.parseString(m.json()).getAsJsonObject();
                if (!r.has("id") || !page.id.equals(r.get("id").getAsString())) return;
                String value = r.get("photo").getAsString();
                if (value.isEmpty()) page.status = "暂无地点封面"; else page.preview(Base64.getDecoder().decode(value));
            } catch (Exception ex) { page.status = "封面读取失败"; }
        }));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (shot == null) return;
            if (mc.player == null || mc.screen != null) { shot = null; return; }
            if (shot.ticks > 0) { shot = new Shot(shot.page, shot.ticks - 1); return; }
            var page = shot.page; shot = null;
            try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                int w = image.getWidth(), h = image.getHeight(), cw = Math.min(w, h * 16 / 9), ch = Math.min(h, w * 9 / 16);
                var small = new BufferedImage(160, 90, BufferedImage.TYPE_INT_RGB);
                for (int y = 0; y < 90; y++) for (int x = 0; x < 160; x++) {
                    int c = image.getPixelRGBA((w - cw) / 2 + x * cw / 160, (h - ch) / 2 + y * ch / 90);
                    small.setRGB(x, y, ((c & 255) << 16) | (c & 0xff00) | ((c >> 16) & 255));
                }
                var out = new ByteArrayOutputStream(); ImageIO.write(small, "JPEG", out);
                if (out.size() > StoneSnapshotStore.MAX_BYTES) throw new IOException();
                page.pending = out.toByteArray();
                page.preview(page.pending);
            } catch (Exception e) {
                page.status = "拍摄失败，请重试";
            } finally {
                mc.setScreen(page);
            }
        });
    }
    static void detail(Screen parent, JsonObject source, JsonObject item) {
        var page = new PlacePage(parent, source, item, false); Minecraft.getInstance().setScreen(page); page.request("view");
    }
    static void edit(Screen parent, JsonObject source) { Minecraft.getInstance().setScreen(new PlacePage(parent, source, null, true)); }
    static void access(Screen parent, String id, String label) { Minecraft.getInstance().setScreen(new AccessPage(parent, id, label)); }
    private static final class PlacePage extends Screen {
        final Screen parent; final JsonObject source, item; final boolean edit; final String id;
        String name, icon, status; EditBox field; byte[] pending; ResourceLocation texture; int tw, th; long previewStart;
        PlacePage(Screen parent, JsonObject source, JsonObject item, boolean edit) {
            super(Component.literal(edit ? "管理魔法石" : "地点详情")); this.parent = parent; this.source = source; this.item = item; this.edit = edit;
            this.id = (edit ? source.get("sourceId") : item.get("id")).getAsString();
            String label = (edit ? source : item).get("name").getAsString(); name = PlaceIcons.plain(label); icon = PlaceIcons.icon(label); status = edit ? "拍摄后可预览并保存" : "正在读取封面…";
        }
        void request(String op) {
            var q = new JsonObject(); q.addProperty("op", op); q.addProperty("id", id);
            if (op.equals("rename")) {
                String trimmed = field.getValue().strip();
                q.addProperty("name", trimmed); q.addProperty("icon", icon);
                if (!trimmed.isEmpty()) {
                    source.addProperty("name", icon + " " + trimmed);
                    status = "名称已保存";
                }
            }
            if (op.equals("photo")) q.addProperty("photo", Base64.getEncoder().encodeToString(pending));
            ClientPlayNetworking.send(new StonePackets.Place(q.toString()));
        }
        void preview(byte[] bytes) throws IOException {
            var image = ImageIO.read(new ByteArrayInputStream(bytes)); if (image == null || image.getWidth() > 256 || image.getHeight() > 144) throw new IOException();
            free(); previewStart = net.minecraft.Util.getMillis(); tw = image.getWidth(); th = image.getHeight(); var nativeImage = new NativeImage(tw, th, false);
            for (int y = 0; y < th; y++) for (int x = 0; x < tw; x++) { int rgb = image.getRGB(x, y); nativeImage.setPixelRGBA(x, y, 0xff000000 | (rgb & 255) << 16 | (rgb & 0xff00) | (rgb >> 16 & 255)); }
            texture = minecraft.getTextureManager().register("flowerstone_cover", new DynamicTexture(nativeImage)); status = "";
        }
        void free() { if (texture != null) { minecraft.getTextureManager().release(texture); texture = null; } }
        @Override public void removed() { free(); }
        @Override public void onClose() { minecraft.setScreen(parent); }
        void button(String text, int x, int y, int w, Runnable act) { addRenderableWidget(Button.builder(Component.literal(text), b -> act.run()).bounds(x, y, w, 18).build()); }
        int base() { return Math.max(2, (height - 196) / 2); }
        @Override protected void init() {
            int x = width / 2 - 112, y = base();
            if (edit) {
                field = new EditBox(font, x, y + 21, 162, 18, Component.literal("地点名称")); field.setMaxLength(30); field.setValue(name); field.setResponder(v -> name = v); addRenderableWidget(field);
                addRenderableWidget(Button.builder(Component.literal(icon), b -> { icon = PlaceIcons.ALL.get((PlaceIcons.ALL.indexOf(icon) + 1) % PlaceIcons.ALL.size()); b.setMessage(Component.literal(icon)); }).bounds(x + 165, y + 21, 59, 18).build());
                button("保存名字和图标", x, y + 42, 110, () -> request("rename"));
                button("拍摄封面", x + 113, y + 42, 111, () -> { minecraft.setScreen(null); shot = new Shot(this, 12); });
                button("访客权限", x, y + 140, 224, () -> minecraft.setScreen(new AccessPage(this, id, icon + " " + name)));
                if (pending != null) button("使用这张封面", x, y + 162, 110, () -> { request("photo"); onClose(); });
            } else {
                button("☆ 私人收藏", x, y + 123, 224, () -> BookScreen.open(this, false, item));
                button("在地图查看",x,y+145,110,()->AtlasScreen.focus(item.get("world").getAsString(),item.get("x").getAsInt(),item.get("z").getAsInt()));
                button("导航到这里",x+113,y+145,111,()->{Navigation.start(item.get("world").getAsString(),item.get("x").getAsInt(),item.get("z").getAsInt(),icon+" "+name);minecraft.setScreen(null);});
                button("传送到这里",x,y+167,110,()->{String coords=source.get("x")+"|"+source.get("y")+"|"+source.get("z");ClientPlayNetworking.send(new StonePackets.Action("travel|"+coords+"|"+id));minecraft.setScreen(null);});
            }
            button("返回",x+113,y+(edit?162:167),111,this::onClose);
        }
        @Override public void render(GuiGraphics g,int mx,int my,float dt){
            super.render(g,mx,my,dt);int y=base();g.drawCenteredString(font,edit?title:Component.literal(icon+" "+name+(item.has("status")?" · "+item.get("status").getAsString():"")),width/2,y+5,0xffe9af);
            int cy=y+(edit?65:29);
            if(texture!=null)g.blit(texture,width/2-80,cy,160,90,0,0,tw,th,tw,th);
            if(texture!=null){int a=(int)(150*Math.max(0,1-(net.minecraft.Util.getMillis()-previewStart)/300.0));if(a>0)g.fill(width/2-80,cy,width/2+80,cy+90,(a<<24)|0x281936);}
            else g.drawCenteredString(font,status,width/2,cy+37,0xe9cfad);
        }
        @Override public boolean isPauseScreen(){return false;}
    }
    private static final class AccessPage extends Screen {
        final Screen parent; final String id, label;
        boolean restricted; JsonArray players = new JsonArray(); int page;
        AccessPage(Screen parent, String id, String label) {
            super(Component.literal("访客权限")); this.parent = parent; this.id = id; this.label = label;
        }
        void send(JsonObject q) {
            q.addProperty("id", id);
            ClientPlayNetworking.send(new StonePackets.Place(q.toString()));
        }
        void receive(JsonObject r) {
            restricted = r.has("restricted") && r.get("restricted").getAsBoolean();
            players = r.has("players") && r.get("players").isJsonArray() ? r.getAsJsonArray("players") : new JsonArray();
            clearWidgets(); layout();
        }
        @Override protected void init() {
            layout();
            var q = new JsonObject(); q.addProperty("op", "access-view"); send(q);
        }
        void layout() {
            int x = width / 2 - 112, y = Math.max(8, (height - 196) / 2);
            addRenderableWidget(Button.builder(Component.literal(restricted ? "模式：仅受邀玩家" : "模式：所有人可用"), b -> {
                var q = new JsonObject(); q.addProperty("op", "access-mode"); q.addProperty("restricted", !restricted); send(q);
            }).bounds(x, y + 22, 224, 20).build());
            int perPage = 4;
            int pages = Math.max(1, (players.size() + perPage - 1) / perPage);
            page = Math.max(0, Math.min(page, pages - 1));
            for (int i = 0; i < perPage; i++) {
                int idx = page * perPage + i;
                if (idx >= players.size()) break;
                var p = players.get(idx).getAsJsonObject();
                String uid = p.get("id").getAsString();
                String pname = p.get("name").getAsString();
                boolean allowed = p.get("allowed").getAsBoolean();
                var btn = addRenderableWidget(Button.builder(Component.literal((allowed ? "[✓] " : "[  ] ") + pname), b -> {
                    var q = new JsonObject(); q.addProperty("op", "access-toggle"); q.addProperty("target", uid); q.addProperty("allow", !allowed); send(q);
                }).bounds(x, y + 48 + i * 22, 224, 20).build());
                btn.active = restricted;
            }
            var prev = addRenderableWidget(Button.builder(Component.literal("‹"), b -> { page = Math.max(0, page - 1); clearWidgets(); layout(); }).bounds(x, y + 140, 40, 20).build());
            prev.active = page > 0;
            addRenderableWidget(Button.builder(Component.literal((page + 1) + " / " + pages), b -> {}).bounds(x + 44, y + 140, 50, 20).build()).active = false;
            var next = addRenderableWidget(Button.builder(Component.literal("›"), b -> { page = Math.min(pages - 1, page + 1); clearWidgets(); layout(); }).bounds(x + 98, y + 140, 40, 20).build());
            next.active = page + 1 < pages;
            addRenderableWidget(Button.builder(Component.literal("返回"), b -> onClose()).bounds(x + 144, y + 140, 80, 20).build());
        }
        @Override public void render(GuiGraphics g, int mx, int my, float dt) {
            super.render(g, mx, my, dt);
            int y = Math.max(8, (height - 196) / 2);
            g.drawCenteredString(font, "访客权限 · " + label, width / 2, y + 6, 0xffe9af);
            if (players.isEmpty()) g.drawCenteredString(font, restricted ? "暂无其他在线玩家" : "切换为「仅受邀玩家」后可管理白名单", width / 2, y + 86, 0xe4cce9);
        }
        @Override public void onClose() { minecraft.setScreen(parent); }
        @Override public boolean isPauseScreen() { return false; }
    }
}
