package huaning.stone;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

final class FlowerConfig {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static volatile FlowerConfig current = new FlowerConfig();

    int teleportCooldownSeconds = 2;
    boolean allowCrossDimension = true;
    boolean allowPlayerTeleport = true;
    boolean showOtherPlayersOnAtlas = true;
    boolean protectStonesFromNonOwners = true;
    int maxStonesPerPlayer = 0;
    int teleportExpCost = 0;

    int cooldownTicks() {
        return teleportCooldownSeconds * 20;
    }

    static FlowerConfig get() {
        return current;
    }

    private static Path defaultPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("flowerstone.json");
    }

    static void init() {
        reload();
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> {
            var root = Commands.literal("flowerconfig")
                    .requires(src -> src.hasPermission(2))
                    .then(Commands.literal("reload").executes(ctx -> {
                        boolean ok = reload();
                        ctx.getSource().sendSuccess(() -> Component.literal(
                                ok ? "✦ FlowerStone 配置已重载。" : "⚠ FlowerStone 配置重载失败，已保留当前配置。"), false);
                        return ok ? 1 : 0;
                    }))
                    .then(Commands.literal("info").executes(ctx -> {
                        var cfg = get();
                        String msg = String.format(
                                "✦ FlowerStone 当前配置：冷却=%ds | 跨维度=%s | 玩家互传=%s | 星图显示他人=%s | 防破坏=%s | 单人石碑上限=%s | 传送经验消耗=%d",
                                cfg.teleportCooldownSeconds,
                                cfg.allowCrossDimension ? "开" : "关",
                                cfg.allowPlayerTeleport ? "开" : "关",
                                cfg.showOtherPlayersOnAtlas ? "开" : "关",
                                cfg.protectStonesFromNonOwners ? "开" : "关",
                                cfg.maxStonesPerPlayer <= 0 ? "不限" : Integer.toString(cfg.maxStonesPerPlayer),
                                cfg.teleportExpCost
                        );
                        ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
                        return 1;
                    }));
            dispatcher.register(root);
        });
    }

    static boolean reload() {
        Path path = defaultPath();
        try {
            FlowerConfig loaded = load(path);
            current = loaded;
            if (!Files.exists(path)) {
                save(path, loaded);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Failed to load FlowerStone config from {}", path, e);
            return false;
        }
    }

    static FlowerConfig load(Path file) throws IOException {
        FlowerConfig cfg = new FlowerConfig();
        if (!Files.exists(file)) return cfg;
        JsonObject obj = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        cfg.teleportCooldownSeconds = clampInt(obj, "teleportCooldownSeconds", cfg.teleportCooldownSeconds, 0, 300);
        cfg.allowCrossDimension = readBool(obj, "allowCrossDimension", cfg.allowCrossDimension);
        cfg.allowPlayerTeleport = readBool(obj, "allowPlayerTeleport", cfg.allowPlayerTeleport);
        cfg.showOtherPlayersOnAtlas = readBool(obj, "showOtherPlayersOnAtlas", cfg.showOtherPlayersOnAtlas);
        cfg.protectStonesFromNonOwners = readBool(obj, "protectStonesFromNonOwners", cfg.protectStonesFromNonOwners);
        cfg.maxStonesPerPlayer = clampInt(obj, "maxStonesPerPlayer", cfg.maxStonesPerPlayer, 0, 1000);
        cfg.teleportExpCost = clampInt(obj, "teleportExpCost", cfg.teleportExpCost, 0, 10000);
        return cfg;
    }

    static JsonObject toJson(FlowerConfig cfg) {
        JsonObject obj = new JsonObject();
        obj.addProperty("teleportCooldownSeconds", cfg.teleportCooldownSeconds);
        obj.addProperty("allowCrossDimension", cfg.allowCrossDimension);
        obj.addProperty("allowPlayerTeleport", cfg.allowPlayerTeleport);
        obj.addProperty("showOtherPlayersOnAtlas", cfg.showOtherPlayersOnAtlas);
        obj.addProperty("protectStonesFromNonOwners", cfg.protectStonesFromNonOwners);
        obj.addProperty("maxStonesPerPlayer", cfg.maxStonesPerPlayer);
        obj.addProperty("teleportExpCost", cfg.teleportExpCost);
        return obj;
    }

    static boolean updateFromJson(JsonObject obj) {
        FlowerConfig next = new FlowerConfig();
        FlowerConfig base = current;
        next.teleportCooldownSeconds = clampInt(obj, "teleportCooldownSeconds", base.teleportCooldownSeconds, 0, 300);
        next.allowCrossDimension = readBool(obj, "allowCrossDimension", base.allowCrossDimension);
        next.allowPlayerTeleport = readBool(obj, "allowPlayerTeleport", base.allowPlayerTeleport);
        next.showOtherPlayersOnAtlas = readBool(obj, "showOtherPlayersOnAtlas", base.showOtherPlayersOnAtlas);
        next.protectStonesFromNonOwners = readBool(obj, "protectStonesFromNonOwners", base.protectStonesFromNonOwners);
        next.maxStonesPerPlayer = clampInt(obj, "maxStonesPerPlayer", base.maxStonesPerPlayer, 0, 1000);
        next.teleportExpCost = clampInt(obj, "teleportExpCost", base.teleportExpCost, 0, 10000);
        try {
            save(defaultPath(), next);
            current = next;
            return true;
        } catch (IOException e) {
            LOGGER.warn("Failed to save FlowerStone config", e);
            return false;
        }
    }

    static void save(Path file, FlowerConfig cfg) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        JsonObject obj = toJson(cfg);
        Path tmp = Files.createTempFile(file.toAbsolutePath().getParent(), "flowerconfig-", ".tmp");
        try {
            Files.writeString(tmp, GSON.toJson(obj) + "\n");
            try {
                Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static int clampInt(JsonObject obj, String key, int fallback, int min, int max) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) return fallback;
        try {
            return Math.clamp(obj.get(key).getAsInt(), min, max);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static boolean readBool(JsonObject obj, String key, boolean fallback) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) return fallback;
        try {
            return obj.get(key).getAsBoolean();
        } catch (RuntimeException e) {
            return fallback;
        }
    }
}
