package vn.edu.qnu.toolstore.product.service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.*;

class ProductImageStorageTest {

    private static final byte[] PNG_BYTES = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13
    };

    @TempDir
    Path tempDir;

    @Test
    void stagesResolvesAndCleansUpValidPngOutsideJar() throws Exception {
        var storage = new ProductImageStorage(tempDir.toString());
        var file = new MockMultipartFile("image", "hammer.png", "image/png", PNG_BYTES);

        String path = storage.stage(file);
        assertTrue(path.endsWith(".png"));
        assertTrue(Files.isRegularFile(tempDir.resolve("products").resolve(path)));

        var stored = storage.resolve(path);
        assertEquals("image/png", stored.mediaType().toString());
        assertArrayEquals(PNG_BYTES, stored.resource().getContentAsByteArray());

        storage.deleteOrphan(path);
        assertFalse(Files.exists(tempDir.resolve("products").resolve(path)));
    }

    @Test
    void rejectsSpoofedImageAndBlocksPathTraversal() {
        var storage = new ProductImageStorage(tempDir.toString());
        var spoofed = new MockMultipartFile("image", "fake.png", "image/png",
                "<html>not an image</html>".getBytes(StandardCharsets.UTF_8));

        var ex = assertThrows(ProductValidationException.class, () -> storage.stage(spoofed));
        assertTrue(ex.errors().containsKey("image"));
        assertThrows(IllegalArgumentException.class, () -> storage.resolve("../secret.png"));
    }
}
