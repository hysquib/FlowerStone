package huaning.stone;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class ClientStateTest {
    public static void main(String[] args) {
        var state = new ClientState();
        long t0 = 1_700_000_000_000L;

        // 1. Sync payload populates personalStones, publicStones, markers, death, nearbyStone, players, pending.
        String homeId = UUID.randomUUID().toString();
        String plazaId = UUID.randomUUID().toString();
        String markerId = UUID.randomUUID().toString();
        String otherMarkerId = UUID.randomUUID().toString();
        String steveId = UUID.randomUUID().toString();
        String token1 = UUID.randomUUID().toString();

        var sync = new JsonObject();
        sync.addProperty("sync", true);

        var personal = new JsonArray();
        var home = new JsonObject();
        home.addProperty("id", homeId);
        home.addProperty("name", "⌂ 我的家");
        home.addProperty("dim", "minecraft:overworld");
        home.addProperty("x", 10); home.addProperty("y", 64); home.addProperty("z", -20);
        home.addProperty("fav", true); home.addProperty("shared", false); home.addProperty("mine", true);
        home.addProperty("status", "可用");
        personal.add(home);
        sync.add("personalStones", personal);

        var pub = new JsonArray();
        var plaza = new JsonObject();
        plaza.addProperty("id", plazaId);
        plaza.addProperty("name", "❀ 中心广场");
        plaza.addProperty("dim", "minecraft:overworld");
        plaza.addProperty("x", 0); plaza.addProperty("y", 70); plaza.addProperty("z", 0);
        plaza.addProperty("fav", false); plaza.addProperty("shared", true); plaza.addProperty("mine", false);
        plaza.addProperty("status", "可用");
        pub.add(plaza);
        sync.add("publicStones", pub);

        var markers = new JsonArray();
        var m1 = new JsonObject();
        m1.addProperty("id", markerId); m1.addProperty("name", "钻石矿洞"); m1.addProperty("dim", "minecraft:overworld");
        m1.addProperty("x", 100); m1.addProperty("z", -50); m1.addProperty("icon", "◆");
        m1.addProperty("shared", false); m1.addProperty("mine", true);
        markers.add(m1);
        var m2 = new JsonObject();
        m2.addProperty("id", otherMarkerId); m2.addProperty("name", "钻石矿洞"); m2.addProperty("dim", "minecraft:overworld");
        m2.addProperty("x", 200); m2.addProperty("z", -50); m2.addProperty("icon", "★");
        m2.addProperty("shared", true); m2.addProperty("mine", false);
        markers.add(m2);
        sync.add("markers", markers);

        var death = new JsonObject();
        death.addProperty("dim", "minecraft:the_nether");
        death.addProperty("x", 32); death.addProperty("y", 45); death.addProperty("z", -18);
        sync.add("death", death);

        var players = new JsonArray();
        var steve = new JsonObject();
        steve.addProperty("id", steveId); steve.addProperty("name", "Steve");
        steve.addProperty("dim", "minecraft:overworld"); steve.addProperty("x", 5); steve.addProperty("z", 12);
        players.add(steve);
        sync.add("players", players);

        sync.add("nearbyStone", home.deepCopy());

        List<String> events = new ArrayList<>();
        state.addPendingListener(events::add);

        var pendingList = new JsonArray();
        var req1 = new JsonObject();
        req1.addProperty("token", token1); req1.addProperty("from", "Steve"); req1.addProperty("fromId", steveId);
        req1.addProperty("invite", false); req1.addProperty("remainingSeconds", 60);
        pendingList.add(req1);
        sync.add("pendingList", pendingList);

        state.onAtlas(sync, t0);

        check(state.getLastSyncMillis() == t0);
        check(state.getPersonalStones().size() == 1);
        check(state.getPublicStones().size() == 1);
        check(state.getMarkers().size() == 2);
        check(state.getDeathPoint() != null && state.getDeathPoint().get("y").getAsInt() == 45);
        check(state.hasPendingRequest(t0 + 10_000L));
        check(state.getPendingSeq() == 1);
        check(events.size() == 1);
        var evt = JsonParser.parseString(events.get(0)).getAsJsonObject();
        check(evt.get("token").getAsString().equals(token1));
        check(evt.get("type").getAsString().equals("come_to_me"));
        check(evt.get("remainingSeconds").getAsInt() == 60);

        // 2. Duplicate sync with same token must NOT re-trigger pendingSeq or listeners.
        state.onAtlas(sync, t0 + 5_000L);
        check(state.getPendingSeq() == 1);
        check(events.size() == 1);

        // 3. Pending request expires cleanly after 60s.
        check(!state.hasPendingRequest(t0 + 65_000L));
        check(state.getPendingRequests(t0 + 65_000L).isEmpty());

        // 4. Push update with a new invite request triggers listener immediately.
        String token2 = UUID.randomUUID().toString();
        var push = new JsonObject();
        push.addProperty("pendingUpdate", true);
        var req2 = new JsonObject();
        req2.addProperty("token", token2); req2.addProperty("from", "Alex"); req2.addProperty("fromId", UUID.randomUUID().toString());
        req2.addProperty("invite", true); req2.addProperty("remainingSeconds", 45);
        var pList2 = new JsonArray();
        pList2.add(req2);
        push.add("pendingList", pList2);
        state.onAtlas(push, t0 + 70_000L);
        check(state.getPendingSeq() == 2);
        check(events.size() == 2);
        var evt2 = JsonParser.parseString(events.get(1)).getAsJsonObject();
        check(evt2.get("type").getAsString().equals("invite_me"));
        check(evt2.get("remainingSeconds").getAsInt() == 45);

        // 5. Stone, marker, and player name/UUID resolution.
        check(homeId.equals(state.resolveStoneId(homeId)));
        check(homeId.equals(state.resolveStoneId("我的家")));
        check(homeId.equals(state.resolveStoneId("⌂ 我的家")));
        check(plazaId.equals(state.resolveStoneId("中心广场")));
        check(plazaId.equals(state.resolveStoneId("广场")));
        check("⌂".equals(state.resolveStoneIcon(homeId)));
        check(markerId.equals(state.resolveMarkerId("钻石矿洞"))); // must pick owned marker, not other player's
        check(steveId.equals(state.resolvePlayerIdFromCache("steve")));
        check(steveId.equals(state.resolvePlayerIdFromCache(steveId)));

        // 6. Nearby owned stone lookup respects dimension & 8-block radius.
        check(state.findNearbyOwnedStone("minecraft:overworld", 12, 64, -18) != null);
        check(state.findNearbyOwnedStone("minecraft:overworld", 100, 64, 100) == null);
        check(state.findNearbyOwnedStone("minecraft:the_nether", 12, 64, -18) == null);

        // 7. onMenu updates cached stone name & shared state immediately.
        var menu = new JsonObject();
        menu.addProperty("sourceId", homeId);
        menu.addProperty("name", "✦ 新家");
        menu.addProperty("dim", "minecraft:overworld");
        menu.addProperty("x", 10); menu.addProperty("y", 64); menu.addProperty("z", -20);
        menu.addProperty("owner", true); menu.addProperty("shared", true);
        state.onMenu(menu);
        check("✦ 新家".equals(state.getPersonalStones().get(0).getAsJsonObject().get("name").getAsString()));
        check(state.getPersonalStones().get(0).getAsJsonObject().get("shared").getAsBoolean());

        // 8. State JSON snapshot includes all required top-level keys.
        var nav = new JsonObject();
        nav.addProperty("active", true); nav.addProperty("dim", "minecraft:the_nether");
        nav.addProperty("x", 32); nav.addProperty("z", -18); nav.addProperty("name", "✝ 上次死亡点");
        var snap = state.buildState(true, nav, t0 + 75_000L);
        check(snap.get("apiVersion").getAsInt() == 1);
        check(snap.get("available").getAsBoolean());
        check(snap.getAsJsonArray("personalStones").size() == 1);
        check(snap.getAsJsonArray("publicStones").size() == 1);
        check(snap.getAsJsonArray("pendingRequests").size() == 1);
        check(snap.getAsJsonObject("pending").get("remainingSeconds").getAsInt() == 40);
        check(snap.getAsJsonObject("navigation").get("active").getAsBoolean());

        // 9. Reset clears all state.
        state.reset();
        check(state.getPersonalStones().isEmpty());
        check(state.getDeathPoint() == null);
        check(!state.hasPendingRequest(t0 + 75_000L));
        System.out.println("ClientStateTest passed!");
    }

    private static void check(boolean cond) {
        if (!cond) throw new AssertionError("check failed");
    }
}
