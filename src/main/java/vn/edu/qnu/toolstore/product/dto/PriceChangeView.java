package vn.edu.qnu.toolstore.product.dto;

import java.time.Instant;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

public record PriceChangeView(
        long priceVnd,
        UserAccountIdentifier updatedBy,
        String updatedByName,
        Instant updatedAt,
        Instant effectiveAt) {
}
