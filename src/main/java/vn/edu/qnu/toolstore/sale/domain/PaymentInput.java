package vn.edu.qnu.toolstore.sale.domain;

/**
 * Dữ liệu yêu cầu thanh toán: tiền mặt là chuỗi chữ số;
 * chuyển khoản chỉ là yêu cầu mô phỏng, không chứa kết quả hoặc mã do client cung cấp.
 */
public record PaymentInput(String cashText, boolean simulationRequested) {

    public PaymentInput {
        if (simulationRequested && cashText != null) {
            throw new IllegalArgumentException("Không gửi số tiền mặt khi yêu cầu mô phỏng");
        }
    }

    public static PaymentInput cash(String cashText) {
        return new PaymentInput(cashText, false);
    }

    public static PaymentInput transfer() {
        return new PaymentInput(null, true);
    }
}
