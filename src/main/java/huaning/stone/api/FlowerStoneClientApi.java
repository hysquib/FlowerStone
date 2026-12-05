package huaning.stone.api;

import huaning.stone.ClientState;
import java.util.function.Consumer;

/**
 * Lightweight, mapping-independent client-side API for integrating with FlowerStone
 * (e.g. from {@code dsmc-bridge} via {@code FabricLoader.getInstance().isModLoaded("flowerstone")} + reflection).
 *
 * <p>All public signatures use only standard Java types ({@code String}, primitives, {@code Consumer<String>})
 * so callers using different Minecraft mappings (e.g. Yarn vs. Mojang) can invoke them safely without
 * compile-time coupling.
 *
 * <p>All write/action methods strictly dispatch FlowerStone's native client-to-server packets and remain
 * subject to full server-side survival validation (range, permissions, cooldowns, experience cost,
 * consent confirmation, and non-owner block protection).
 */
public final class FlowerStoneClientApi {
    public static final int API_VERSION = 1;

    private FlowerStoneClientApi() {}

    /** Returns the API version (currently {@value #API_VERSION}). */
    public static int getApiVersion() {
        return API_VERSION;
    }

    /** Returns {@code true} if the client is in a world and the server supports FlowerStone packets. */
    public static boolean isAvailable() {
        return ClientState.isAvailable();
    }

    /**
     * Sends a background {@code sync} request to refresh cached stones, pending requests,
     * death point, markers, visible players, and nearby stone without opening any GUI.
     * Rate-limited client-side (500ms) and server-side (10 ticks).
     */
    public static boolean requestSync() {
        return ClientState.requestSync();
    }

    /** Epoch milliseconds of the last received sync/atlas update, or {@code 0} if not yet synced. */
    public static long getLastSyncMillis() {
        return ClientState.INSTANCE.getLastSyncMillis();
    }

    // ==================== Perception (Read-Only) ====================

    /**
     * Returns a complete JSON snapshot of FlowerStone client state:
     * {@code apiVersion}, {@code available}, {@code lastSyncMillis}, {@code pendingSeq},
     * {@code personalStones}, {@code publicStones}, {@code pending}, {@code pendingRequests},
     * {@code deathPoint}, {@code markers}, {@code navigation}, {@code nearbyStone}, {@code onlinePlayers}.
     */
    public static String getStateJson() {
        return ClientState.getStateJson();
    }

    /**
     * Returns a JSON array of the player's activated stones (「我的传送点」).
     * Each entry contains: {@code id}, {@code name}, {@code dim}, {@code x}, {@code y}, {@code z},
     * {@code fav}, {@code shared}, {@code mine}, {@code status}.
     */
    public static String getPersonalStonesJson() {
        return ClientState.INSTANCE.getPersonalStones().toString();
    }

    /**
     * Returns a JSON array of shared stones in the plaza (「共享传送广场」).
     * Each entry contains: {@code id}, {@code name}, {@code dim}, {@code x}, {@code y}, {@code z},
     * {@code fav}, {@code shared}, {@code mine}, {@code status}.
     */
    public static String getPublicStonesJson() {
        return ClientState.INSTANCE.getPublicStones().toString();
    }

    /**
     * Returns a JSON array of active incoming player-teleport requests.
     * Each entry contains: {@code token}, {@code from}, {@code fromId}, {@code invite},
     * {@code type} ({@code "come_to_me"} or {@code "invite_me"}), {@code remainingSeconds}.
     */
    public static String getPendingRequestsJson() {
        return ClientState.INSTANCE.getPendingRequests().toString();
    }

    /** Returns {@code true} if there is at least one non-expired incoming player-teleport request. */
    public static boolean hasPendingRequest() {
        return ClientState.INSTANCE.hasPendingRequest();
    }

    /** Monotonically increasing counter incremented whenever a new incoming teleport request arrives. */
    public static long getPendingRequestSeq() {
        return ClientState.INSTANCE.getPendingSeq();
    }

    /** Registers a callback invoked with the pending request JSON string when a new teleport request arrives. */
    public static void addPendingRequestListener(Consumer<String> listener) {
        ClientState.INSTANCE.addPendingListener(listener);
    }

    /** Removes a previously registered pending request listener. */
    public static void removePendingRequestListener(Consumer<String> listener) {
        ClientState.INSTANCE.removePendingListener(listener);
    }

    /** Returns the last death point JSON object ({@code dim}, {@code x}, {@code y}, {@code z}), or {@code "null"}. */
    public static String getDeathPointJson() {
        var death = ClientState.INSTANCE.getDeathPoint();
        return death != null ? death.toString() : "null";
    }

    /**
     * Returns a JSON array of visible atlas markers (owned + shared).
     * Each entry contains: {@code id}, {@code name}, {@code dim}, {@code x}, {@code z}, {@code icon},
     * {@code shared}, {@code mine}.
     */
    public static String getMarkersJson() {
        return ClientState.INSTANCE.getMarkers().toString();
    }

    /**
     * Returns a JSON object describing current navigation HUD state:
     * {@code active}, and when active: {@code dim}, {@code x}, {@code z}, {@code name},
     * plus {@code distance} (if in the same dimension).
     */
    public static String getNavigationJson() {
        return ClientState.buildNavigationJson().toString();
    }

    /** Returns {@code true} if client navigation HUD is currently active. */
    public static boolean isNavigating() {
        return ClientState.isNavigating();
    }

    /** Returns a JSON object for the nearest usable magic stone within 8 blocks, or {@code "null"}. */
    public static String getNearbyStoneJson() {
        var stone = ClientState.INSTANCE.getNearbyStone();
        return stone != null ? stone.toString() : "null";
    }

    /** Returns a JSON array of online players visible on the atlas ({@code id}, {@code name}, {@code dim}, {@code x}, {@code z}). */
    public static String getOnlinePlayersJson() {
        return ClientState.INSTANCE.getOnlinePlayers().toString();
    }

    // ==================== Actions (Native Packet Flow) ====================

    /**
     * Renames an owned magic stone (player must be within 8 blocks of it; validated by server).
     *
     * @param stoneId UUID string of the owned stone
     * @param newName new display name (1-30 chars, without icon prefix)
     * @param icon    optional icon from {@code ✦ ⌂ ⚒ ⚓ ❀ ⚑}; if {@code null} or invalid, preserves current icon
     */
    public static boolean renameStone(String stoneId, String newName, String icon) {
        return ClientState.renameStone(stoneId, newName, icon);
    }

    /** Renames the nearest owned magic stone within 8 blocks of the player. */
    public static boolean renameNearbyStone(String newName, String icon) {
        return ClientState.renameNearbyStone(newName, icon);
    }

    /** Toggles whether an owned magic stone at {@code (x, y, z)} is shared to the public plaza. */
    public static boolean setStoneShared(int x, int y, int z, boolean shared) {
        return ClientState.setStoneShared(x, y, z, shared);
    }

    /** Toggles whether the nearest owned magic stone within 8 blocks is shared to the public plaza. */
    public static boolean setNearbyStoneShared(boolean shared) {
        return ClientState.setNearbyStoneShared(shared);
    }

    /**
     * Initiates a real magic-stone teleport from the stone at {@code (sourceX, sourceY, sourceZ)}
     * to the destination identified by UUID or stone name (matched against cached personal/public stones).
     */
    public static boolean travel(int sourceX, int sourceY, int sourceZ, String targetIdOrName) {
        return ClientState.travel(sourceX, sourceY, sourceZ, targetIdOrName);
    }

    /**
     * Locates the nearest magic stone block within 8 blocks of the player and initiates
     * a real teleport to the destination identified by UUID or stone name.
     */
    public static boolean travelFromNearbyStone(String targetIdOrName) {
        return ClientState.travelFromNearbyStone(targetIdOrName);
    }

    /** Accepts the current (first active) pending player-teleport request. */
    public static boolean acceptTravelRequest() {
        return ClientState.acceptTravelRequest(null);
    }

    /** Accepts a specific pending player-teleport request by token UUID. */
    public static boolean acceptTravelRequest(String token) {
        return ClientState.acceptTravelRequest(token);
    }

    /** Denies the current (first active) pending player-teleport request. */
    public static boolean denyTravelRequest() {
        return ClientState.denyTravelRequest(null);
    }

    /** Denies a specific pending player-teleport request by token UUID. */
    public static boolean denyTravelRequest(String token) {
        return ClientState.denyTravelRequest(token);
    }

    /** Sends a consent-based "go to player" request to an online player (by UUID or username). */
    public static boolean requestGoToPlayer(String playerUuidOrName) {
        return ClientState.requestGoToPlayer(playerUuidOrName);
    }

    /** Sends a consent-based "invite player to me" request to an online player (by UUID or username). */
    public static boolean requestInvitePlayer(String playerUuidOrName) {
        return ClientState.requestInvitePlayer(playerUuidOrName);
    }

    /** Invokes the Atlas "返回上次位置" (back) teleport. */
    public static boolean teleportBack() {
        return ClientState.teleportBack();
    }

    /**
     * Adds an atlas marker at the player's current dimension and (blockX, blockZ).
     *
     * @param name   marker name (1-24 chars)
     * @param icon   optional icon from {@code ◆ ⌂ ✿ ★}; defaults to {@code ◆}
     * @param shared {@code true} for shared marker, {@code false} for private
     */
    public static boolean addMarker(String name, String icon, boolean shared) {
        return ClientState.addMarker(name, icon, shared);
    }

    /** Adds an atlas marker at explicit coordinates. */
    public static boolean addMarkerAt(String dim, int x, int z, String name, String icon, boolean shared) {
        return ClientState.addMarkerAt(dim, x, z, name, icon, shared);
    }

    /** Edits an owned atlas marker identified by UUID or name. */
    public static boolean editMarker(String markerIdOrName, String name, String icon, boolean shared) {
        return ClientState.editMarker(markerIdOrName, name, icon, shared);
    }

    /** Removes an owned atlas marker identified by UUID or name. */
    public static boolean removeMarker(String markerIdOrName) {
        return ClientState.removeMarker(markerIdOrName);
    }

    /** Starts client navigation toward the cached last death point. */
    public static boolean navigateToDeathPoint() {
        return ClientState.navigateToDeathPoint();
    }

    /** Clears the player's saved last death point. */
    public static boolean clearDeathPoint() {
        return ClientState.clearDeathPoint();
    }

    /** Starts client navigation HUD toward the specified target. */
    public static boolean startNavigation(String dim, int x, int z, String name) {
        return ClientState.startNavigation(dim, x, z, name);
    }

    /** Stops the active client navigation HUD. */
    public static boolean stopNavigation() {
        return ClientState.stopNavigation();
    }

    /** Closes any currently open FlowerStone GUI screen (no-op if another screen is open). */
    public static boolean closeFlowerStoneScreen() {
        return ClientState.closeFlowerStoneScreen();
    }
}
