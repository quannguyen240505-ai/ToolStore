package vn.edu.qnu.toolstore.sale.domain;

import java.util.Objects;

/** Kết quả Strategy nội bộ, không tạo từ dữ liệu client. */
public record PaymentDecision(PaymentDecisionKind kind, PaymentInfo info, String reason, Long shortfallVnd) {

    public PaymentDecision {
        Objects.requireNonNull(kind);
        switch (kind) {
            case ACCEPTED -> {
                if (info == null || reason != null || shortfallVnd != null) {
                    throw new IllegalArgumentException("Kết quả thanh toán thành công không hợp lệ");
                }
            }
            case RETRY -> {
                if (info != null || reason == null || reason.isBlank()
                        || (shortfallVnd != null && shortfallVnd <= 0)) {
                    throw new IllegalArgumentException("Kết quả yêu cầu nhập lại không hợp lệ");
                }
            }
            case END -> {
                if (info != null || reason == null || reason.isBlank() || shortfallVnd != null) {
                    throw new IllegalArgumentException("Kết quả kết thúc lượt không hợp lệ");
                }
            }
        }
    }

    public static PaymentDecision accepted(PaymentInfo info) {
        return new PaymentDecision(PaymentDecisionKind.ACCEPTED, info, null, null);
    }

    public static PaymentDecision retry(String reason, Long shortfallVnd) {
        return new PaymentDecision(PaymentDecisionKind.RETRY, null, reason, shortfallVnd);
    }

    public static PaymentDecision end(String reason) {
        return new PaymentDecision(PaymentDecisionKind.END, null, reason, null);
    }
}
