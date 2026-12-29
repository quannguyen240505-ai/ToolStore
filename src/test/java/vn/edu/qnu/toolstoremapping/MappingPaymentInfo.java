package vn.edu.qnu.toolstoremapping;

import jakarta.persistence.Embeddable;

@Embeddable
public class MappingPaymentInfo {

    private String method;
    private Long cashGivenVnd;
    private Long changeVnd;
    private String transferCode;

    protected MappingPaymentInfo() {
    }

    public static MappingPaymentInfo cash(long givenVnd, long changeVnd) {
        var info = new MappingPaymentInfo();
        info.method = "CASH";
        info.cashGivenVnd = givenVnd;
        info.changeVnd = changeVnd;
        return info;
    }

    public static MappingPaymentInfo transfer(String transferCode) {
        var info = new MappingPaymentInfo();
        info.method = "BANK_TRANSFER";
        info.transferCode = transferCode;
        return info;
    }

    public String getMethod() {
        return method;
    }

    public String getTransferCode() {
        return transferCode;
    }

    public Long getCashGivenVnd() {
        return cashGivenVnd;
    }

    public Long getChangeVnd() {
        return changeVnd;
    }
}
