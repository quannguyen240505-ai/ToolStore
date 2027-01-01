package vn.edu.qnu.toolstore.sale.service.payment;

/**
 * Điểm tích hợp mô phỏng nội bộ theo Object Design.
 * Kết quả do server sinh, không kết nối ngân hàng hay Payment Gateway.
 */
public abstract class TransferSimulator {

    public abstract SimulationResult simulate(long totalVnd);
}
