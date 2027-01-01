package vn.edu.qnu.toolstore.sale.service.payment;

import vn.edu.qnu.toolstore.sale.domain.PaymentDecision;
import vn.edu.qnu.toolstore.sale.domain.PaymentInfo;
import vn.edu.qnu.toolstore.sale.domain.PaymentInput;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;

/** Tiền mặt sai hoặc thiếu được nhập lại trong cùng lượt, không đổi snapshot giá. */
public final class CashStrategy implements PaymentStrategy {

    @Override
    public PaymentKind supports() {
        return PaymentKind.CASH;
    }

    @Override
    public PaymentDecision evaluate(long totalVnd, PaymentInput input) {
        if (totalVnd <= 0) {
            throw new IllegalArgumentException("Tổng tiền đã xác nhận không hợp lệ");
        }
        if (input == null || input.simulationRequested()) {
            throw new IllegalArgumentException("Yêu cầu thanh toán tiền mặt không hợp lệ");
        }
        String cashText = input.cashText();
        if (cashText == null || cashText.isEmpty()
                || !cashText.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return PaymentDecision.retry("Số tiền phải là số nguyên VND không âm", null);
        }
        final long cashGivenVnd;
        try {
            cashGivenVnd = Long.parseLong(cashText);
        } catch (NumberFormatException ex) {
            return PaymentDecision.retry("Số tiền vượt phạm vi hỗ trợ", null);
        }
        if (cashGivenVnd < totalVnd) {
            return PaymentDecision.retry("Khách đưa thiếu tiền mặt", totalVnd - cashGivenVnd);
        }
        return PaymentDecision.accepted(PaymentInfo.cash(cashGivenVnd, cashGivenVnd - totalVnd));
    }
}
