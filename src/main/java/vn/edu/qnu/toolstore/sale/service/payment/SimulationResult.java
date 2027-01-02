package vn.edu.qnu.toolstore.sale.service.payment;

/** Kết quả sinh phía server, không nhận qua HTTP hoặc checkout form. */
public record SimulationResult(boolean success, long amountVnd, String code) {
}
