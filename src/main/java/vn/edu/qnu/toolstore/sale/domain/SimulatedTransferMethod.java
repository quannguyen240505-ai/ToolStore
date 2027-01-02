package vn.edu.qnu.toolstore.sale.domain;

import org.salespointframework.payment.PaymentMethod;

/** Marker native của Salespoint; chi tiết giao dịch lưu duy nhất trong PaymentInfo. */
public final class SimulatedTransferMethod extends PaymentMethod {

    private static final long serialVersionUID = 1L;

    public SimulatedTransferMethod() {
        super("Simulated bank transfer");
    }
}
