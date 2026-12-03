package huaning.stone;
import java.util.*;
import java.io.*;
import java.nio.file.*;

/** Persistent registry of magic stones and player activations. */
public final class StoneRegistry {
    public record Location(String dimension, int x, int y, int z) {
        public Location { Objects.requireNonNull(dimension); }
    }
    public record Stone(UUID id, UUID owner, String name, Location location, boolean shared) {
        public Stone { Objects.requireNonNull(id); Objects.requireNonNull(owner); Objects.requireNonNull(name); Objects.requireNonNull(location); }
    }
    private final Map<UUID, Stone> stones = new LinkedHashMap<>();
    private final Map<Location, UUID> byLocation = new HashMap<>();
    private final Map<UUID, Set<UUID>> activations = new HashMap<>();
    private static String validateName(String name) {
        Objects.requireNonNull(name);
        String clean = name.strip();
        if (clean.isEmpty() || clean.codePointCount(0, clean.length()) > 32
                || clean.codePoints().anyMatch(c -> Character.isISOControl(c) || c == 167)) {
            throw new IllegalArgumentException("name must be 1-32 valid characters");
        }
        return clean;
    }
    public synchronized Stone register(UUID owner, String name, Location location) {
        Objects.requireNonNull(owner); Objects.requireNonNull(location);
        String clean = validateName(name);
        if (byLocation.containsKey(location)) throw new IllegalArgumentException("location occupied");
        Stone s = new Stone(UUID.randomUUID(), owner, clean, location, false);
        stones.put(s.id(), s);
        byLocation.put(location, s.id());
        activate(owner, s.id());
        return s;
    }
    public synchronized void rename(UUID actor, UUID id, String name) {
        Stone s = requireStone(id); requireOwner(actor, s);
        String clean = validateName(name);
        stones.put(id, new Stone(id, s.owner(), clean, s.location(), s.shared()));
    }
    public synchronized void activate(UUID player, UUID id) {
        Objects.requireNonNull(player); requireStone(id);
        activations.computeIfAbsent(player, key -> new LinkedHashSet<>()).add(id);
    }
    public synchronized void setShared(UUID actor, UUID id, boolean shared) {
        Stone s = requireStone(id); requireOwner(actor, s);
        stones.put(id, new Stone(s.id(), s.owner(), s.name(), s.location(), shared));
    }
    /** Caller must verify moderator permissions on the server before invoking this method. */
    synchronized void removeFromPublic(UUID id) {
        Stone s = requireStone(id);
        stones.put(id, new Stone(s.id(), s.owner(), s.name(), s.location(), false));
    }
    public synchronized void remove(UUID actor, UUID id) {
        Stone s = requireStone(id); requireOwner(actor, s);
        stones.remove(id);
        byLocation.remove(s.location());
        activations.entrySet().removeIf(entry -> {
            entry.getValue().remove(id);
            return entry.getValue().isEmpty();
        });
    }
    public synchronized Optional<Stone> find(UUID id) { return Optional.ofNullable(stones.get(id)); }
    public synchronized Optional<Stone> at(Location location) {
        UUID id = byLocation.get(location);
        return id == null ? Optional.empty() : Optional.ofNullable(stones.get(id));
    }
    /** Called by server block lifecycle, including explosions; clears stale activations. */
    public synchronized boolean removeAt(Location location) {
        UUID id = byLocation.remove(location);
        if (id == null) return false;
        stones.remove(id);
        activations.entrySet().removeIf(entry -> {
            entry.getValue().remove(id);
            return entry.getValue().isEmpty();
        });
        return true;
    }
    public synchronized List<Stone> personal(UUID player) {
        Set<UUID> ids = activations.get(player);
        if (ids == null || ids.isEmpty()) return List.of();
        List<Stone> result = new ArrayList<>(ids.size());
        for (UUID id : ids) {
            Stone s = stones.get(id);
            if (s != null) result.add(s);
        }
        return result;
    }
    public synchronized List<Stone> publicStones() { return stones.values().stream().filter(Stone::shared).toList(); }
    public synchronized int countOwned(UUID owner) {
        int count = 0;
        for (Stone s : stones.values()) {
            if (s.owner().equals(owner)) count++;
        }
        return count;
    }
    /** Recheck at teleport time, not just when a menu was opened. */
    public synchronized boolean mayTravelTo(UUID player, UUID id) {
        Stone s = stones.get(id);
        return s != null && (s.shared() || activations.getOrDefault(player, Set.of()).contains(id));
    }
    /** Persist snapshots only; the Minecraft integration is responsible for save scheduling. */
    public synchronized void save(Path file) throws IOException {
        Path absolute = file.toAbsolutePath();
        Path parent = absolute.getParent();
        Files.createDirectories(parent);
        Path tmp = Files.createTempFile(parent, "flowerstone-", ".tmp");
        try {
            try (FileOutputStream stream = new FileOutputStream(tmp.toFile());
                 DataOutputStream out = new DataOutputStream(new BufferedOutputStream(stream))) {
                out.writeInt(0x464C5354); out.writeInt(1); out.writeInt(stones.size());
                for (Stone s : stones.values()) {
                    out.writeUTF(s.id().toString()); out.writeUTF(s.owner().toString());
                    out.writeUTF(s.name()); out.writeUTF(s.location().dimension());
                    out.writeInt(s.location().x()); out.writeInt(s.location().y()); out.writeInt(s.location().z()); out.writeBoolean(s.shared());
                }
                out.writeInt(activations.size());
                for (var entry : activations.entrySet()) {
                    out.writeUTF(entry.getKey().toString()); out.writeInt(entry.getValue().size());
                    for (UUID id : entry.getValue()) out.writeUTF(id.toString());
                }
                out.flush(); stream.getFD().sync();
            }
            try { Files.move(tmp, absolute, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException ex) { Files.move(tmp, absolute, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(tmp); }
    }
    public static StoneRegistry load(Path file) throws IOException {
        StoneRegistry r = new StoneRegistry();
        if (!Files.exists(file)) return r;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            if (in.readInt() != 0x464C5354 || in.readInt() != 1) throw new IOException("unsupported registry format");
            int count = readCount(in);
            for (int i = 0; i < count; i++) {
                UUID id = UUID.fromString(in.readUTF()), owner = UUID.fromString(in.readUTF());
                String name = in.readUTF(), dim = in.readUTF();
                Location location = new Location(dim, in.readInt(), in.readInt(), in.readInt());
                Stone stone = new Stone(id, owner, name, location, in.readBoolean());
                if (name.isBlank() || name.codePointCount(0, name.length()) > 32
                        || r.byLocation.putIfAbsent(location, id) != null || r.stones.putIfAbsent(id, stone) != null)
                    throw new IOException("invalid or duplicate stone");
            }
            int players = readCount(in);
            for (int i = 0; i < players; i++) {
                UUID player = UUID.fromString(in.readUTF()); int n = readCount(in);
                if (r.activations.containsKey(player)) throw new IOException("duplicate player");
                Set<UUID> ids = new LinkedHashSet<>();
                for (int j = 0; j < n; j++) { UUID id = UUID.fromString(in.readUTF()); if (!r.stones.containsKey(id) || !ids.add(id)) throw new IOException("invalid activation"); }
                if (!ids.isEmpty()) r.activations.put(player, ids);
            }
            if (in.read() != -1) throw new IOException("trailing data");
            return r;
        } catch (IllegalArgumentException ex) { throw new IOException("invalid registry data", ex); }
    }
    private static int readCount(DataInputStream in) throws IOException {
        int n = in.readInt(); if (n < 0 || n > 100000) throw new IOException("invalid count"); return n;
    }
    private Stone requireStone(UUID id) { Stone s = stones.get(Objects.requireNonNull(id)); if (s == null) throw new NoSuchElementException("stone not found"); return s; }
    private static void requireOwner(UUID actor, Stone s) { if (!s.owner().equals(actor)) throw new SecurityException("owner only"); }
}
