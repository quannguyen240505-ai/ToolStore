package vn.edu.qnu.toolstore.sale.domain;

import java.util.Objects;
import java.util.UUID;
import vn.edu.qnu.toolstore.cart.service.CartView;

/** Kết quả chuẩn bị: xem trước, tiếp tục OPEN hoặc trạng thái đã tiếp nhận. */
public record CheckoutPreparation(Kind kind, UUID previewId, CartView cart,
        CheckoutView checkout, SaleResult result) {
    public enum Kind { PREVIEW, OPEN, ACCEPTED_STATUS }

    public CheckoutPreparation {
        Objects.requireNonNull(kind);
        boolean valid = switch (kind) {
            case PREVIEW -> previewId != null && cart != null && checkout == null && result == null;
            case OPEN -> previewId == null && cart == null && checkout != null
                    && checkout.state() == CheckoutState.OPEN && result == null;
            case ACCEPTED_STATUS -> previewId == null && cart == null && checkout == null && result != null;
        };
        if (!valid) throw new IllegalArgumentException("Kết quả chuẩn bị không nhất quán");
    }

    public static CheckoutPreparation preview(UUID id, CartView cart) {
        return new CheckoutPreparation(Kind.PREVIEW, id, cart, null, null);
    }
    public static CheckoutPreparation open(CheckoutView checkout) {
        return new CheckoutPreparation(Kind.OPEN, null, null, checkout, null);
    }
    public static CheckoutPreparation status(SaleResult result) {
        return new CheckoutPreparation(Kind.ACCEPTED_STATUS, null, null, null, result);
    }
}
