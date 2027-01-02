package vn.edu.qnu.toolstore.sale.domain;

import java.util.Objects;
import java.util.UUID;

/** Một yêu cầu chọn phương thức hoặc nhập thanh toán; không mang kết quả mô phỏng. */
public record PaymentCommand(UUID attemptId, PaymentKind method, PaymentInput input) {

    public PaymentCommand {
        Objects.requireNonNull(attemptId);
        if ((method == null) == (input == null)) {
            throw new IllegalArgumentException("Chỉ chọn một thao tác thanh toán");
        }
    }

    public static PaymentCommand select(UUID id, PaymentKind method) {
        return new PaymentCommand(id, Objects.requireNonNull(method), null);
    }

    public static PaymentCommand submit(UUID id, PaymentInput input) {
        return new PaymentCommand(id, null, Objects.requireNonNull(input));
    }
}
