package huaning.stone;

import com.google.gson.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class BookScreen extends Screen {
    final Screen parent;
    boolean journal, recent;
    JsonObject editing;
    JsonArray rows = new JsonArray();
    int page, pages = 1, searchDelay;
    String note = "", search = "";
    BookScreen(Screen parent, boolean journal, JsonObject editing) {
        super(Component.literal("花柠旅行册"));
        this.parent = parent; this.journal = journal; this.editing = editing;
        if (editing != null && editing.has("note")) note = editing.get("note").getAsString();
    }
    static void open(Screen parent, boolean journal, JsonObject editing) {
        Minecraft.getInstance().setScreen(new BookScreen(parent, journal, editing));
    }
    void request(String op) {
        var q = new JsonObject(); q.addProperty("op", op); q.addProperty("page", page); q.addProperty("journal", journal); q.addProperty("recent", recent); q.addProperty("search", search);
        if (editing != null) { q.add("id", editing.get("id")); q.addProperty("note", note); }
        ClientPlayNetworking.send(new StonePackets.Place(q.toString()));
    }
    void receive(JsonObject reply) {
        if (!reply.has("journal") || !reply.has("rows") || !reply.has("page") || !reply.has("pages")) return;
        if (journal != reply.get("journal").getAsBoolean()) return;
        if (reply.has("recent") && recent != reply.get("recent").getAsBoolean()) return;
        if (reply.has("search") && !search.strip().equals(reply.get("search").getAsString())) return;
        rows = reply.getAsJsonArray("rows"); page = reply.get("page").getAsInt(); pages = Math.max(1, reply.get("pages").getAsInt());
        int cursor = -1;
        if (getFocused() instanceof EditBox field) cursor = field.getCursorPosition();
        editing = null; clearWidgets(); layout();
        if (cursor >= 0) for (var child : children()) if (child instanceof EditBox field) {
            setFocused(field);
            field.setCursorPosition(Math.min(cursor, field.getValue().length()));
            break;
        }
    }
    void button(int x, int y, int w, String label, Runnable click) {
        addRenderableWidget(Button.builder(Component.literal(label), b -> click.run()).bounds(x, y, w, 18).build());
    }
    @Override protected void init() { layout(); if (editing == null) request("book-list"); }
    @Override public void tick() {
        if (searchDelay > 0 && --searchDelay == 0 && editing == null) request("book-list");
    }
    void layout() {
        int x = width / 2 - 118, y = height / 2 - 54;
        if (editing != null) {
            var field = new EditBox(font, x, y + 18, 236, 18, Component.literal("私人备注"));
            field.setMaxLength(32); field.setValue(note); field.setResponder(v -> note = v); addRenderableWidget(field);
            button(x, y + 44, 116, "保存收藏", () -> request("book-save"));
            button(x + 120, y + 44, 116, "移除收藏", () -> request("book-remove"));
        } else {
            var searchBox = new EditBox(font, x, y - 23, 236, 18, Component.literal("搜索地点"));
            searchBox.setMaxLength(32); searchBox.setHint(Component.literal("搜索地点或备注"));
            searchBox.setValue(search); searchBox.setResponder(v -> { search = v; page = 0; searchDelay = 4; });
            addRenderableWidget(searchBox);
            if (journal) button(x + 72, y + 108, 92, recent ? "查看初访" : "最近传送", () -> { recent = !recent; page = 0; searchDelay = 0; request("book-list"); });
            int i = 0;
            for (var value : rows) {
                var row = value.getAsJsonObject();
                String label = journal ? row.get("date").getAsString() + " " : "";
                label += row.has("note") && !row.get("note").getAsString().isEmpty() ? row.get("note").getAsString() : row.get("name").getAsString();
                if (!row.get("available").getAsBoolean()) label += " · 暂不可传送";
                button(x, y + i * 21, journal ? 236 : 194, font.plainSubstrByWidth(label, journal ? 224 : 184), () -> AtlasScreen.focus(row.get("dim").getAsString(), row.get("x").getAsInt(), row.get("z").getAsInt()));
                if (!journal) button(x + 198, y + i * 21, 38, "编辑", () -> open(this, false, row));
                i++;
            }
            if (page > 0) button(x, y + 87, 65, "上一页", () -> { page--; request("book-list"); });
            if (page + 1 < pages) button(x + 171, y + 87, 65, "下一页", () -> { page++; request("book-list"); });
        }
        button(x + (journal && editing == null ? 168 : 84), y + 108, 68, "返回", this::onClose);
    }
    @Override public void render(GuiGraphics g, int mx, int my, float dt) {
        super.render(g, mx, my, dt);
        String heading = editing != null ? "☆ 私人备注 · " + editing.get("name").getAsString() : journal ? (recent ? "✦ 最近传送" : "✿ 旅行手账") : "☆ 我的收藏";
        g.drawCenteredString(font, heading, width / 2, height / 2 - 87, 0xffe8b3);
        if (editing == null && rows.isEmpty()) g.drawCenteredString(font, !search.isEmpty() ? "没有找到匹配的地点" : recent ? "还没有传送记录" : journal ? "成功传送到一块魔法石，即可收下第一枚花印" : "在地图选中魔法石，或从广场地点详情添加收藏", width / 2, height / 2 - 16, 0xe4cce9);
    }
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
