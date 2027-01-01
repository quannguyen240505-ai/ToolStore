package vn.edu.qnu.toolstore.product.service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.junit.jupiter.api.Assertions.*;

class ProductImageStorageTest {

    // Complete, valid 1x1 PNG image (67 bytes).
    private static final byte[] VALID_PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");

    // Valid PNG magic header only (truncated / corrupted image).
    private static final byte[] TRUNCATED_PNG = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13
    };

    @TempDir
    Path tempDir;

    @Test
    void stagesResolvesAndCleansUpValidPngOutsideJar() throws Exception {
        var storage = new ProductImageStorage(tempDir.toString());
        var file = new MockMultipartFile("image", "hammer.png", "image/png", VALID_PNG);

        String path = storage.stage(file);
        assertTrue(path.endsWith(".png"));
        assertTrue(Files.isRegularFile(tempDir.resolve("products").resolve(path)));

        var stored = storage.resolve(path);
        assertEquals("image/png", stored.mediaType().toString());
        assertArrayEquals(VALID_PNG, stored.resource().getContentAsByteArray());

        storage.deleteOrphan(path);
        assertFalse(Files.exists(tempDir.resolve("products").resolve(path)));
    }

    @Test
    void rejectsTruncatedCorruptedOrSpoofedImageAndBlocksPathTraversal() {
        var storage = new ProductImageStorage(tempDir.toString());
        var truncated = new MockMultipartFile("image", "cut.png", "image/png", TRUNCATED_PNG);
        var spoofed = new MockMultipartFile("image", "fake.png", "image/png",
                "<html>not an image</html>".getBytes(StandardCharsets.UTF_8));

        assertTrue(assertThrows(ProductValidationException.class, () -> storage.stage(truncated))
                .errors().containsKey("image"));
        assertTrue(assertThrows(ProductValidationException.class, () -> storage.stage(spoofed))
                .errors().containsKey("image"));
        assertThrows(IllegalArgumentException.class, () -> storage.resolve("../secret.png"));
    }

    @Test
    void rejectsWebpImage() {
        var storage = new ProductImageStorage(tempDir.toString());
        // Valid 1x1 lossless WEBP container (RIFF + WEBP + VP8L).
        byte[] webp = Base64.getDecoder().decode("UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA=");
        var file = new MockMultipartFile("image", "sample.webp", "image/webp", webp);

        var ex = assertThrows(ProductValidationException.class, () -> storage.stage(file));
        assertTrue(ex.errors().containsKey("image"));
    }

    @Test
    void deletesStagedImageOnlyOnConfirmedRollbackAndKeepsItOnUnknownOutcome() {
        var storage = new ProductImageStorage(tempDir.toString());

        String unknownPath = storage.stage(new MockMultipartFile("image", "u.png", "image/png", VALID_PNG));
        TransactionSynchronizationManager.initSynchronization();
        try {
            storage.deleteOrphanOnRollback(unknownPath);
            for (var sync : TransactionSynchronizationManager.getSynchronizations()) {
                sync.afterCompletion(TransactionSynchronization.STATUS_UNKNOWN);
            }
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        assertTrue(Files.isRegularFile(tempDir.resolve("products").resolve(unknownPath)),
                "Must not delete image when transaction outcome is STATUS_UNKNOWN");

        String rolledBackPath = storage.stage(new MockMultipartFile("image", "r.png", "image/png", VALID_PNG));
        TransactionSynchronizationManager.initSynchronization();
        try {
            storage.deleteOrphanOnRollback(rolledBackPath);
            for (var sync : TransactionSynchronizationManager.getSynchronizations()) {
                sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            }
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        assertFalse(Files.exists(tempDir.resolve("products").resolve(rolledBackPath)),
                "Must delete orphan image when transaction is confirmed STATUS_ROLLED_BACK");
    }
}
