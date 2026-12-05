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
    static void focus(String dim, int x, int z) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        var map = new AtlasScreen(mc);
        map.dim = dim;
        map.x = x;
        map.z = z;
        mc.setScreen(map);
    }
    private enum PinType { STONE, PLAYER, MARKER, DEATH }
    private record MenuItem(String label, int color, Runnable action) {}
    private PinType selectedType;
    private boolean moreOpen;
    private int age;
    private JsonObject selected;
    private AtlasScreen(Minecraft mc) { super(Component.literal("花柠星图")); center(mc); }
    private void center(Minecraft mc) {
        if (mc.player == null || mc.level == null) { dim = "minecraft:overworld"; selected = null; return; }
        x = mc.player.getX();
        z = mc.player.getZ();
        dim = mc.level.dimension().location().toString();
        selected = null;
    }
    static void register() {
        AtlasTerrain.register();
        key = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.flowerstone.atlas", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, "key.categories.misc"));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            AtlasTerrain.tick(mc);
            while (key.consumeClick()) if (mc.screen == null && mc.player != null && mc.level != null) mc.setScreen(new AtlasScreen(mc));
        });
        ClientPlayNetworking.registerGlobalReceiver(StonePackets.Atlas.TYPE, (p, c) -> c.client().execute(() -> {
            try {
                var reply = JsonParser.parseString(p.json()).getAsJsonObject();
                ClientState.INSTANCE.onAtlas(reply);
                if (c.client().screen instanceof AtlasScreen screen
                        && reply.has("dimension") && screen.dim.equals(reply.get("dimension").getAsString())) {
                    screen.data = reply;
                }
            } catch (RuntimeException ignored) { }
        }));
    }
    private void send(String msg) { if (ClientPlayNetworking.canSend(StonePackets.AtlasAction.TYPE)) ClientPlayNetworking.send(new StonePackets.AtlasAction(msg)); }
    private void refresh() { send("map " + dim + " " + (int) Math.floor(x) + " " + (int) Math.floor(z) + " " + (int) (Math.max(width, height) / scale + 16)); }
    @Override protected void init() { refresh(); }
    @Override public void tick() { if (++age % 20 == 0) refresh(); }
    private int sx(double wx) { return (int) Math.floor(width / 2.0 + (wx - x) * scale); }
    private int sz(double wz) { return (int) Math.floor(height / 2.0 + (wz - z) * scale); }
    private double wx(double pixel) { return x + (pixel - width / 2.0) / scale; }
    private double wz(double pixel) { return z + (pixel - height / 2.0) / scale; }
    private List<JsonObject> pins(String type) {
        var list = new ArrayList<JsonObject>();
        if (data != null && data.has(type) && data.get(type).isJsonArray()) {
            for (var item : data.getAsJsonArray(type)) {
                if (item.isJsonObject()) list.add(item.getAsJsonObject());
            }
        }
        return list;
    }
    @Override public void render(GuiGraphics g, int mx, int my, float dt) {
        g.fill(0, 0, width, height, 0xff191326);
        var layer = AtlasTerrain.layer(dim);
        int left = (int) Math.floor(wx(0) / 16), right = (int) Math.floor(wx(width) / 16), top = (int) Math.floor(wz(0) / 16), bottom = (int) Math.floor(wz(height) / 16);
        // Iterate the smaller set when viewing a large, mostly unexplored area.
        if ((long) (right - left + 1) * (bottom - top + 1) > layer.size()) {
            for (var e : layer.entrySet()) { long k = e.getKey(); int a = (int) (k >> 32), b = (int) k; if (a >= left && a <= right && b >= top && b <= bottom) drawTile(g, a, b, e.getValue()); }
        } else for (int a = left; a <= right; a++) for (int b = top; b <= bottom; b++) { var colors = AtlasTerrain.tile(layer, a, b); if (colors != null) drawTile(g, a, b, colors); }
        String selfId = minecraft != null && minecraft.player != null ? minecraft.player.getUUID().toString() : "";
        for (String type : List.of("stones", "players")) for (var p : pins(type)) {
            if (!dim.equals(p.get("dim").getAsString())) continue;
            int a = sx(p.get("x").getAsInt()), b = sz(p.get("z").getAsInt()); if (a < 0 || b < 20 || a > width || b > height - 24) continue;
            boolean player = type.equals("players"); int color = player ? 0xff78eedb : 0xffffcc71;
            if (player && p.get("id").getAsString().equals(selfId)) {
                double phase = (net.minecraft.Util.getMillis() % 1800L) / 1800.0;
                int radius = 4 + (int) (phase * 5), alpha = (int) (120 * (1 - phase));
                g.renderOutline(a - radius, b - radius, radius * 2 + 1, radius * 2 + 1, (alpha << 24) | 0x78eedb);
            }
            g.fill(a - 3, b - 3, a + 4, b + 4, 0xff261932); g.fill(a - 2, b - 2, a + 3, b + 3, color);
            if (!player) g.drawString(font, PlaceIcons.icon(p.get("name").getAsString()), a - 3, b - 4, color);
            if (player || Math.abs(a - mx) + Math.abs(b - my) < 18) g.drawString(font, p.get("name").getAsString(), a + 5, b - 4, color);
        }
        if (data != null && data.has("markers") && data.get("markers").isJsonArray()) for (var element : data.getAsJsonArray("markers")) {
            if (!element.isJsonObject()) continue;
            var marker = element.getAsJsonObject();
            int px = sx(marker.get("x").getAsInt()), pz = sz(marker.get("z").getAsInt());
            if (px >= 0 && px < width && pz >= 20 && pz < height - 23) {
                g.drawString(font, marker.get("icon").getAsString(), px - 3, pz - 4, 0xffffafda);
                if (Math.abs(px - mx) + Math.abs(pz - my) < 18)
                    g.drawString(font, marker.get("name").getAsString() + (marker.get("shared").getAsBoolean() ? " [共享]" : ""), px + 6, pz - 4, 0xffffddec);
            }
        }
        if (data != null && data.has("death") && data.get("death").isJsonObject()) {
            var death = data.getAsJsonObject("death");
            if (dim.equals(death.get("dim").getAsString())) {
                int dx = sx(death.get("x").getAsInt()), dz = sz(death.get("z").getAsInt());
                if (dx >= 0 && dx < width && dz >= 20 && dz < height - 23) {
                    g.fill(dx - 4, dz - 4, dx + 5, dz + 5, 0xffa83b66);
                    g.drawString(font, "✝", dx - 3, dz - 4, 0xffffeeee);
                    if (Math.abs(dx - mx) + Math.abs(dz - my) < 18) g.drawString(font, "上次死亡 Y=" + death.get("y").getAsInt(), dx + 7, dz - 4, 0xffffc8cf);
                }
            }
        }
        if (selected != null && selected.has("x") && selected.has("z") && selected.has("dim") && dim.equals(selected.get("dim").getAsString())) {
            int selX = sx(selected.get("x").getAsInt()), selZ = sz(selected.get("z").getAsInt());
            if (selX >= 0 && selX < width && selZ >= 20 && selZ < height - 23) {
                double pulse = (net.minecraft.Util.getMillis() % 1200L) / 1200.0;
                int r = 6 + (int) (Math.sin(pulse * Math.PI) * 2);
                g.renderOutline(selX - r, selZ - r, r * 2 + 1, r * 2 + 1, 0xffffe599);
            }
        }
        g.fill(0, 0, width, 19, 0xf0322045);
        g.drawString(font, "✦ 花柠星图 · " + Navigation.dimName(dim), 6, 6, 0xffe7bb);
        int favX = width - 150, bookX = width - 108, moreX = width - 66;
        g.fill(favX, 0, width, 19, 0xff443057);
        if (my < 19 && mx >= favX) {
            int hlX = mx >= moreX ? moreX : mx >= bookX ? bookX : favX;
            int hlEnd = mx >= moreX ? width : mx >= bookX ? moreX : bookX;
            g.fill(hlX, 0, hlEnd, 19, 0x44ffffff);
        }
        g.drawString(font, "☆ 收藏", favX + 4, 6, 0xffe7bb);
        g.drawString(font, "✿ 手账", bookX + 4, 6, 0xffe7bb);
        g.drawString(font, (moreOpen ? "▴" : "▾") + " 更多功能", moreX + 4, 6, moreOpen ? 0xffffe599 : 0xffe7bb);
        if (data != null && data.has("pending") && data.get("pending").isJsonObject()) {
            g.fill(width - 6, 3, width - 2, 7, 0xff72df97);
        }
        if (my >= 19 && my < height - 23 && (!moreOpen || mx < width - 146)) {
            int cx = (int) Math.floor(wx(mx)), cz = (int) Math.floor(wz(my));
            StringBuilder coord = new StringBuilder("坐标 ").append(cx).append(", ").append(cz);
            if ("minecraft:overworld".equals(dim)) {
                coord.append("  |  下界 ").append(Math.floorDiv(cx, 8)).append(", ").append(Math.floorDiv(cz, 8));
            } else if ("minecraft:the_nether".equals(dim)) {
                coord.append("  |  主世界 ").append(cx * 8).append(", ").append(cz * 8);
            }
            if (minecraft != null && minecraft.player != null && minecraft.level != null
                    && dim.equals(minecraft.level.dimension().location().toString())) {
                long dist = Math.round(Math.hypot(cx - minecraft.player.getX(), cz - minecraft.player.getZ()));
                coord.append("  · ").append(dist).append(" 格");
            }
            String coordText = coord.toString();
            int cw = font.width(coordText) + 10;
            g.fill(4, 21, 4 + cw, 34, 0xb8241634);
            g.drawString(font, coordText, 9, 24, 0xffe8d5f5);
        }
        g.fill(0, height - 23, width, height, 0xf0322045);
        String footer = selected == null
                ? "拖动平移 · 滚轮缩放 · R 回到自己 · D 死亡点 · Tab 切维度 · 右键标记"
                : switch (selectedType) {
                    case STONE, MARKER -> "导航到 " + selected.get("name").getAsString();
                    case PLAYER -> "去找 " + selected.get("name").getAsString();
                    case DEATH -> "导航到 上次死亡点";
                };
        g.drawString(font, footer, 5, height - 15, 0xffecbd);
        if (selected != null) {
            if (selectedType == PinType.STONE) g.drawString(font, "☆ 收藏地点", width - 72, height - 15, 0xffe7bb);
            else if (selectedType == PinType.PLAYER) g.drawString(font, "邀请对方过来", width / 2 + 4, height - 15, 0xffecbd);
            else if (selectedType == PinType.MARKER && selected.has("mine") && selected.get("mine").getAsBoolean()) g.drawString(font, "✎ 修改标记", width - 72, height - 15, 0xffe7bb);
            else if (selectedType == PinType.DEATH) g.drawString(font, "清除死亡点", width - 72, height - 15, 0xffffc8cf);
        }
        if (selected == null && Navigation.active() && !moreOpen) g.drawString(font, "N 取消导航", width - 70, 24, 0xffecbd);
        if (data != null && data.has("more") && data.get("more").getAsBoolean()) g.drawString(font, "石点较多，请放大", 5, 38, 0xffecbd);
        if (moreOpen) renderMoreMenu(g, mx, my);
    }
    private List<MenuItem> moreMenuItems() {
        var items = new ArrayList<MenuItem>();
        if (data != null && data.has("pending") && data.get("pending").isJsonObject()) {
            var p = data.getAsJsonObject("pending");
            String token = p.get("token").getAsString();
            String from = p.get("from").getAsString();
            boolean invite = p.has("invite") && p.get("invite").getAsBoolean();
            String tag = font.plainSubstrByWidth(from, 52);
            items.add(new MenuItem("✓ 同意" + (invite ? "前往 " : " ") + tag, 0xff72df97, () -> {
                send("travel-accept " + token);
                data.remove("pending");
                moreOpen = false;
                onClose();
            }));
            items.add(new MenuItem("✕ 拒绝 " + tag + " 的请求", 0xfff48484, () -> {
                send("travel-deny " + token);
                data.remove("pending");
                moreOpen = false;
            }));
        }
        items.add(new MenuItem("↩ 返回上次位置", 0xffffe599, () -> {
            send("back");
            moreOpen = false;
            onClose();
        }));
        if (data != null && data.has("nearbyStone") && data.get("nearbyStone").isJsonObject()) {
            var ns = data.getAsJsonObject("nearbyStone");
            String sid = ns.get("id").getAsString();
            String sname = ns.get("name").getAsString();
            items.add(new MenuItem("🛡 附近石碑权限", 0xffc8e6ff, () -> {
                moreOpen = false;
                PlacesClient.access(this, sid, sname);
            }));
        }
        if (data != null && data.has("death") && data.get("death").isJsonObject()) {
            var death = data.getAsJsonObject("death");
            items.add(new MenuItem("✝ 定位上次死亡点", 0xffffc8cf, () -> {
                dim = death.get("dim").getAsString();
                x = death.get("x").getAsInt();
                z = death.get("z").getAsInt();
                selected = death;
                selectedType = PinType.DEATH;
                moreOpen = false;
                refresh();
            }));
        }
        if (Navigation.active()) {
            items.add(new MenuItem("✕ 取消当前导航", 0xffffd2a6, () -> {
                Navigation.stop();
                moreOpen = false;
            }));
        }
        items.add(new MenuItem("✦ 光效：" + RitualOverlay.styleName(), 0xffe8d5f5, () -> {
            RitualOverlay.nextStyle();
            if (minecraft != null && minecraft.player != null) {
                minecraft.player.displayClientMessage(Component.literal("传送光效：" + RitualOverlay.styleName()), true);
            }
        }));
        if (data != null && data.has("op") && data.get("op").getAsBoolean()) {
            items.add(new MenuItem("⚙ 服务器配置", 0xffa8e6cf, () -> {
                moreOpen = false;
                if (minecraft != null) {
                    JsonObject cfg = data.has("config") && data.get("config").isJsonObject()
                            ? data.getAsJsonObject("config").deepCopy() : new JsonObject();
                    minecraft.setScreen(new ConfigScreen(this, cfg));
                }
            }));
            items.add(new MenuItem("↻ 重载配置文件", 0xffd5f4e6, () -> {
                send("cfg-reload");
                moreOpen = false;
                refresh();
            }));
        }
        return items;
    }
    private void renderMoreMenu(GuiGraphics g, int mx, int my) {
        var items = moreMenuItems();
        int menuW = 140, itemH = 20;
        int menuX = width - menuW - 4, menuY = 21;
        int menuH = items.size() * itemH + 6;
        g.fill(menuX, menuY, menuX + menuW, menuY + menuH, 0xf2221433);
        g.renderOutline(menuX, menuY, menuW, menuH, 0xaac89b58);
        for (int i = 0; i < items.size(); i++) {
            int iy = menuY + 3 + i * itemH;
            boolean hovered = mx >= menuX + 2 && mx < menuX + menuW - 2 && my >= iy && my < iy + itemH;
            if (hovered) g.fill(menuX + 2, iy, menuX + menuW - 2, iy + itemH, 0x557b52a8);
            g.drawString(font, font.plainSubstrByWidth(items.get(i).label(), menuW - 12), menuX + 7, iy + 6, items.get(i).color());
        }
    }
    private void drawTile(GuiGraphics g, int cx, int cz, int[] t) {
        if (scale <= 0.125) { g.fill(sx(cx * 16), sz(cz * 16), sx(cx * 16 + 16), sz(cz * 16 + 16), t[5]); return; }
        for (int i = 0; i < 16; i++) { int a = cx * 16 + (i % 4) * 4, b = cz * 16 + (i / 4) * 4; g.fill(sx(a), sz(b), sx(a + 4), sz(b + 4), t[i]); }
    }
    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        double a = wx(mx), b = wz(my); scale = Math.clamp(scale * Math.pow(1.5, dy), 1.0 / 64, 8); x += a - wx(mx); z += b - wz(my); return true;
    }
    @Override public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (button != 0) return false; x = Math.clamp(x - dx / scale, -30000000, 30000000); z = Math.clamp(z - dy / scale, -30000000, 30000000); return true;
    }
    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && my < 19) {
            int favX = width - 150, bookX = width - 108, moreX = width - 66;
            if (mx >= moreX) { moreOpen = !moreOpen; return true; }
            if (mx >= bookX) { moreOpen = false; BookScreen.open(this, true, null); return true; }
            if (mx >= favX) { moreOpen = false; BookScreen.open(this, false, null); return true; }
        }
        if (moreOpen) {
            var items = moreMenuItems();
            int menuW = 140, itemH = 20;
            int menuX = width - menuW - 4, menuY = 21;
            int menuH = items.size() * itemH + 6;
            if (button == 0 && mx >= menuX && mx < menuX + menuW && my >= menuY && my < menuY + menuH) {
                int idx = (int) ((my - menuY - 3) / itemH);
                if (idx >= 0 && idx < items.size()) {
                    items.get(idx).action().run();
                }
                return true;
            }
            moreOpen = false;
            return true;
        }
        if (button == 1 && my >= 19 && my < height - 23) {
            if (data != null && data.has("markers") && data.get("markers").isJsonArray()) {
                for (var element : data.getAsJsonArray("markers")) {
                    if (!element.isJsonObject()) continue;
                    var marker = element.getAsJsonObject();
                    double distance = Math.pow(sx(marker.get("x").getAsInt()) - mx, 2) + Math.pow(sz(marker.get("z").getAsInt()) - my, 2);
                    if (distance < 81 && marker.has("mine") && marker.get("mine").getAsBoolean()) {
                        if (hasShiftDown()) {
                            var q = new JsonObject(); q.addProperty("op", "remove"); q.add("id", marker.get("id")); send("mark " + q);
                        } else if (minecraft != null) {
                            minecraft.setScreen(new MarkerEditor(this, marker));
                        }
                        return true;
                    }
                }
                if (hasShiftDown()) return true;
            }
            if (minecraft != null) minecraft.setScreen(new MarkerEditor(this, dim, (int) Math.floor(wx(mx)), (int) Math.floor(wz(my))));
            return true;
        }
        if (button != 0) return false;
        if (my >= height - 23 && selected != null) {
            switch (selectedType) {
                case STONE -> {
                    if (mx >= width - 75) { BookScreen.open(this, false, selected); return true; }
                    int actionWidth = font.width("导航到 " + selected.get("name").getAsString()) + 12;
                    if (mx <= actionWidth) {
                        Navigation.start(dim, selected.get("x").getAsInt(), selected.get("z").getAsInt(), selected.get("name").getAsString());
                        onClose();
                    }
                }
                case MARKER -> {
                    if (mx >= width - 75 && selected.has("mine") && selected.get("mine").getAsBoolean()) {
                        if (minecraft != null) minecraft.setScreen(new MarkerEditor(this, selected));
                        return true;
                    }
                    int actionWidth = font.width("导航到 " + selected.get("name").getAsString()) + 12;
                    if (mx <= actionWidth) {
                        String icon = selected.has("icon") ? selected.get("icon").getAsString() + " " : "";
                        Navigation.start(dim, selected.get("x").getAsInt(), selected.get("z").getAsInt(), icon + selected.get("name").getAsString());
                        onClose();
                    }
                }
                case DEATH -> {
                    if (mx >= width - 75) {
                        send("clear-death");
                        if (data != null) data.remove("death");
                        selected = null;
                        return true;
                    }
                    int actionWidth = font.width("导航到 上次死亡点") + 12;
                    if (mx <= actionWidth) {
                        Navigation.start(dim, selected.get("x").getAsInt(), selected.get("z").getAsInt(), "✝ 上次死亡点");
                        onClose();
                    }
                }
                case PLAYER -> {
                    int goWidth = font.width("去找 " + selected.get("name").getAsString()) + 12;
                    int inviteStart = width / 2;
                    int inviteEnd = inviteStart + font.width("邀请对方过来") + 12;
                    if (mx <= goWidth) { send("go " + selected.get("id").getAsString()); onClose(); }
                    else if (mx >= inviteStart && mx <= inviteEnd) { send("invite " + selected.get("id").getAsString()); onClose(); }
                }
            }
            return true;
        }
        selected = null; double best = 81;
        String selfId = minecraft != null && minecraft.player != null ? minecraft.player.getUUID().toString() : "";
        for (String type : List.of("players", "stones")) for (var p : pins(type)) {
            if (!dim.equals(p.get("dim").getAsString()) || p.get("id").getAsString().equals(selfId)) continue;
            double d = Math.pow(sx(p.get("x").getAsInt()) - mx, 2) + Math.pow(sz(p.get("z").getAsInt()) - my, 2);
            if (d < best) { selected = p; selectedType = type.equals("stones") ? PinType.STONE : PinType.PLAYER; best = d; }
        }
        for (var marker : pins("markers")) {
            if (!dim.equals(marker.get("dim").getAsString())) continue;
            double d = Math.pow(sx(marker.get("x").getAsInt()) - mx, 2) + Math.pow(sz(marker.get("z").getAsInt()) - my, 2);
            if (d < best) { selected = marker; selectedType = PinType.MARKER; best = d; }
        }
        if (data != null && data.has("death") && data.get("death").isJsonObject()) {
            var death = data.getAsJsonObject("death");
            if (dim.equals(death.get("dim").getAsString())) {
                double d = Math.pow(sx(death.get("x").getAsInt()) - mx, 2) + Math.pow(sz(death.get("z").getAsInt()) - my, 2);
                if (d < best) { selected = death; selectedType = PinType.DEATH; }
            }
        }
        return true;
    }
    @Override public boolean keyPressed(int code, int scan, int mods) {
        if (code == GLFW.GLFW_KEY_V) {
            RitualOverlay.nextStyle();
            if (minecraft != null && minecraft.player != null) minecraft.player.displayClientMessage(Component.literal("传送光效：" + RitualOverlay.styleName()), true);
            return true;
        }
        if (code == GLFW.GLFW_KEY_N) { Navigation.stop(); return true; }
        if (code == GLFW.GLFW_KEY_DELETE && data != null && data.has("death")) { send("clear-death"); data.remove("death"); if (selectedType == PinType.DEATH) selected = null; return true; }
        if (key.matches(code, scan)) { onClose(); return true; }
        if (code == GLFW.GLFW_KEY_R && minecraft != null) { center(minecraft); refresh(); return true; }
        if (code == GLFW.GLFW_KEY_D && data != null && data.has("death") && data.get("death").isJsonObject()) {
            var death = data.getAsJsonObject("death");
            dim = death.get("dim").getAsString();
            x = death.get("x").getAsInt();
            z = death.get("z").getAsInt();
            selected = death;
            selectedType = PinType.DEATH;
            refresh();
            return true;
        }
        if (code == GLFW.GLFW_KEY_TAB && minecraft != null && minecraft.level != null) {
            var dims = new TreeSet<String>();
            dims.add(minecraft.level.dimension().location().toString());
            dims.add(dim);
            for (var p : pins("players")) dims.add(p.get("dim").getAsString());
            for (var s : pins("stones")) dims.add(s.get("dim").getAsString());
            if (data != null && data.has("death") && data.get("death").isJsonObject()) dims.add(data.getAsJsonObject("death").get("dim").getAsString());
            String next = dims.higher(dim); dim = next == null ? dims.first() : next; selected = null;
            for (var p : pins("players")) if (dim.equals(p.get("dim").getAsString())) { x = p.get("x").getAsInt(); z = p.get("z").getAsInt(); break; }
            refresh();
            return true;
        }
        return super.keyPressed(code, scan, mods);
    }
    private static final class MarkerEditor extends Screen {
        private final AtlasScreen parent; private final String dim, editId; private final int x, z;
        private net.minecraft.client.gui.components.EditBox name;
        private String markerName = "新地点";
        private int icon; private boolean shared;
        private final String[] icons = { "◆", "⌂", "✿", "★" };
        MarkerEditor(AtlasScreen parent, String dim, int x, int z) {
            super(Component.literal("添加地图标记"));
            this.parent = parent; this.editId = null; this.dim = dim; this.x = x; this.z = z;
        }
        MarkerEditor(AtlasScreen parent, JsonObject marker) {
            super(Component.literal("修改地图标记"));
            this.parent = parent;
            this.editId = marker.get("id").getAsString();
            this.dim = marker.get("dim").getAsString();
            this.x = marker.get("x").getAsInt();
            this.z = marker.get("z").getAsInt();
            this.markerName = marker.get("name").getAsString();
            this.shared = marker.has("shared") && marker.get("shared").getAsBoolean();
            String currentIcon = marker.has("icon") ? marker.get("icon").getAsString() : "◆";
            for (int i = 0; i < icons.length; i++) if (icons[i].equals(currentIcon)) { this.icon = i; break; }
        }
        @Override protected void init() {
            int x0 = width / 2 - 100, y = height / 2 - 35;
            name = new net.minecraft.client.gui.components.EditBox(font, x0, y, 200, 20, Component.literal("标记名称"));
            name.setMaxLength(24);
            name.setValue(markerName);
            name.setResponder(v -> markerName = v);
            addRenderableWidget(name);
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.literal("图标: " + icons[icon]), b -> {
                icon = (icon + 1) % icons.length;
                b.setMessage(Component.literal("图标: " + icons[icon]));
            }).bounds(x0, y + 25, 95, 20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.literal(shared ? "共享" : "私人"), b -> {
                shared = !shared;
                b.setMessage(Component.literal(shared ? "共享" : "私人"));
            }).bounds(x0 + 105, y + 25, 95, 20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.literal("保存"), b -> {
                var q = new JsonObject();
                q.addProperty("op", editId != null ? "edit" : "add");
                if (editId != null) q.addProperty("id", editId);
                else { q.addProperty("dim", dim); q.addProperty("x", x); q.addProperty("z", z); }
                q.addProperty("name", name.getValue()); q.addProperty("icon", icons[icon]); q.addProperty("shared", shared);
                parent.send("mark " + q); parent.selected = null; parent.refresh(); minecraft.setScreen(parent);
            }).bounds(x0, y + 50, editId != null ? 64 : 95, 20).build());
            if (editId != null) {
                addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.literal("删除"), b -> {
                    var q = new JsonObject(); q.addProperty("op", "remove"); q.addProperty("id", editId);
                    parent.send("mark " + q); parent.selected = null; parent.refresh(); minecraft.setScreen(parent);
                }).bounds(x0 + 68, y + 50, 64, 20).build());
            }
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.literal("取消"), b -> onClose())
                    .bounds(x0 + (editId != null ? 136 : 105), y + 50, editId != null ? 64 : 95, 20).build());
        }
        @Override public void render(GuiGraphics g, int mx, int my, float dt) { super.render(g, mx, my, dt); g.drawCenteredString(font, title, width / 2, height / 2 - 50, 0xffe7bb); }
        @Override public void onClose() { minecraft.setScreen(parent); }
        @Override public boolean isPauseScreen() { return false; }
    }
    private static final class ConfigScreen extends Screen {
        private static final int[] COOLDOWNS = { 0, 2, 5, 10, 30, 60 };
        private static final int[] STONE_LIMITS = { 0, 3, 5, 10, 20, 50 };
        private static final int[] EXP_COSTS = { 0, 5, 10, 20, 50, 100 };
        private final AtlasScreen parent;
        private int cooldown;
        private boolean crossDim, playerTp, showOthers, protectStones;
        private int maxStones, expCost;
        ConfigScreen(AtlasScreen parent, JsonObject cfg) {
            super(Component.literal("✦ 服务器配置"));
            this.parent = parent;
            this.cooldown = cfg.has("teleportCooldownSeconds") ? cfg.get("teleportCooldownSeconds").getAsInt() : 2;
            this.crossDim = !cfg.has("allowCrossDimension") || cfg.get("allowCrossDimension").getAsBoolean();
            this.playerTp = !cfg.has("allowPlayerTeleport") || cfg.get("allowPlayerTeleport").getAsBoolean();
            this.showOthers = !cfg.has("showOtherPlayersOnAtlas") || cfg.get("showOtherPlayersOnAtlas").getAsBoolean();
            this.protectStones = !cfg.has("protectStonesFromNonOwners") || cfg.get("protectStonesFromNonOwners").getAsBoolean();
            this.maxStones = cfg.has("maxStonesPerPlayer") ? cfg.get("maxStonesPerPlayer").getAsInt() : 0;
            this.expCost = cfg.has("teleportExpCost") ? cfg.get("teleportExpCost").getAsInt() : 0;
        }
        private static int nextOption(int current, int[] options) {
            for (int i = 0; i < options.length; i++) if (options[i] > current) return options[i];
            return options[0];
        }
        @Override protected void init() {
            int x0 = width / 2 - 120, y = Math.max(24, height / 2 - 86);
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(
                    Component.literal("跨维度传送：" + (crossDim ? "开" : "关")),
                    b -> { crossDim = !crossDim; b.setMessage(Component.literal("跨维度传送：" + (crossDim ? "开" : "关"))); }
            ).bounds(x0, y, 118, 20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(
                    Component.literal("玩家互传：" + (playerTp ? "开" : "关")),
                    b -> { playerTp = !playerTp; b.setMessage(Component.literal("玩家互传：" + (playerTp ? "开" : "关"))); }
            ).bounds(x0 + 122, y, 118, 20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(
                    Component.literal("星图显示他人：" + (showOthers ? "开" : "关")),
                    b -> { showOthers = !showOthers; b.setMessage(Component.literal("星图显示他人：" + (showOthers ? "开" : "关"))); }
            ).bounds(x0, y + 24, 118, 20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(
                    Component.literal("防破坏保护：" + (protectStones ? "开" : "关")),
                    b -> { protectStones = !protectStones; b.setMessage(Component.literal("防破坏保护：" + (protectStones ? "开" : "关"))); }
            ).bounds(x0 + 122, y + 24, 118, 20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(
                    Component.literal("传送冷却：" + cooldown + " 秒"),
                    b -> { cooldown = nextOption(cooldown, COOLDOWNS); b.setMessage(Component.literal("传送冷却：" + cooldown + " 秒")); }
            ).bounds(x0, y + 52, 240, 20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(
                    Component.literal("单人石碑上限：" + (maxStones <= 0 ? "不限" : maxStones + " 块")),
                    b -> { maxStones = nextOption(maxStones, STONE_LIMITS); b.setMessage(Component.literal("单人石碑上限：" + (maxStones <= 0 ? "不限" : maxStones + " 块"))); }
            ).bounds(x0, y + 76, 240, 20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(
                    Component.literal("传送经验消耗：" + (expCost <= 0 ? "免费" : expCost + " 点")),
                    b -> { expCost = nextOption(expCost, EXP_COSTS); b.setMessage(Component.literal("传送经验消耗：" + (expCost <= 0 ? "免费" : expCost + " 点"))); }
            ).bounds(x0, y + 100, 240, 20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.literal("保存并生效"), b -> {
                var q = new JsonObject();
                q.addProperty("teleportCooldownSeconds", cooldown);
                q.addProperty("allowCrossDimension", crossDim);
                q.addProperty("allowPlayerTeleport", playerTp);
                q.addProperty("showOtherPlayersOnAtlas", showOthers);
                q.addProperty("protectStonesFromNonOwners", protectStones);
                q.addProperty("maxStonesPerPlayer", maxStones);
                q.addProperty("teleportExpCost", expCost);
                parent.send("cfg-set " + q);
                parent.refresh();
                onClose();
            }).bounds(x0, y + 130, 88, 20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.literal("重载文件"), b -> {
                parent.send("cfg-reload");
                parent.refresh();
                onClose();
            }).bounds(x0 + 92, y + 130, 74, 20).build());
            addRenderableWidget(net.minecraft.client.gui.components.Button.builder(Component.literal("返回"), b -> onClose())
                    .bounds(x0 + 170, y + 130, 70, 20).build());
        }
        @Override public void render(GuiGraphics g, int mx, int my, float dt) {
            g.fill(0, 0, width, height, 0xE0120923);
            int x0 = width / 2 - 128, y = Math.max(24, height / 2 - 86) - 22;
            g.fill(x0, y, x0 + 256, y + 180, 0x991C0E34);
            g.renderOutline(x0, y, 256, 180, 0x88C89B58);
            super.render(g, mx, my, dt);
            g.drawCenteredString(font, title, width / 2, y + 7, 0xffe7bb);
        }
        @Override public void onClose() { minecraft.setScreen(parent); }
        @Override public boolean isPauseScreen() { return false; }
    }
    @Override public boolean isPauseScreen(){return false;}
}
