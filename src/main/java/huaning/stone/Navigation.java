package huaning.stone;

import java.lang.reflect.Field;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

final class Navigation {
    private record Goal(String dim, int x, int z, String name) {}
    private static Goal goal;
    private static Field bossEventsField;
    private static boolean bossFieldChecked;
    static boolean active() { return goal != null; }
    static String goalDim() { return goal != null ? goal.dim : null; }
    static int goalX() { return goal != null ? goal.x : 0; }
    static int goalZ() { return goal != null ? goal.z : 0; }
    static String goalName() { return goal != null ? goal.name : null; }
    static void start(String dim, int x, int z, String name) { goal = new Goal(dim, x, z, name); }
    static void stop() { goal = null; }
    static String dimName(String dim) {
        if (dim == null) return "";
        return switch (dim) {
            case "minecraft:overworld" -> "主世界";
            case "minecraft:the_nether" -> "下界";
            case "minecraft:the_end" -> "末地";
            default -> dim;
        };
    }
    private static int bossBarCount(Minecraft mc) {
        if (!bossFieldChecked) {
            bossFieldChecked = true;
            for (Field f : BossHealthOverlay.class.getDeclaredFields()) {
                if (Map.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    bossEventsField = f;
                    break;
                }
            }
        }
        if (bossEventsField == null || mc.gui == null) return 0;
        try {
            Object map = bossEventsField.get(mc.gui.getBossOverlay());
            if (map instanceof Map<?, ?> m) return Math.min(m.size(), 4);
        } catch (IllegalAccessException | RuntimeException ignored) { }
        return 0;
    }
    static void init() {
        ClientPlayConnectionEvents.DISCONNECT.register((h, c) -> stop());
        HudRenderCallback.EVENT.register((g, t) -> {
            var mc = Minecraft.getInstance();
            var p = mc.player;
            if (goal == null || p == null || mc.level == null || mc.screen != null) return;
            String label = goal.name + " · " + dimName(goal.dim) + " (" + goal.x + ", " + goal.z + ")";
            if (mc.level.dimension().location().toString().equals(goal.dim)) {
                double dx = goal.x + .5 - p.getX(), dz = goal.z + .5 - p.getZ(), distance = Math.hypot(dx, dz);
                if (distance <= 4) { p.displayClientMessage(Component.literal("✦ 已抵达 " + goal.name), true); stop(); return; }
                int step = Math.floorMod((int) Math.round(Mth.wrapDegrees(Math.toDegrees(Math.atan2(-dx, dz)) - p.getYRot()) / 45), 8);
                label = "↑↗→↘↓↙←↖".substring(step, step + 1) + "  " + goal.name + " · " + Math.round(distance) + " 格";
            }
            int bossCount = bossBarCount(mc);
            int top = bossCount > 0 ? 12 + bossCount * 19 + 4 : 6;
            int x = g.guiWidth() / 2, w = mc.font.width(label) / 2 + 10;
            g.fill(x - w, top, x + w, top + 18, 0xd8281936);
            g.renderOutline(x - w, top, w * 2, 18, 0x99c89b58);
            g.drawCenteredString(mc.font, label, x, top + 5, 0xffe9af);
        });
    }
}
