package vn.edu.qnu.toolstore.sale.domain;

@org.springframework.modulith.NamedInterface(value = "order-read", propagate = false)
public enum PaymentKind {
    CASH, BANK_TRANSFER
}
