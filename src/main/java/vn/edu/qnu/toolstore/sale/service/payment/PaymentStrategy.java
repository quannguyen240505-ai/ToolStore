package vn.edu.qnu.toolstore.sale.service.payment;

import vn.edu.qnu.toolstore.sale.domain.PaymentDecision;
import vn.edu.qnu.toolstore.sale.domain.PaymentInput;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;

/** MC-SALE-04: chỉ đánh giá phương thức thanh toán đã được server phân giải. */
public interface PaymentStrategy {

    PaymentKind supports();

    PaymentDecision evaluate(long totalVnd, PaymentInput input);
}
