package vn.edu.qnu.toolstore.sale.domain;

import java.util.Objects;
import java.util.UUID;

/** Định danh phiên và trang do server quản lý; không bind trực tiếp từ request. */
public record CheckoutPage(String sessionId, UUID pageId) {

    public CheckoutPage {
        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("Thiếu định danh phiên");
        }
        Objects.requireNonNull(pageId);
    }
}
