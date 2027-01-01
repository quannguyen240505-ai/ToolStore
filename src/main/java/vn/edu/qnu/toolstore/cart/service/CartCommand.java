package vn.edu.qnu.toolstore.cart.service;

import org.springframework.modulith.NamedInterface;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import org.salespointframework.catalog.Product.ProductIdentifier;

@NamedInterface(name = "service", propagate = false)
public record CartCommand(UUID requestId, long expectedVersion, Action action,
                          ProductIdentifier productId, Integer quantity) {

    @NamedInterface(name = "service", propagate = false)
    public enum Action {
        ADD, SET, REMOVE, CLEAR
    }

    public CartCommand {
        Objects.requireNonNull(requestId);
        Objects.requireNonNull(action);
        if (expectedVersion < 0) {
            throw new IllegalArgumentException("Phiên bản giỏ không hợp lệ");
        }
        boolean valid = switch (action) {
            case ADD, SET -> productId != null && quantity != null && quantity > 0;
            case REMOVE -> productId != null && quantity == null;
            case CLEAR -> productId == null && quantity == null;
        };
        if (!valid) {
            throw new IllegalArgumentException("Dữ liệu thao tác giỏ không hợp lệ");
        }
    }

    // Dấu vân tay chứa toàn bộ nội dung nghiệp vụ; requestId là khóa tra cứu riêng.
    // Chuỗi có độ dài ID đi kèm để tránh nhập nhằng khi ghép các trường.
    public String commandHash() {
        String product = productId == null ? "" : productId.toString();
        String canonical = expectedVersion + "|" + action.name() + "|"
                + product.length() + ":" + product + "|" + quantity;
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Không có SHA-256", exception);
        }
    }
}

