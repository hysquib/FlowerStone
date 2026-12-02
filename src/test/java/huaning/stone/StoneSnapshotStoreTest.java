package huaning.stone;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.UUID;
import javax.imageio.ImageIO;

public final class StoneSnapshotStoreTest {
    public static void main(String[] args) throws Exception {
        var dir = Files.createTempDirectory("flowerstone-image-test");
        var store = new StoneSnapshotStore(dir);
        var id = UUID.randomUUID();
        var out = new ByteArrayOutputStream();
        if (!ImageIO.write(new BufferedImage(128, 72, BufferedImage.TYPE_INT_RGB), "jpg", out)) throw new AssertionError();
        byte[] image = out.toByteArray();
        store.put(id, image);
        if (!Arrays.equals(image, store.get(id))) throw new AssertionError("roundtrip");
        try { store.put(id, new byte[]{1,2,3}); throw new AssertionError("invalid accepted"); } catch (IOException expected) {}
        try { store.put(id, new byte[StoneSnapshotStore.MAX_BYTES + 1]); throw new AssertionError("oversized accepted"); } catch (IOException expected) {}
        if (!Arrays.equals(image, store.get(id))) throw new AssertionError("invalid upload overwrote existing file");
        store.remove(id);
        if (store.get(id) != null) throw new AssertionError("remove failed");
        System.out.println("Snapshot validation and roundtrip checks passed");
    }
}
