package vn.edu.qnu.toolstore.product.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ProductImageStorage {

    private static final long MAX_BYTES = 1L * 1024 * 1024;
    private final Path storageRoot;

    public ProductImageStorage(@Value("${salespoint.storage.location:./local-data/uploads}") String storageLocation) {
        this.storageRoot = Path.of(storageLocation).toAbsolutePath().normalize().resolve("products").normalize();
    }

    public String stage(MultipartFile image) {
        if (image == null || image.isEmpty()) {
            throw new ProductValidationException(Map.of("image", "Hình ảnh sản phẩm là bắt buộc."));
        }
        if (image.getSize() > MAX_BYTES) {
            throw new ProductValidationException(Map.of("image", "Kích thước ảnh tối đa 1 MB."));
        }
        byte[] content;
        try {
            content = image.getBytes();
        } catch (IOException ex) {
            throw new DataAccessResourceFailureException("Không thể đọc tệp hình ảnh tải lên.", ex);
        }
        var format = detectAndVerifyImage(content);
        if (format == null) {
            throw new ProductValidationException(
                    Map.of("image", "Chỉ hỗ trợ ảnh định dạng PNG, JPEG, GIF hoặc WEBP hợp lệ và nguyên vẹn."));
        }
        String fileName = UUID.randomUUID() + "." + format.extension();
        Path target = resolveSafePath(fileName);
        try {
            Files.createDirectories(storageRoot);
            Files.write(target, content);
        } catch (IOException ex) {
            throw new DataAccessResourceFailureException("Không thể lưu tệp hình ảnh sản phẩm.", ex);
        }
        return fileName;
    }

    public void deleteOrphanOnRollback(String path) {
        if (path == null || path.isBlank()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        deleteOrphan(path);
                    }
                }
            });
        }
    }

    public void deleteReplacedAfterCommit(String oldPath) {
        if (oldPath == null || oldPath.isBlank()) {
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deleteOrphan(oldPath);
                }
            });
        }
    }

    public void deleteOrphan(String path) {
        if (path == null || path.isBlank()) {
            return;
        }
        try {
            Files.deleteIfExists(resolveSafePath(path));
        } catch (IOException | IllegalArgumentException ex) {
            // Best-effort cleanup of orphan image files.
        }
    }

    public StoredImage resolve(String path) {
        if (path == null || path.isBlank()) {
            throw new DataAccessResourceFailureException("Đường dẫn hình ảnh sản phẩm không hợp lệ.");
        }
        Path target = resolveSafePath(path);
        if (!Files.isRegularFile(target)) {
            throw new DataAccessResourceFailureException("Không tìm thấy tệp hình ảnh sản phẩm.");
        }
        try {
            Resource resource = new UrlResource(target.toUri());
            return new StoredImage(resource, mediaTypeFor(path));
        } catch (IOException ex) {
            throw new DataAccessResourceFailureException("Không thể truy xuất hình ảnh sản phẩm.", ex);
        }
    }

    private Path resolveSafePath(String relativePath) {
        Path resolved = storageRoot.resolve(relativePath).normalize();
        if (!resolved.startsWith(storageRoot) || !resolved.getParent().equals(storageRoot)) {
            throw new IllegalArgumentException("Invalid image path");
        }
        return resolved;
    }

    private static ImageFormat detectAndVerifyImage(byte[] bytes) {
        var format = detectImageFormat(bytes);
        if (format == null) {
            return null;
        }
        if (format == ImageFormat.WEBP) {
            return isCompleteWebp(bytes) ? format : null;
        }
        try {
            var decoded = ImageIO.read(new ByteArrayInputStream(bytes));
            if (decoded == null || decoded.getWidth() <= 0 || decoded.getHeight() <= 0) {
                return null;
            }
            return format;
        } catch (IOException ex) {
            return null;
        }
    }

    private static boolean isCompleteWebp(byte[] bytes) {
        if (bytes.length < 20) {
            return false;
        }
        long riffSize = ((bytes[4] & 0xFFL))
                | ((bytes[5] & 0xFFL) << 8)
                | ((bytes[6] & 0xFFL) << 16)
                | ((bytes[7] & 0xFFL) << 24);
        if (riffSize + 8 != bytes.length) {
            return false;
        }
        String chunk = new String(bytes, 12, 4, java.nio.charset.StandardCharsets.US_ASCII);
        return "VP8 ".equals(chunk) || "VP8L".equals(chunk) || "VP8X".equals(chunk);
    }

    private static ImageFormat detectImageFormat(byte[] bytes) {
        if (bytes == null || bytes.length < 12) {
            return null;
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (bytes[0] == (byte) 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47
                && bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A) {
            return ImageFormat.PNG;
        }
        // JPEG: FF D8 FF
        if (bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xD8 && bytes[2] == (byte) 0xFF) {
            return ImageFormat.JPEG;
        }
        // GIF87a / GIF89a
        if (bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8'
                && (bytes[4] == '7' || bytes[4] == '9') && bytes[5] == 'a') {
            return ImageFormat.GIF;
        }
        // WEBP: RIFF....WEBP
        if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return ImageFormat.WEBP;
        }
        return null;
    }

    private static MediaType mediaTypeFor(String path) {
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".png")) {
            return MediaType.IMAGE_PNG;
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return MediaType.IMAGE_JPEG;
        }
        if (lower.endsWith(".gif")) {
            return MediaType.IMAGE_GIF;
        }
        if (lower.endsWith(".webp")) {
            return MediaType.parseMediaType("image/webp");
        }
        return MediaType.APPLICATION_OCTET_STREAM;
    }

    private enum ImageFormat {
        PNG("png"),
        JPEG("jpg"),
        GIF("gif"),
        WEBP("webp");

        private final String extension;

        ImageFormat(String extension) {
            this.extension = extension;
        }

        String extension() {
            return extension;
        }
    }

    public record StoredImage(Resource resource, MediaType mediaType) {
    }
}
