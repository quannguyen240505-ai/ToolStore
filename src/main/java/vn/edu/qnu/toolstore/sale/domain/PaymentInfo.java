package vn.edu.qnu.toolstore.sale.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/** Dữ liệu thanh toán đã hợp lệ; không phải một giao dịch Order hoặc Accountancy. */
@Embeddable
@org.springframework.modulith.NamedInterface(value = "order-read", propagate = false)
public class PaymentInfo {

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method")
    private PaymentKind method;
    @Column(name = "cash_given_vnd")
    private Long cashGivenVnd;
    @Column(name = "change_vnd")
    private Long changeVnd;
    @Column(name = "transfer_code")
    private String transferCode;

    protected PaymentInfo() {
        // JPA
    }

    private PaymentInfo(PaymentKind method, Long cashGivenVnd, Long changeVnd, String transferCode) {
        this.method = method;
        this.cashGivenVnd = cashGivenVnd;
        this.changeVnd = changeVnd;
        this.transferCode = transferCode;
    }

    public static PaymentInfo cash(long cashGivenVnd, long changeVnd) {
        if (cashGivenVnd <= 0 || changeVnd < 0 || changeVnd >= cashGivenVnd) {
            throw new IllegalArgumentException("Thông tin tiền mặt không hợp lệ");
        }
        return new PaymentInfo(PaymentKind.CASH, cashGivenVnd, changeVnd, null);
    }

    public static PaymentInfo transfer(String transferCode) {
        if (transferCode == null || transferCode.isBlank() || transferCode.length() > 255) {
            throw new IllegalArgumentException("Mã chuyển khoản không hợp lệ");
        }
        return new PaymentInfo(PaymentKind.BANK_TRANSFER, null, null, transferCode);
    }

    public PaymentKind getMethod() { return method; }
    public Long getCashGivenVnd() { return cashGivenVnd; }
    public Long getChangeVnd() { return changeVnd; }
    public String getTransferCode() { return transferCode; }

    // Phòng trường hợp PaymentDecision không nhất quán với tổng đã giữ.
    boolean matchesTotal(long totalVnd) {
        return switch (method) {
            case CASH -> cashGivenVnd != null && changeVnd != null
                    && cashGivenVnd >= totalVnd && changeVnd == cashGivenVnd - totalVnd
                    && transferCode == null;
            case BANK_TRANSFER -> cashGivenVnd == null && changeVnd == null
                    && transferCode != null && !transferCode.isBlank();
        };
    }
}
