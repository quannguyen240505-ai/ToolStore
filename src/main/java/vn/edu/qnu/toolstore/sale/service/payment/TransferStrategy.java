package vn.edu.qnu.toolstore.sale.service.payment;

import java.util.Objects;
import vn.edu.qnu.toolstore.sale.domain.PaymentDecision;
import vn.edu.qnu.toolstore.sale.domain.PaymentInfo;
import vn.edu.qnu.toolstore.sale.domain.PaymentInput;
import vn.edu.qnu.toolstore.sale.domain.PaymentKind;

/** Chỉ kết quả mô phỏng do server sinh, đúng số tiền và có mã mới được chấp nhận. */
public final class TransferStrategy implements PaymentStrategy {

    private final TransferSimulator simulator;

    public TransferStrategy(TransferSimulator simulator) {
        this.simulator = Objects.requireNonNull(simulator);
    }

    @Override
    public PaymentKind supports() {
        return PaymentKind.BANK_TRANSFER;
    }

    @Override
    public PaymentDecision evaluate(long totalVnd, PaymentInput input) {
        if (totalVnd <= 0) {
            throw new IllegalArgumentException("Tổng tiền đã xác nhận không hợp lệ");
        }
        if (input == null || !input.simulationRequested()) {
            throw new IllegalArgumentException("Chưa có yêu cầu mô phỏng hợp lệ");
        }

        // Lỗi kỹ thuật bất ngờ phải truyền lên transaction, không giả lập thành công.
        var result = simulator.simulate(totalVnd);
        if (result == null || !result.success()) {
            return PaymentDecision.end("Chuyển khoản mô phỏng thất bại");
        }
        if (result.amountVnd() != totalVnd) {
            return PaymentDecision.end("Số tiền chuyển khoản không khớp tổng đã xác nhận");
        }
        if (result.code() == null || result.code().isBlank() || result.code().length() > 255) {
            return PaymentDecision.end("Mã chuyển khoản mô phỏng không hợp lệ");
        }
        return PaymentDecision.accepted(PaymentInfo.transfer(result.code()));
    }
}
