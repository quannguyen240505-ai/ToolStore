package vn.edu.qnu.toolstoremapping;

import org.salespointframework.payment.PaymentMethod;

public final class MappingSimulatedTransferMethod extends PaymentMethod {

    private static final long serialVersionUID = 1L;

    public MappingSimulatedTransferMethod() {
        super("Simulated bank transfer");
    }
}
