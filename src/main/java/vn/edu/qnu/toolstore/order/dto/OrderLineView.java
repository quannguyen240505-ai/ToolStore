package vn.edu.qnu.toolstore.order.dto;

/** Snapshot dòng hàng tại thời điểm bán. */
public record OrderLineView(String sku, String name, long unitPriceVnd, int quantity, long lineTotalVnd) {
}
