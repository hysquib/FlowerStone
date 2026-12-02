package huaning.stone;

import net.fabricmc.fabric.api.client.networking.v1.*;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.Util;

final class RitualOverlay {
    private static String token;
    private static int style;
    private static java.nio.file.Path stylePath() { return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("flowerstone-visual.txt"); }
    static String styleName() { return switch(style) { case 1 -> "星光蓝"; case 2 -> "花瓣粉"; case 3 -> "简洁"; default -> "经典白"; }; }
    static void nextStyle() {
        style = (style + 1) % 4;
        try { java.nio.file.Files.createDirectories(stylePath().getParent()); java.nio.file.Files.writeString(stylePath(), Integer.toString(style)); }
        catch (java.io.IOException e) { com.mojang.logging.LogUtils.getLogger().warn("Failed to save ritual style", e); }
    }
    private static long start, release, stampStart;
    private static String stamp;
    private static boolean rendered, ack;
    private static double releaseAlpha;
    static void init() {
        try { style = Math.clamp(Integer.parseInt(java.nio.file.Files.readString(stylePath()).strip()), 0, 3); } catch (Exception e) { style = 0; }
        ClientPlayNetworking.registerGlobalReceiver(StonePackets.Ritual.TYPE, (msg, ctx) -> ctx.client().execute(() -> {
            String[] parts = msg.json().split(" ", 2); if (parts.length != 2) return;
            if (parts[0].equals("stamp")) { stamp = parts[1]; stampStart = 0; return; }
            if (parts[0].equals("start")) {
                token = parts[1]; start = Util.getMillis(); release = 0; rendered = false; ack = false;
            } else if (parts[0].equals("end") && parts[1].equals(token)) {
                release = Util.getMillis(); releaseAlpha = Math.clamp((release - start - 680) / 440.0, 0, 1);
            }
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((h, c) -> { token = null; stamp = null; });
        HudRenderCallback.EVENT.register((g, delta) -> {
            if (token == null) {
                if (stamp != null) {
                    long time = Util.getMillis();
                    if (stampStart == 0) stampStart = time;
                    long age = time - stampStart;
                    if (age >= 2400) { stamp = null; return; }
                    var font = Minecraft.getInstance().font;
                    String label = "✿ 初访 · " + stamp;
                    int x = g.guiWidth() - font.width(label) - 12, y = 12 + (int) (Math.max(0, 180 - age) / 30);
                    g.fill(x - 4, y - 4, g.guiWidth() - 5, y + 12, 0xdb452955);
                    g.drawString(font, label, x, y, 0xffffd985);
                }
                return;
            }
            long now = Util.getMillis();
            double alpha = release == 0 ? Math.clamp((now - start - 680) / 440.0, 0, 1) : releaseAlpha * Math.clamp(1 - (now - release) / 520.0, 0, 1);
            if (release != 0 && alpha == 0 || now - start > 6500) { token = null; return; }
            if (style == 3) { rendered = true; return; }
            int color = style == 1 ? 0xc4e5ff : style == 2 ? 0xffd5ed : 0xffffff;
            if (alpha > 0) { g.fill(0, 0, g.guiWidth(), g.guiHeight(), ((int) (255 * alpha) << 24) | color); if (alpha >= 1) rendered = true; }
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (token != null && !ack && release == 0) {
                if (mc.options.hideGui || style == 3 || Util.getMillis() - start >= 1200) rendered = true;
                if (rendered) { ack = true; ClientPlayNetworking.send(new StonePackets.Covered(token)); }
            }
        });
    }
}
