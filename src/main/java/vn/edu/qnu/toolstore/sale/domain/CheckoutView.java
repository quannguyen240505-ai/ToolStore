package vn.edu.qnu.toolstore.sale.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Kết quả thao tác trên lượt đã xác nhận, không truy xuất giá hiện hành. */
public record CheckoutView(UUID attemptId, CheckoutState state, Instant confirmedAt,
        List<CheckoutLine> lines, long totalVnd, PaymentKind selectedMethod,
        PaymentInfo payment, String validationError, Long shortfallVnd) {

    public CheckoutView {
        lines = List.copyOf(lines);
    }
}
