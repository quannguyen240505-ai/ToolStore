package vn.edu.qnu.toolstore.product.dto;

/** Thông tin giá hiện hành và giá chờ áp dụng (nếu có) tại cùng một thời điểm {@code Clock}. */
public record PriceView(long currentPriceVnd, PriceChangeView pending) {
}
