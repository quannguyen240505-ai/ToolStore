package vn.edu.qnu.toolstore.cart.service;

import org.springframework.modulith.NamedInterface;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Dữ liệu xem giỏ; không chứa metadata quản lý tồn hoặc thông tin phiên của nhân viên khác. */
@NamedInterface(name = "service", propagate = false)
public record CartView(UUID cartId, long version, Instant asOf, List<CartLineView> lines,
                       long totalVnd, boolean eligible, boolean open, boolean processing) {

    public CartView(UUID cartId, long version, Instant asOf, List<CartLineView> lines, long totalVnd, boolean eligible) {
        this(cartId, version, asOf, lines, totalVnd, eligible, false, false);
    }

    public CartView {
        Objects.requireNonNull(cartId);
        Objects.requireNonNull(asOf);
        lines = List.copyOf(lines);
        if (version < 0 || totalVnd < 0) {
            throw new IllegalArgumentException("Dữ liệu giỏ không hợp lệ");
        }
    }
}
