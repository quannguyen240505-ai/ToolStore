package vn.edu.qnu.toolstore.sale.service.payment;

import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Mô phỏng nội bộ theo luồng STAFF xác nhận kiểm tra chuyển khoản.
 * Luồng bình thường dùng tổng tiền đã khóa; các lỗi mô phỏng được kiểm chứng bằng fixture.
 * Không thu tiền thật, không nhận số tiền hoặc mã giao dịch từ trình duyệt.
 */
@Component
final class SimulatedBankTransfer extends TransferSimulator {

    @Override
    public SimulationResult simulate(long totalVnd) {
        if (totalVnd <= 0) {
            throw new IllegalArgumentException("Tổng tiền mô phỏng không hợp lệ");
        }
        return new SimulationResult(true, totalVnd, "MP-" + UUID.randomUUID());
    }
}
