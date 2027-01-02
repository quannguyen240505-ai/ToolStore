package vn.edu.qnu.toolstore.sale.domain;

/** Vòng đời lượt thanh toán, độc lập với OrderStatus của Salespoint. */
public enum CheckoutState {
    OPEN, PROCESSING, ENDED, COMPLETED, FAILED
}
