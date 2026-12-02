package huaning.stone;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.util.Iterator;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** Size-limited storage; authorization must be checked by the caller on the server. */
final class StoneSnapshotStore {
    static final int MAX_BYTES = 16384;
    static final int MAX_WIDTH = 256;
    static final int MAX_HEIGHT = 144;
    private final Path directory;
    StoneSnapshotStore(Path directory) { this.directory = directory; }
    private Path file(UUID id) { return directory.resolve(id.toString() + ".jpg"); }
    void put(UUID id, byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) throw new IOException("invalid image size");
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (input == null) throw new IOException("invalid image");
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("unknown image format");
            ImageReader reader = readers.next();
            try {
                if (!reader.getFormatName().equalsIgnoreCase("JPEG")) throw new IOException("JPEG required");
                reader.setInput(input, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w < 1 || h < 1 || w > MAX_WIDTH || h > MAX_HEIGHT) throw new IOException("invalid image dimensions");
                BufferedImage decoded = reader.read(0);
                if (decoded == null) throw new IOException("invalid image data");
            } finally { reader.dispose(); }
        } catch (RuntimeException e) { throw new IOException("invalid image data", e); }
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "snapshot-", ".tmp");
        try {
            Files.write(temporary, bytes);
            try { Files.move(temporary, file(id), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(temporary, file(id), StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temporary); }
    }
    byte[] get(UUID id) throws IOException {
        Path path = file(id);
        if (!Files.exists(path)) return null;
        if (Files.size(path) > MAX_BYTES) throw new IOException("stored image exceeds limit");
        return Files.readAllBytes(path);
    }
    void remove(UUID id) throws IOException { Files.deleteIfExists(file(id)); }
}
