package vn.edu.qnu.toolstore.product.dto;

import java.time.Instant;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

/** Thông tin hiển thị cho một mức giá chờ áp dụng của sản phẩm. */
public record PriceChangeView(
        long priceVnd,
        UserAccountIdentifier updatedBy,
        String updatedByName,
        Instant updatedAt,
        Instant effectiveAt) {
}
