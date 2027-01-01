package vn.edu.qnu.toolstore.sale.service.payment;

/**
 * Điểm tích hợp mô phỏng nội bộ theo Object Design.
 * Chưa gắn Spring bean hoặc tự chọn quy tắc sinh kết quả khi nhóm chưa chốt.
 */
public abstract class TransferSimulator {

    public abstract SimulationResult simulate(long totalVnd);
}
